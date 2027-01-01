package com.sanayu.music.partner

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.sanayu.music.call.IceInfo
import com.sanayu.music.call.PastCall
import com.sanayu.music.sim.SimNumbers
import com.sanayu.music.together.TogetherServer
import com.sanayu.music.together.TogetherSession
import com.sanayu.music.utils.dataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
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
data class PartnerSong(
    val id: String,
    val title: String,
    val artist: String = "",
    val thumbnail: String = "",
    /** Found by listening with the scanner. */
    val scan: Boolean = false,
)

/** Another phone this one is linked to, as last heard from the server. One phone may have several. */
data class Partner(
    /** Names the pair, the same on both phones; empty before there is one. */
    val id: String = "",
    /** Linked, or waiting with a [code] for the other phone to use. */
    val linked: Boolean = false,
    val code: String? = null,
    val name: String? = null,
    val shareListening: Boolean = true,
    val alerts: Boolean = true,
    /** The weather picked by hand; null follows the song and the time of year. Both phones show the same. */
    val season: Season? = null,
    val weather: Boolean = true,
    /** The room's colours, the same on both phones; null follows the song. */
    val theme: String? = null,
    val dailyNotes: Boolean = true,
    val since: LocalDate? = null,
    val meet: LocalDate? = null,
    /** What the two call their room; null while it goes by their names. */
    val room: String? = null,
    /** Their drawn face, if they made one. */
    val avatar: String? = null,
    val unread: Int = 0,
    val last: String = "",
    val lastMine: Boolean = false,
    val lastAt: Long = 0,
) {
    val joined: Boolean get() = linked && name != null
}

private fun PartnerLink.asPartner() = Partner(
    id = id,
    linked = true,
    code = code,
    name = name,
    shareListening = share,
    alerts = alerts,
    season = weather?.let { name -> Season.entries.firstOrNull { it.name == name } },
    weather = weather != WEATHER_OFF,
    theme = theme,
    dailyNotes = notes,
    since = since.asDay(),
    meet = meet.asDay(),
    room = room,
    avatar = avatar,
    unread = unread,
    last = last,
    lastMine = lastMine,
    lastAt = lastAt,
)

internal const val WEATHER_OFF = "Off"

/** What the server and the other phone know the weather as. */
internal fun Partner.weatherName(): String? = if (!weather) WEATHER_OFF else season?.name

private fun String?.asDay(): LocalDate? = this?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

/** [pair] tells its pictures from another pair's, which have the same numbers and so the same addresses. */
data class PhotoSource(val pair: String, val base: String, val authorization: String) {
    fun cacheKey(photo: Long) = "pair-photo:$pair:$photo"
}

enum class PartnerResult { Ok, BadCode, AlreadyPaired, Unreachable }

