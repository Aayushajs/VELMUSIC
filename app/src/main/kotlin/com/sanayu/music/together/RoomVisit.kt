package com.sanayu.music.together

import android.content.Context
import com.sanayu.music.constants.TogetherDeviceIdKey
import com.sanayu.music.network.pauseBeforeRetry
import com.sanayu.music.utils.dataStore
import com.sanayu.music.utils.get
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Looking into one of one's rooms without its music: the chat, who is there, what is on. The phone goes on
 * playing whatever it was, be that its owner's own songs or another room's ([TogetherSession]).
 */
@Singleton
class RoomVisit @Inject constructor(
    @ApplicationContext private val context: Context,
    private val session: TogetherSession,
    private val rooms: TogetherRooms,
) : RoomLine {
    data class State(
        val code: String? = null,
        val room: TogetherRoom? = null,
        val meId: String? = null,
        val connected: Boolean = false,
        /** The room is gone, or this person is no longer in it. */
        val ended: TogetherSession.Ending? = null,
        val typing: String? = null,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val clock = TogetherClock()
    private val socket = TogetherSocket(TogetherSocket.httpClient(), scope, clock) { context.pauseBeforeRetry(it) }
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private var token: String? = null
    private var base = ""
    private var typingJob: Job? = null
    private var retryJob: Job? = null

    init {
        scope.launch {
            socket.events.collect { event ->
                when (event) {
                    is TogetherSocket.Event.Message -> runCatching { onMessage(event.type, event.body) }.onFailure { Timber.tag(TAG).w(it, "bad ${event.type}") }
                    is TogetherSocket.Event.Dropped -> _state.update { it.copy(connected = false, typing = null) }
                    is TogetherSocket.Event.Opened -> Unit
                }
            }
        }
    }

    private var visitor: Any? = null

    /** [by] is the page that looks in; only it can end the visit again. */
    fun open(code: String, by: Any) {
        visitor = by
        if (_state.value.code == code && _state.value.ended == null) return
        close()
        _state.value = State(code = code)
        scope.launch {
            val saved = rooms.find(code)
            if (_state.value.code != code) return@launch
            if (saved == null) {
                _state.update { it.copy(ended = TogetherSession.Ending.NoSession) }
                return@launch
            }
            token = saved.token
            base = saved.base.ifEmpty { TogetherServer.base(context) ?: return@launch }
            clock.reset()
            socket.hello = {
                buildJsonObject {
                    put("t", "hello")
                    put("v", 1)
                    put("name", session.displayName)
                    session.face?.let { put("avatar", it) }
                    put("device", context.dataStore.get(TogetherDeviceIdKey, ""))
                    put("mode", MODE_AWAY)
                    put("stay", true)
                    put("token", saved.token)
                }
            }
            socket.open(TogetherServer.socketUrl(base, code))
        }
    }

    fun close(by: Any) {
        if (visitor === by) close()
    }

    private fun close() {
        socket.close()
        socket.hello = null
        typingJob?.cancel()
        retryJob?.cancel()
        _state.value = State()
    }

    /** Out of the room for good. */
    fun leave() {
        val code = _state.value.code ?: return
        send("leave")
        rooms.forget(code)
        close()
    }

    override fun send(frame: JsonObject): Boolean = _state.value.connected && socket.send(frame)

    private fun ended(why: TogetherSession.Ending) {
        val code = _state.value.code ?: return
        rooms.forget(code)
        socket.close()
        _state.update { it.copy(connected = false, ended = why) }
    }

    private fun onMessage(type: String, body: JsonObject) {
        when (type) {
            "welcome" -> {
                val room = body.decode("room", TogetherRoom.serializer()) ?: return
                val you = body["you"]?.jsonObject ?: return
                body["s"]?.let { (it as? JsonPrimitive)?.longOrNull }?.let { clock.seed(it, System.currentTimeMillis()) }
                val meId = you.str("id")
                _state.update { it.copy(room = room, meId = meId, connected = true) }
                rooms.arrived(room, meId, you.str("token") ?: token, base, this)
                received(room, meId)
            }
            "ended" -> ended(TogetherSession.Ending.HostEnded)
            "removed" -> ended(TogetherSession.Ending.Removed)
            // A token the server no longer knows is answered with a knock on the door; that isn't what looking in is for.
            "waiting", "denied" -> ended(TogetherSession.Ending.NoSession)
            "error" -> when (body.str("code")) {
                "no_room" -> ended(TogetherSession.Ending.NoSession)
                "ended" -> ended(TogetherSession.Ending.HostEnded)
            }
            "chat.refused" -> retry()
            "chat.typing" -> body["from"]?.jsonObject?.str("name")?.let { name ->
                _state.update { it.copy(typing = name) }
                typingJob?.cancel()
                typingJob = scope.launch {
                    delay(TYPING_MS)
                    _state.update { it.copy(typing = null) }
                }
            }
            else -> {
                val room = _state.value.room ?: return
                val changed = room.after(type, body) ?: return
                _state.update { it.copy(room = changed, typing = if (type == "chat") null else it.typing) }
                val message = if (type == "chat") body.decode("message", TogetherChatMessage.serializer()) else null
                if (message != null) {
                    rooms.heard(room.code, message, _state.value.meId)
                    received(changed, _state.value.meId)
                } else if (type == "room") rooms.learn(changed, _state.value.meId)
            }
        }
    }

    private fun retry() {
        if (retryJob?.isActive == true) return
        retryJob = scope.launch {
            delay(RETRY_MS)
            _state.value.code?.let { rooms.resend(it, this@RoomVisit) }
        }
    }

    private companion object {
        const val TAG = "SanayuTogether"
    }
}

internal const val TYPING_MS = 4_000L
internal const val RETRY_MS = 6_000L

/** The room once the server has said [type]; null when that says nothing about the room itself. */
internal fun TogetherRoom.after(type: String, body: JsonObject): TogetherRoom? = when (type) {
    "room" -> copy(
        hostId = body.str("hostId") ?: hostId,
        ownerId = if ("ownerId" in body) body.str("ownerId") else ownerId,
        name = if ("name" in body) body.str("name") else name,
        theme = if ("theme" in body) body.str("theme") else theme,
        settings = body.decode("settings", TogetherSettings.serializer()) ?: settings,
        members = body.decode("members", kotlinx.serialization.builtins.ListSerializer(TogetherMember.serializer())) ?: members,
        requests = body.decode("requests", kotlinx.serialization.builtins.ListSerializer(TogetherRequest.serializer())) ?: requests,
        skip = body.decode("skip", TogetherSkip.serializer()) ?: skip,
    )
    "playback" -> body.decode("playback", TogetherPlayback.serializer())?.let { copy(playback = it) }
    "queue" -> body.decode("queue", kotlinx.serialization.builtins.ListSerializer(TogetherQueueItem.serializer()))?.let { copy(queue = it) }
    "chat", "chat.update" -> body.decode("message", TogetherChatMessage.serializer())?.let { copy(chat = mergeChat(chat, it)) }
    "chat.mark" -> {
        val id = body.str("id")
        val got = (body["got"] as? JsonPrimitive)?.longOrNull ?: 0
        val seen = (body["seen"] as? JsonPrimitive)?.longOrNull ?: 0
        copy(members = members.map { if (it.id == id) it.copy(got = got, seen = seen) else it })
    }
    "watch" -> copy(watch = body.decode("watch", TogetherWatch.serializer()))
    "films" -> body.decode("films", kotlinx.serialization.builtins.ListSerializer(RoomFilm.serializer()))?.let { copy(films = it) }
    "night" -> copy(night = body.decode("night", RoomNight.serializer()))
    "watch.people" -> body.decode("people", kotlinx.serialization.builtins.ListSerializer(TogetherWatcher.serializer()))?.let { copy(watchPeople = it) }
    "request" -> {
        val id = body.str("id")
        val name = body.str("name")
        if (id == null || name == null) null else copy(requests = requests.filterNot { it.id == id } + TogetherRequest(id, name))
    }
    "request.cancel" -> copy(requests = requests.filterNot { it.id == body.str("id") })
    else -> null
}

internal fun <T> JsonObject.decode(key: String, serializer: kotlinx.serialization.KSerializer<T>): T? =
    get(key)?.let { runCatching { TogetherJson.decodeFromJsonElement(serializer, it) }.getOrNull() }

internal fun JsonObject.str(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull
