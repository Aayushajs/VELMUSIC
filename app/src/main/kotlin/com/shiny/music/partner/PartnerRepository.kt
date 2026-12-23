package com.shiny.music.partner

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.shiny.music.together.TogetherServer
import com.shiny.music.together.TogetherSession
import com.shiny.music.utils.dataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

data class PartnerSong(val id: String, val title: String, val artist: String, val thumbnail: String)

/** The other phone this one is linked to, as last heard from the server. */
data class Partner(
    /** Linked, or waiting with a [code] for the other phone to use. */
    val linked: Boolean = false,
    val code: String? = null,
    val name: String? = null,
    val shareListening: Boolean = true,
    val alerts: Boolean = true,
) {
    val joined: Boolean get() = linked && name != null
}

enum class PartnerResult { Ok, BadCode, AlreadyPaired, Unreachable }

/** Links two phones and tells one what the other plays. Everything it knows is kept in DataStore. */
@Singleton
class PartnerRepository @Inject constructor(@ApplicationContext private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val api = PartnerApi { TogetherServer.base(context) }

    val partner: Flow<Partner> = context.dataStore.data.map { prefs ->
        Partner(
            linked = !prefs[Credential].isNullOrEmpty(),
            code = prefs[Code],
            name = prefs[Name],
            shareListening = prefs[ShareListening] ?: true,
            alerts = prefs[Alerts] ?: true,
        )
    }.distinctUntilChanged()

    suspend fun create(myName: String): PartnerResult = attempt {
        val link = api.create(myName)
        store(link)
    }

    suspend fun join(rawCode: String, myName: String): PartnerResult {
        val code = TogetherSession.normalizeCode(rawCode) ?: return PartnerResult.BadCode
        // This phone's own unused code can't be its partner.
        if (code == partner.first().code) return PartnerResult.BadCode
        return attempt {
            val link = api.join(code, myName)
            store(link)
        }
    }

    /** Has the partner joined, renamed or left since? */
    suspend fun refresh() {
        val credential = credential() ?: return
        try {
            val view = api.view(credential)
            context.dataStore.edit { prefs ->
                if (prefs[Credential] != credential) return@edit
                if (view.partner != null) {
                    prefs[Name] = view.partner
                    prefs.remove(Code)
                } else {
                    prefs.remove(Name)
                }
            }
        } catch (e: PartnerApiException) {
            // The other side unlinked.
            if (e.status == 401) forget()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag(TAG).d(e, "refresh failed")
        }
    }

    suspend fun unlink(): PartnerResult = attempt {
        credential()?.let {
            try {
                api.unlink(it)
            } catch (e: PartnerApiException) {
                if (e.status != 401) throw e
            }
        }
        forget()
    }

    suspend fun setShareListening(on: Boolean) {
        context.dataStore.edit { it[ShareListening] = on }
    }

    suspend fun setAlerts(on: Boolean) {
        context.dataStore.edit { it[Alerts] = on }
    }

    /** Called at start-up and whenever Firebase hands out a new address for this phone. */
    fun onPushToken(token: String) {
        scope.launch {
            context.dataStore.edit { it[PushToken] = token }
            credential()?.let { credential -> quietly("push token") { api.pushToken(credential, token) } }
        }
    }

    suspend fun announce(song: PartnerSong) {
        val now = partner.first()
        if (!now.joined && now.linked) refresh()
        if (!now.shareListening) return
        val credential = credential() ?: return
        quietly("song") { api.playing(credential, song) }
    }

    /** Asks the partner's phone to join the room this phone just opened. */
    suspend fun invite(roomCode: String) {
        val credential = credential() ?: return
        quietly("invite") { api.invite(credential, roomCode) }
    }

    private suspend fun store(link: PairLink) {
        val token = context.dataStore.edit { prefs ->
            prefs[Credential] = "${link.pairId}.${link.secret}"
            if (link.code != null) prefs[Code] = link.code else prefs.remove(Code)
            if (link.partner != null) prefs[Name] = link.partner else prefs.remove(Name)
        }[PushToken]
        if (token != null) quietly("push token") { api.pushToken("${link.pairId}.${link.secret}", token) }
    }

    private suspend fun forget() {
        context.dataStore.edit {
            it.remove(Credential)
            it.remove(Code)
            it.remove(Name)
        }
    }

    private suspend fun credential(): String? = context.dataStore.data.first()[Credential]?.takeIf { it.isNotEmpty() }

    private suspend fun attempt(block: suspend () -> Unit): PartnerResult = try {
        block()
        PartnerResult.Ok
    } catch (e: CancellationException) {
        throw e
    } catch (e: PartnerApiException) {
        when (e.status) {
            404 -> PartnerResult.BadCode
            409 -> PartnerResult.AlreadyPaired
            else -> PartnerResult.Unreachable
        }
    } catch (e: Exception) {
        Timber.tag(TAG).d(e, "pair request failed")
        PartnerResult.Unreachable
    }

    private suspend fun quietly(what: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag(TAG).d(e, "$what not sent")
        }
    }

    private companion object {
        const val TAG = "Partner"
        val Credential = stringPreferencesKey("partnerCredential")
        val Code = stringPreferencesKey("partnerCode")
        val Name = stringPreferencesKey("partnerName")
        val PushToken = stringPreferencesKey("partnerPushToken")
        val ShareListening = booleanPreferencesKey("partnerShareListening")
        val Alerts = booleanPreferencesKey("partnerAlerts")
    }
}
