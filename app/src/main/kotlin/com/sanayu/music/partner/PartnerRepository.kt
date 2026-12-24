package com.sanayu.music.partner

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.sanayu.music.together.TogetherServer
import com.sanayu.music.together.TogetherSession
import com.sanayu.music.utils.dataStore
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
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import timber.log.Timber
import java.io.File
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class PartnerSong(val id: String, val title: String, val artist: String = "", val thumbnail: String = "")

/** The other phone this one is linked to, as last heard from the server. */
data class Partner(
    /** Linked, or waiting with a [code] for the other phone to use. */
    val linked: Boolean = false,
    val code: String? = null,
    val name: String? = null,
    val shareListening: Boolean = true,
    val alerts: Boolean = true,
    /** Whatever one plays, both hear. */
    val together: Boolean = true,
    /** The weather picked by hand; null follows the song and the time of year. */
    val season: Season? = null,
    val weather: Boolean = true,
    val dailyNotes: Boolean = true,
    val since: LocalDate? = null,
    val meet: LocalDate? = null,
    /** What the two call their room; null while it goes by their names. */
    val room: String? = null,
) {
    val joined: Boolean get() = linked && name != null
}

private fun String?.asDay(): LocalDate? = this?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

data class PhotoSource(val base: String, val authorization: String)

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
            together = prefs[Together] ?: true,
            season = prefs[Weather]?.let { name -> Season.entries.firstOrNull { it.name == name } },
            weather = prefs[Weather] != WEATHER_OFF,
            dailyNotes = prefs[DailyNotes] ?: true,
            since = prefs[Since].asDay(),
            meet = prefs[Meet].asDay(),
            room = prefs[RoomName],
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

    suspend fun setDailyNotes(on: Boolean) {
        context.dataStore.edit { it[DailyNotes] = on }
    }

    suspend fun setTogether(on: Boolean) {
        context.dataStore.edit { it[Together] = on }
    }

    suspend fun setAlerts(on: Boolean) {
        context.dataStore.edit { it[Alerts] = on }
    }

    /** [season] null follows the song and the calendar, unless the weather is [off]. */
    suspend fun setWeather(season: Season?, off: Boolean = false) {
        context.dataStore.edit {
            if (off) it[Weather] = WEATHER_OFF else if (season != null) it[Weather] = season.name else it.remove(Weather)
        }
    }

    /** The name chosen for Listen Together, or null while there is none. */
    suspend fun myName(): String? =
        context.dataStore.data.first()[com.sanayu.music.constants.ListenTogetherUsernameKey]?.trim()?.take(24)?.takeIf { it.isNotEmpty() }

    /** Called at start-up and whenever Firebase hands out a new address for this phone. */
    fun onPushToken(token: String) {
        scope.launch {
            context.dataStore.edit { it[PushToken] = token }
            credential()?.let { credential -> quietly("push token") { api.pushToken(credential, token) } }
        }
    }

    /** False when nobody was told, so the same song may be tried again. */
    suspend fun announce(song: PartnerSong): Boolean {
        val now = partner.first()
        if (!now.joined && now.linked) refresh()
        if (!now.shareListening) return false
        val credential = credential() ?: return false
        return quietly("song") { api.playing(credential, song) }
    }

    internal suspend fun keepDates(dates: SharedDates) {
        context.dataStore.edit {
            if (dates.since != null) it[Since] = dates.since else it.remove(Since)
            if (dates.meet != null) it[Meet] = dates.meet else it.remove(Meet)
            if (dates.room != null) it[RoomName] = dates.room else it.remove(RoomName)
        }
    }

    suspend fun savePhoto(jpeg: ByteArray): Long? = credential()?.let { credential -> orNull("photo") { api.savePhoto(credential, jpeg) } }

    suspend fun saveVoice(audio: ByteArray): Long? = credential()?.let { credential -> orNull("voice") { api.saveVoice(credential, audio) } }

    /** Downloaded once, then played from the phone. */
    suspend fun voiceFile(id: Long): File? {
        val credential = credential() ?: return null
        // Named after the pair too: the next partner's first message has the same number.
        val file = File(context.cacheDir, "voice").apply { mkdirs() }.resolve("${credential.take(8)}-$id.m4a")
        if (file.exists()) return file
        val bytes = orNull("voice") { api.voice(credential, id) } ?: return null
        return withContext(Dispatchers.IO) { orNull("voice") { file.apply { writeBytes(bytes) } } }
    }

    suspend fun album(): List<AlbumPhoto>? = credential()?.let { credential -> orNull("album") { api.album(credential) } }

    /** Where a picture is and what opens it. */
    suspend fun photoSource(): PhotoSource? {
        val base = TogetherServer.base(context) ?: return null
        return credential()?.let { PhotoSource("$base/v1/pairs/photos/", "Bearer $it") }
    }

    suspend fun heard(song: PartnerSong) {
        credential()?.let { credential -> quietly("heard") { api.heard(credential, song) } }
    }

    private suspend fun <T> orNull(what: String, block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Timber.tag(TAG).d(e, "$what failed")
        null
    }

    /** The room the two share, or null when the server can't be reached. */
    suspend fun room(): PairRoom? {
        val credential = credential() ?: return null
        return try {
            api.room(credential)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag(TAG).d(e, "no room")
            null
        }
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
            it.remove(Since)
            it.remove(Meet)
            it.remove(RoomName)
        }
    }

    internal suspend fun credential(): String? = context.dataStore.data.first()[Credential]?.takeIf { it.isNotEmpty() }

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

    private suspend fun quietly(what: String, block: suspend () -> Unit): Boolean =
        try {
            block()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag(TAG).d(e, "$what not sent")
            false
        }

    private companion object {
        const val TAG = "Partner"
        val Credential = stringPreferencesKey("partnerCredential")
        val Code = stringPreferencesKey("partnerCode")
        val Name = stringPreferencesKey("partnerName")
        val PushToken = stringPreferencesKey("partnerPushToken")
        val ShareListening = booleanPreferencesKey("partnerShareListening")
        val Alerts = booleanPreferencesKey("partnerAlerts")
        val DailyNotes = booleanPreferencesKey("partnerDailyNotes")
        val Since = stringPreferencesKey("partnerSince")
        val Meet = stringPreferencesKey("partnerMeet")
        val RoomName = stringPreferencesKey("partnerRoomName")
        val Together = booleanPreferencesKey("partnerTogether")
        val Weather = stringPreferencesKey("partnerWeather")
        const val WEATHER_OFF = "Off"
    }
}
