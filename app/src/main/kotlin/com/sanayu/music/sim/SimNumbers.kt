package com.sanayu.music.sim

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.telecom.PhoneAccountHandle
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import android.util.AtomicFile
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import timber.log.Timber
import java.io.File
import java.security.KeyStore
import java.util.Locale
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Every day from one time to another, in minutes since midnight on the phone's clock. Over midnight when it ends
 * before it starts; the whole day when both are the same.
 */
@Serializable
data class SimHours(val from: Int, val to: Int) {
    operator fun contains(minute: Int) = if (from < to) minute in from until to else minute >= from || minute < to

    companion object {
        /** What a new timer starts as. */
        val USUAL = SimHours(9 * 60, 18 * 60)
    }
}

/** One partner's SIM number, whether their calls make way, and when: always, without [hours]. */
@Serializable
data class SimPartner(val number: String, val on: Boolean = false, val hours: SimHours? = null) {
    fun at(minute: Int) = on && (hours == null || minute in hours)

    // It ends up in no log by accident.
    override fun toString() = "SimPartner(on=$on)"
}

/** Where the numbers are kept, sealed. */
internal interface SimVault {
    /** Null when there is nothing, or nothing that can still be opened. */
    fun read(): String?
    fun write(text: String?)
}

/**
 * The partners' SIM numbers, by pair. They are chosen on this phone, stay on it, and go with the pair:
 * nothing here is sent anywhere, or part of a backup.
 */
@Singleton
class SimNumbers internal constructor(private val vault: SimVault, private val nobodyLeft: () -> Unit, scope: CoroutineScope) {
    @Inject
    constructor(@ApplicationContext context: Context, role: SimRole) : this(KeystoreVault(context), role::release, CoroutineScope(SupervisorJob() + Dispatchers.IO))

    private val lock = Mutex()
    private val all = MutableStateFlow<Map<String, SimPartner>?>(null)

    /** Null until they have been read. */
    val saved: StateFlow<Map<String, SimPartner>?> get() = all

    init {
        scope.launch { lock.withLock { load() }; settle() }
    }

    /** A number belongs to one pair: saved for this one, it is no longer another's. */
    suspend fun save(pair: String, number: String) {
        require(pair.isNotEmpty() && isE164(number))
        change { all -> val it = all.filter { (id, saved) -> id == pair || saved.number != number }; it + (pair to (it[pair]?.copy(number = number) ?: SimPartner(number))) }
    }

    /** The other pair that has this number now, or null. */
    suspend fun elsewhere(pair: String, number: String): String? = lock.withLock { load() }.entries.firstOrNull { (id, saved) -> id != pair && saved.number == number }?.key

    suspend fun setOn(pair: String, on: Boolean) = change { now -> now[pair]?.let { now + (pair to it.copy(on = on)) } ?: now }

    /** Null for always. */
    suspend fun setHours(pair: String, hours: SimHours?) = change { now -> now[pair]?.let { now + (pair to it.copy(hours = hours)) } ?: now }

    /** With the pair, or because its owner wants it gone. */
    suspend fun remove(pair: String) = change { it - pair }

    private suspend fun change(how: (Map<String, SimPartner>) -> Map<String, SimPartner>) {
        lock.withLock {
            val before = load()
            val after = how(before)
            if (after != before) {
                vault.write(if (after.isEmpty()) null else Json.encodeToString(FORMAT, after))
                all.value = after
            }
        }
        settle()
    }

    private fun load(): Map<String, SimPartner> = all.value ?: runCatching { vault.read()?.let { Json.decodeFromString(FORMAT, it) } }.getOrNull().orEmpty()
        .filterValues { isE164(it.number) }
        // Up to 1.1.4 two pairs could have the same one, and calling one partner reached the other. The first keeps it.
        .let { read -> val seen = HashSet<String>(); read.filterValues { seen.add(it.number) } }
        .also { all.value = it }

    /** Nobody's calls make way any more: no reason left to be the Phone app. */
    fun settle() {
        if (all.value?.values?.none { it.on } == true) nobodyLeft()
    }

    private companion object {
        val FORMAT = MapSerializer(String.serializer(), SimPartner.serializer())
    }
}

/** AES-GCM with a key that never leaves the phone's Keystore, in a file that no backup takes along. */
internal class KeystoreVault(context: Context) : SimVault {
    private val file = AtomicFile(File(context.noBackupFilesDir, "sim.bin"))

    override fun read(): String? {
        if (!file.baseFile.exists()) return null
        return try {
            val bytes = file.readFully()
            val cipher = Cipher.getInstance(CIPHER).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, IV)) }
            cipher.doFinal(bytes, IV, bytes.size - IV).decodeToString()
        } catch (e: AEADBadTagException) {
            // The key is another one by now. It has to be set up anew.
            file.delete()
            null
        } catch (e: Exception) {
            Timber.tag("Sim").w("numbers can't be opened: %s", e.javaClass.simpleName)
            null
        }
    }

    override fun write(text: String?) {
        if (text == null) return file.delete()
        val cipher = Cipher.getInstance(CIPHER).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val bytes = cipher.iv + cipher.doFinal(text.encodeToByteArray())
        val out = file.startWrite()
        try {
            out.write(bytes)
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build()
            )
        }.generateKey()
    }

    private companion object {
        const val ALIAS = "sanayu.sim.partners.v1"
        const val CIPHER = "AES/GCM/NoPadding"
        const val IV = 12
    }
}

/**
 * [raw] as the whole world would dial it, or null when that can't be said. A number written without its country
 * is taken to be from the country of the SIM the call is on, or else of this phone's.
 */
fun e164(context: Context, raw: String?, account: PhoneAccountHandle? = null): String? {
    val text = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val phone = context.getSystemService(TelephonyManager::class.java)
    val sim = account?.let { runCatching { phone.createForPhoneAccountHandle(it) }.getOrNull() } ?: phone
    val country = listOfNotNull(sim.simCountryIso, sim.networkCountryIso, Locale.getDefault().country).firstOrNull { it.isNotBlank() } ?: return null
    return PhoneNumberUtils.formatNumberToE164(text, country.uppercase(Locale.ROOT)).takeIf(::isE164)
}
