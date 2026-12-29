package com.sanayu.music.together

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.music.innertube.SharedHttp
import com.sanayu.music.R
import com.sanayu.music.ui.liquid.chat.ChatStatus
import com.sanayu.music.utils.dataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import timber.log.Timber
import java.io.IOException
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** A room this person belongs to, whether or not its music is on. */
@Serializable
data class SavedRoom(
    val code: String,
    /** What makes this phone the same member again. */
    val token: String,
    /** The server that runs it. */
    val base: String = "",
    val name: String? = null,
    /** The others in it, for a room nobody named. */
    val people: List<String> = emptyList(),
    val meId: String? = null,
    val theme: String? = null,
    val unread: Int = 0,
    val last: String = "",
    val lastFrom: String = "",
    val lastAt: Long = 0,
    val song: String? = null,
    val cover: String? = null,
)

/** The connection a room's page talks over: the session's while the room is on, a [RoomVisit]'s otherwise. */
interface RoomLine {
    fun send(frame: JsonObject): Boolean
}

/** Sends nothing: what is written over it goes out when the room is next opened. */
internal object NoLine : RoomLine {
    override fun send(frame: JsonObject) = false
}

internal fun RoomLine.send(type: String, fields: JsonObjectBuilder.() -> Unit = {}): Boolean =
    send(buildJsonObject { put("t", type); fields() })

fun RoomLine.typing() = send("chat.typing")
fun RoomLine.seen(at: Long) = send("chat.seen") { put("at", at) }

/** Says that what the others wrote in [room] is on this phone now. */
internal fun RoomLine.received(room: TogetherRoom, meId: String?) {
    val newest = room.chat.lastOrNull { it.from.id != meId }?.at ?: return
    if (newest > (room.members.firstOrNull { it.id == meId }?.got ?: 0)) send("chat.got") { put("at", newest) }
}

/** How far a message of one's own has come: to, and past, everyone who was in the room when it was written. */
internal fun TogetherChatMessage.progress(members: List<TogetherMember>): ChatStatus {
    if (pending) return ChatStatus.Sending
    val others = members.filter { it.id != from.id && it.joinedAt <= at }
    return when {
        others.isEmpty() -> ChatStatus.Sent
        others.all { it.seen >= at } -> ChatStatus.Seen
        others.all { maxOf(it.got, it.seen) >= at } -> ChatStatus.Delivered
        else -> ChatStatus.Sent
    }
}

fun RoomLine.reactTo(message: TogetherChatMessage, emoji: String?) = send("chat.react") { put("id", message.id); put("emoji", emoji) }
fun RoomLine.deleteForAll(message: TogetherChatMessage) = send("chat.delete") { put("id", message.id) }

/** Null goes back to the names of the people in it. */
fun RoomLine.nameRoom(name: String?) = send("look") { put("name", name) }
fun RoomLine.themeRoom(theme: String?) = send("look") { put("theme", theme) }

// For whoever runs the room, with its music on or not.
fun RoomLine.endRoom() = send("end")
fun RoomLine.letIn(id: String) = send("approve") { put("id", id) }
fun RoomLine.turnAway(id: String) = send("deny") { put("id", id) }
fun RoomLine.removeMember(id: String, block: Boolean) = send("kick") { put("id", id); put("block", block) }
fun RoomLine.makeHost(id: String) = send("host") { put("id", id) }
fun RoomLine.setRules(approval: String? = null, guestsCanAdd: Boolean? = null, guestsCanControl: Boolean? = null, votesReorder: Boolean? = null) = send("settings") {
    approval?.let { put("approval", it) }
    guestsCanAdd?.let { put("guestsCanAdd", it) }
    guestsCanControl?.let { put("guestsCanControl", it) }
    votesReorder?.let { put("votesReorder", it) }
}

/** [chat] with what the server says about [message]: its copy of one written here, a change to one, or a new one. */
internal fun mergeChat(chat: List<TogetherChatMessage>, message: TogetherChatMessage): List<TogetherChatMessage> {
    val at = chat.indexOfFirst { it.id == message.id }
    return if (at >= 0) chat.toMutableList().also { it[at] = message } else (chat + message).takeLast(MAX_CHAT)
}

private const val MAX_CHAT = 200

/** Every room this person is in, and what they wrote in each that the server doesn't have yet. */
@Singleton
class TogetherRooms @Inject constructor(
    @ApplicationContext private val context: Context,
    private val memory: ChatMemory,
    private val notifications: ChatNotifications,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val serializer = ListSerializer(SavedRoom.serializer())

    /** The last written in first. */
    val rooms: Flow<List<SavedRoom>> = context.dataStore.data.map { prefs -> read(prefs[Key]).sortedByDescending { it.lastAt } }.distinctUntilChanged()

    private val _pending = MutableStateFlow<Map<String, List<TogetherChatMessage>>>(emptyMap())
    val pending: StateFlow<Map<String, List<TogetherChatMessage>>> = _pending.asStateFlow()

    /** The room on screen: what is written there is being read. */
    private var reading: String? = null
    private var reader: Any? = null

    /** [by] is the page: one page may still be on its way out when the next has already come. */
    fun startReading(code: String, by: Any) {
        reading = code
        reader = by
        markRead(code)
        notifications.clear(code)
    }

    fun stopReading(by: Any) {
        if (reader === by) reading = null
    }

    internal fun isReading(code: String?) = code != null && reading == code

    private fun read(json: String?): List<SavedRoom> =
        json?.let { runCatching { TogetherJson.decodeFromString(serializer, it) }.getOrNull() }.orEmpty()

    private suspend fun edit(how: (List<SavedRoom>) -> List<SavedRoom>) {
        context.dataStore.edit { prefs ->
            val before = read(prefs[Key])
            val after = how(before)
            if (after != before) prefs[Key] = TogetherJson.encodeToString(serializer, after)
        }
    }

    private fun change(code: String, how: (SavedRoom) -> SavedRoom) {
        scope.launch { edit { all -> all.map { if (it.code == code) how(it) else it } } }
    }

    suspend fun find(code: String): SavedRoom? = read(context.dataStore.data.first()[Key]).firstOrNull { it.code == code }

    /** Arrived in [room]: it is one of this person's rooms from now on, and what they wrote on the way goes out. */
    internal fun arrived(room: TogetherRoom, meId: String?, token: String?, base: String, line: RoomLine) {
        if (token == null) return
        scope.launch {
            edit { all ->
                val known = all.firstOrNull { it.code == room.code }
                val missed = known?.let { room.chat.count { m -> m.at > it.lastAt && m.from.id != meId && !m.deleted } } ?: 0
                val unread = if (reading == room.code) 0 else maxOf(known?.unread ?: 0, missed)
                val saved = (known ?: SavedRoom(room.code, token)).copy(token = token, base = base, meId = meId, unread = unread).seeing(room, meId)
                if (known != null) all.map { if (it.code == room.code) saved else it } else all + saved
            }
            val unsent = memory.pending(room.code, TogetherChatMessage.serializer())
            val arrivedKeys = room.chat.mapNotNullTo(HashSet()) { it.key }
            keep(room.code) { now -> (unsent + now).distinctBy { it.key }.filterNot { it.key in arrivedKeys } }
            resend(room.code, line)
            context.dataStore.data.first()[PushToken]?.let { push -> line.send("push") { put("token", push) } }
        }
    }

    private fun SavedRoom.seeing(room: TogetherRoom, meId: String?): SavedRoom {
        val message = room.chat.lastOrNull { !it.deleted }
        return copy(
            name = room.name,
            theme = room.theme,
            people = room.members.filter { it.id != meId }.map { it.name }.take(6),
            last = message?.summary(context) ?: last,
            lastFrom = message?.let { if (it.from.id == meId) "" else it.from.name } ?: lastFrom,
            lastAt = maxOf(message?.at ?: 0L, lastAt).takeIf { it > 0 } ?: System.currentTimeMillis(),
            song = room.playback?.track?.title,
            cover = room.playback?.track?.thumbnail,
        )
    }

    /** The room as it is now, for the list. */
    internal fun learn(room: TogetherRoom, meId: String?) = change(room.code) { it.seeing(room, meId) }

    /** Something new was written in [code]. */
    internal fun heard(code: String, message: TogetherChatMessage, meId: String?) {
        val mine = message.from.id == meId
        if (mine) scope.launch {
            // A server from before keys sends one's own words back without theirs.
            keep(code) { all -> all.firstOrNull { it.key == message.key || (message.key == null && it.text == message.text) }?.let { all - it } ?: all }
        } else if (reading != code) scope.launch {
            // Connected for the music alone, so the server sees no need to push this.
            find(code)?.let { notifications.showRoom(code, it.title(context), message.from.name, message.summary(context), message.at) }
        }
        change(code) {
            it.copy(
                last = message.summary(context),
                lastFrom = if (mine) "" else message.from.name,
                lastAt = maxOf(it.lastAt, message.at),
                unread = if (mine || reading == code) 0 else it.unread + 1,
            )
        }
    }

    /** What a push says about a room that isn't connected. False when this phone no longer has that room. */
    suspend fun heardOf(code: String, from: String, text: String, at: Long): Boolean {
        if (find(code) == null) return false
        edit { all -> all.map { if (it.code == code) it.copy(last = text, lastFrom = from, lastAt = maxOf(it.lastAt, at), unread = it.unread + 1) else it } }
        return true
    }

    /** A push brought a message while the room wasn't connected: whoever wrote it hears that it arrived. */
    internal suspend fun gotByPush(room: SavedRoom, at: Long) {
        val base = room.base.ifEmpty { TogetherServer.base(context) ?: return }
        val body = buildJsonObject { put("token", room.token); put("at", at) }.toString().toRequestBody("application/json".toMediaType())
        val request = Request.Builder().url("$base/v1/rooms/${room.code}/got").post(body).build()
        withContext(Dispatchers.IO) {
            try {
                SharedHttp.client.newCall(request).execute().close()
            } catch (e: IOException) {
                Timber.tag("SanayuTogether").d(e, "arrival not told")
            }
        }
    }

    fun markRead(code: String) = change(code) { if (it.unread > 0) it.copy(unread = 0) else it }

    fun forget(code: String) {
        _pending.update { it - code }
        scope.launch {
            edit { all -> all.filterNot { it.code == code } }
            memory.forget(code)
        }
    }

    /** Written now, shown at once, and sent as soon as there is a connection to send it over. */
    fun say(code: String, me: TogetherPerson, line: RoomLine, text: String, kind: String = TogetherChatMessage.KIND_TEXT, track: TogetherTrack? = null, answering: TogetherChatMessage? = null, scan: Boolean = false) {
        val clean = text.trim().take(500)
        if (clean.isEmpty() && track == null) return
        val message = TogetherChatMessage(
            id = "",
            from = me,
            text = clean,
            at = System.currentTimeMillis(),
            replyTo = answering?.let { TogetherReply(it.id, it.from.name, it.summary(context).take(140)) },
            key = UUID.randomUUID().toString(),
            kind = kind,
            track = track,
            scan = scan && track != null,
        )
        scope.launch { keep(code) { it + message } }
        line.post(message)
    }

    fun drop(code: String, message: TogetherChatMessage) {
        scope.launch { keep(code) { it.filterNot { m -> m.key == message.key } } }
    }

    internal fun resend(code: String, line: RoomLine) = _pending.value[code].orEmpty().forEach { line.post(it) }

    fun hidden(code: String): Flow<Set<String>> = memory.hidden(code)

    fun hide(code: String, message: TogetherChatMessage) {
        scope.launch { memory.hide(code, message.id) }
    }

    private suspend fun keep(code: String, how: (List<TogetherChatMessage>) -> List<TogetherChatMessage>) {
        if (code !in _pending.value) {
            // Written before a restart and not sent since: what is new goes after it, not over it.
            val unsent = memory.pending(code, TogetherChatMessage.serializer())
            _pending.update { if (code in it) it else it + (code to unsent) }
        }
        val before = _pending.value[code].orEmpty()
        _pending.update { it + (code to how(it[code].orEmpty())) }
        val after = _pending.value[code].orEmpty()
        if (after.isNotEmpty() || before.isNotEmpty()) memory.keepPending(code, TogetherChatMessage.serializer(), after)
    }

    private fun RoomLine.post(message: TogetherChatMessage) = send("chat") {
        put("key", message.key)
        put("kind", message.kind)
        put("text", message.text)
        message.track?.let { put("track", TogetherJson.encodeToJsonElement(TogetherTrack.serializer(), it)) }
        if (message.scan) put("scan", true)
        put("replyTo", message.replyTo?.let { TogetherJson.encodeToJsonElement(TogetherReply.serializer(), it) } ?: JsonNull)
    }

    private companion object {
        val Key = stringPreferencesKey("togetherRooms")
        val PushToken = stringPreferencesKey("partnerPushToken")
    }
}

/** What the room is called: its name, or who is in it. */
fun SavedRoom.title(context: Context): String = name ?: people.takeIf { it.isNotEmpty() }?.let { names ->
    if (names.size <= 3) names.joinToString(", ") else context.getString(R.string.rooms_and_more, names.take(2).joinToString(", "), names.size - 2)
} ?: context.getString(R.string.rooms_unnamed)

/** The message in one line. */
internal fun TogetherChatMessage.summary(context: Context): String = when {
    deleted -> context.getString(R.string.chat_deleted)
    track != null -> "🎵 ${track.title}"
    else -> text
}