/** Links two phones and tells one what the other plays. Everything it knows is kept in DataStore. */
@Singleton
class PartnerRepository @Inject constructor(@ApplicationContext private val context: Context, private val simNumbers: dagger.Lazy<SimNumbers>) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val api = PartnerApi { TogetherServer.base(context) }

    /** Everyone this phone is linked to, and codes still waiting, the first one linked first. */
    val partners: Flow<List<Partner>> = context.dataStore.data.map { prefs ->
        PartnerLinks.read(prefs).map { it.asPartner() }
    }.distinctUntilChanged()

    /** The pair whose page was open last: the one Home shows. */
    val partner: Flow<Partner> = context.dataStore.data.map { prefs ->
        val links = PartnerLinks.read(prefs)
        (links.firstOrNull { it.id == prefs[LastOpen] } ?: links.firstOrNull { it.name != null } ?: links.firstOrNull())?.asPartner() ?: Partner()
    }.distinctUntilChanged()

    suspend fun opened(id: String) {
        context.dataStore.edit { it[LastOpen] = id }
    }

    /** The new pair's id, when there is one. */
    var lastLinked: String? = null
        private set

    suspend fun create(myName: String): PartnerResult = attempt { store(api.create(myName)) }

    suspend fun join(rawCode: String, myName: String): PartnerResult {
        val code = TogetherSession.normalizeCode(rawCode) ?: return PartnerResult.BadCode
        // This phone's own unused code can't be its partner.
        if (links().any { it.code == code }) return PartnerResult.BadCode
        return attempt { store(api.join(code, myName)) }
    }

    /** Has the partner joined, renamed or left since? */
    suspend fun refresh(id: String) {
        val credential = credential(id) ?: return
        try {
            val view = api.view(credential)
            change(id) { link -> if (view.partner != null) link.copy(name = view.partner, code = null) else link.copy(name = null) }
        } catch (e: PartnerApiException) {
            // The other side unlinked.
            if (e.status == 401) forget(id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag(TAG).d(e, "refresh failed")
        }
    }

    suspend fun unlink(id: String): PartnerResult = attempt {
        credential(id)?.let {
            try {
                api.unlink(it)
            } catch (e: PartnerApiException) {
                if (e.status != 401) throw e
            }
        }
        forget(id)
    }

    suspend fun setShareListening(id: String, on: Boolean) = change(id) { it.copy(share = on) }

    suspend fun setDailyNotes(id: String, on: Boolean) = change(id) { it.copy(notes = on) }

    suspend fun setAlerts(id: String, on: Boolean) = change(id) { it.copy(alerts = on) }

    /** Shown here at once; [PartnerChat.setLook] tells the other phone. */
    suspend fun keepLook(id: String, theme: String?, weather: String?) = change(id) { it.copy(theme = theme, weather = weather) }

    suspend fun keepAvatar(id: String, avatar: String?) = change(id) { it.copy(avatar = avatar) }

    /** The newest message, for the list of rooms. [unread] adds one to those not looked at yet. */
    suspend fun keepLast(id: String, text: String, mine: Boolean, at: Long, unread: Boolean) = change(id) {
        when {
            at < it.lastAt -> it
            unread -> it.copy(last = text, lastMine = mine, lastAt = at, unread = it.unread + 1)
            else -> it.copy(last = text, lastMine = mine, lastAt = at)
        }
    }

    suspend fun markRead(id: String) {
        if (links().any { it.id == id && it.unread > 0 }) change(id) { it.copy(unread = 0) }
    }

    /** The name chosen for Listen Together, or null while there is none. */
    suspend fun myName(): String? =
        context.dataStore.data.first()[com.sanayu.music.constants.ListenTogetherUsernameKey]?.trim()?.take(24)?.takeIf { it.isNotEmpty() }

    /** Where this phone can be reached; null in a build, or on a phone, without Firebase. */
    suspend fun pushToken(): String? = context.dataStore.data.first()[PushToken]

    /** Called at start-up and whenever Firebase hands out a new address for this phone. */
    fun onPushToken(token: String) {
        scope.launch {
            context.dataStore.edit { it[PushToken] = token }
            for (link in links()) quietly("push token") { api.pushToken(link.credential, token) }
        }
    }

    /** Tells every partner who may know. False when nobody was told, so the same song may be tried again. */
    suspend fun announce(song: PartnerSong): Boolean {
        for (link in links()) if (link.name == null) refresh(link.id)
        val told = links().filter { it.share && it.name != null }.map { link -> quietly("song") { api.playing(link.credential, song) } }
        return told.any { it }
    }

    internal suspend fun keepDates(id: String, dates: SharedDates) = change(id) {
        val kept = it.copy(since = dates.since, meet = dates.meet, room = dates.room)
        // A server from before looks were shared says nothing about them, which isn't the same as "none".
        if (dates.looks) kept.copy(theme = dates.theme, weather = dates.weather) else kept
    }

    suspend fun savePhoto(id: String, picture: ByteArray): Long? = credential(id)?.let { credential -> orNull("photo") { api.savePhoto(credential, picture) } }

    suspend fun saveVoice(id: String, audio: ByteArray): Long? = credential(id)?.let { credential -> orNull("voice") { api.saveVoice(credential, audio) } }

    /** Downloaded once, then played from the phone. */
    suspend fun voiceFile(pair: String, id: Long): File? {
        val credential = credential(pair) ?: return null
        // Named after the pair too: the next partner's first message has the same number.
        val file = File(context.cacheDir, "voice").apply { mkdirs() }.resolve("${credential.take(8)}-$id.m4a")
        if (file.exists()) return file
        val bytes = orNull("voice") { api.voice(credential, id) } ?: return null
        return withContext(Dispatchers.IO) { orNull("voice") { file.apply { writeBytes(bytes) } } }
    }

    suspend fun album(id: String): List<AlbumPhoto>? = credential(id)?.let { credential -> orNull("album") { api.album(credential) } }

    /** What to reach another phone with, by pair [id] or else any this phone is linked in; null when it isn't, or the server can't say. */
    suspend fun ice(id: String?): IceInfo? {
        val credential = id?.let { credential(it) } ?: links().firstOrNull { it.name != null }?.credential ?: return null
        return orNull("ice") { api.ice(credential) }
    }

    /** The calls there have been, newest first; null when they can't be fetched. */
    suspend fun calls(id: String): List<PastCall>? = credential(id)?.let { credential -> orNull("calls") { api.calls(credential) } }

    /** Where a picture is and what opens it. */
    suspend fun photoSource(id: String): PhotoSource? {
        val base = TogetherServer.base(context) ?: return null
        return credential(id)?.let { PhotoSource(id, "$base/v1/pairs/photos/", "Bearer $it") }
    }

    suspend fun heard(id: String, song: PartnerSong) {
        credential(id)?.let { credential -> quietly("heard") { api.heard(credential, song) } }
    }

    /** Tells the one who wrote it that message [message] is on this phone. A phone that was just woken may need a second try. */
    suspend fun got(id: String, message: Long) {
        val credential = credential(id) ?: return
        for (wait in GOT_TRIES_MS) {
            delay(wait)
            if (quietly("got") { api.got(credential, message) }) return
        }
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
    suspend fun room(id: String): PairRoom? {
        val credential = credential(id) ?: return null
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
        val credential = "${link.pairId}.${link.secret}"
        val token = context.dataStore.edit { prefs ->
            val others = PartnerLinks.read(prefs).filterNot { it.id == link.pairId }
            PartnerLinks.write(prefs, others + PartnerLink(credential, code = link.code, name = link.partner))
            prefs[LastOpen] = link.pairId
        }[PushToken]
        lastLinked = link.pairId
        if (token != null) quietly("push token") { api.pushToken(credential, token) }
    }

    private suspend fun forget(id: String) {
        context.dataStore.edit { prefs -> PartnerLinks.write(prefs, PartnerLinks.read(prefs).filterNot { it.id == id }) }
        // Their phone number was only there for this pair.
        simNumbers.get().remove(id)
    }

    private suspend fun change(id: String, how: (PartnerLink) -> PartnerLink) {
        context.dataStore.edit { prefs ->
            val links = PartnerLinks.read(prefs)
            val changed = links.map { if (it.id == id) how(it) else it }
            if (changed != links) PartnerLinks.write(prefs, changed)
        }
    }

    private suspend fun links(): List<PartnerLink> = PartnerLinks.read(context.dataStore.data.first())

    internal suspend fun credential(id: String): String? = links().firstOrNull { it.id == id }?.credential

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
        val GOT_TRIES_MS = longArrayOf(0, 400, 1_200)
        val PushToken = stringPreferencesKey("partnerPushToken")
        val LastOpen = stringPreferencesKey("partnerLastOpen")
    }
}
