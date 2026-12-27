package com.sanayu.music.watch

import android.content.Context
import com.sanayu.music.constants.TogetherDeviceIdKey
import com.sanayu.music.network.pauseBeforeRetry
import com.sanayu.music.partner.ChatMessage
import com.sanayu.music.partner.PartnerChat
import com.sanayu.music.partner.PartnerRepository
import com.sanayu.music.partner.summary
import com.sanayu.music.together.MODE_AWAY
import com.sanayu.music.together.RoomLine
import com.sanayu.music.together.TogetherClock
import com.sanayu.music.together.TogetherChatMessage
import com.sanayu.music.together.TogetherJson
import com.sanayu.music.together.TogetherPerson
import com.sanayu.music.together.TogetherReaction
import com.sanayu.music.together.TogetherReactions
import com.sanayu.music.together.TogetherRoom
import com.sanayu.music.together.TogetherRooms
import com.sanayu.music.together.TogetherServer
import com.sanayu.music.together.TogetherSession
import com.sanayu.music.together.TogetherSocket
import com.sanayu.music.together.TogetherWatch
import com.sanayu.music.together.TogetherWatcher
import com.sanayu.music.together.WatchMedia
import com.sanayu.music.together.after
import com.sanayu.music.together.decode
import com.sanayu.music.together.received
import com.sanayu.music.together.send
import com.sanayu.music.together.str
import com.sanayu.music.together.summary
import com.sanayu.music.utils.dataStore
import com.sanayu.music.utils.get
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import timber.log.Timber

/** Who one watches with. */
sealed interface Place {
    /** Written into an intent. */
    val key: String

    data class Room(val code: String) : Place {
        override val key get() = "room:$code"
    }

    data class Pair(val id: String) : Place {
        override val key get() = "pair:$id"
    }

    companion object {
        fun of(key: String?): Place? = when {
            key == null -> null
            key.startsWith("room:") -> Room(key.removePrefix("room:"))
            key.startsWith("pair:") -> Pair(key.removePrefix("pair:"))
            else -> null
        }
    }
}

/** One line of what is said during the film. */
data class PartyLine(val key: String, val author: String, val text: String, val mine: Boolean, val pending: Boolean)

/**
 * The room's side of a film watched together: where the film is, who is there, and what they say. It knows
 * nothing of the player; [CinemaPlayer] follows [State.watch]. The server's word is the truth, a control
 * pressed here only asks.
 */
class WatchParty(
    private val context: Context,
    private val scope: CoroutineScope,
    val place: Place,
    private val session: TogetherSession,
    private val rooms: TogetherRooms,
    private val partners: PartnerRepository,
    private val chat: PartnerChat,
) : RoomLine {
    enum class Problem { Unreachable, Gone, OldServer }

    data class State(
        val connected: Boolean = false,
        val room: TogetherRoom? = null,
        val meId: String? = null,
        val typing: String? = null,
        val problem: Problem? = null,
        /** Who did the last thing to the film, and what it was. */
        val by: String? = null,
        val action: String? = null,
    ) {
        val watch: TogetherWatch? get() = room?.watch
        val people: List<TogetherWatcher> get() = room?.watchPeople.orEmpty()
        val waitingFor: List<String> get() = people.filter { it.buffering && it.id != meId }.map { it.name }

        /** Whose hand is on the film. The server decides the same way. */
        val canDrive: Boolean
            get() {
                val room = room ?: return false
                val watch = room.watch ?: return true
                return watch.hostId == meId || watch.startedBy == meId || room.hostId == meId || room.ownerId == meId || room.settings.guestsCanControl
            }
        val leads: Boolean get() = room?.watch?.hostId == meId
        /** Whom to ask for a film this phone doesn't have: whoever leads it, or put it on, or else anyone there. */
        val giver: TogetherWatcher?
            get() {
                val others = people.filter { it.id != meId }
                return others.firstOrNull { it.id == room?.watch?.hostId } ?: others.firstOrNull { it.id == room?.watch?.startedBy } ?: others.firstOrNull()
            }
        val leader: String? get() = room?.let { r -> r.members.firstOrNull { it.id == r.watch?.hostId }?.name }
    }

    val clock = TogetherClock()
    private val socket = TogetherSocket(TogetherSocket.httpClient(), scope, clock) { context.pauseBeforeRetry(it) }
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private val _reactions = MutableSharedFlow<TogetherReaction>(extraBufferCapacity = 32)
    val reactions: SharedFlow<TogetherReaction> = _reactions
    private var reactionKey = 0L
    private var token: String? = null
    private var base = ""
    private var typingJob: Job? = null
    private var listenJob: Job? = null
    private var connectJob: Job? = null
    private var here = false

    /** What another phone here says to this one alone: who, their name, and what. */
    var onSignal: ((String, String, JsonElement) -> Unit)? = null
    private var buffering = false

    /** What to put on once the room answers, when this phone brings the film. */
    private var bring: Pair<WatchMedia, Long>? = null

    /** The last lines, those still on their way at the end. */
    val lines: Flow<List<PartyLine>> = when (place) {
        is Place.Room -> combine(state, rooms.pending, rooms.hidden(place.code)) { now, pending, hidden ->
            (now.room?.chat.orEmpty() + pending[place.code].orEmpty())
                .filterNot { it.deleted || it.id in hidden }
                .takeLast(MAX_LINES)
                .map { PartyLine(it.key ?: it.id, it.from.name, it.summary(context), it.pending || it.from.id == now.meId, it.pending) }
        }
        is Place.Pair -> chat.state.map { now ->
            if (now.pair != place.id) emptyList()
            else now.messages.filterNot { it.kind == ChatMessage.KIND_DELETED }.takeLast(MAX_LINES)
                .map { PartyLine(it.key, if (it.mine) "" else now.name.orEmpty(), it.summary(context), it.mine, it.pending) }
        }
    }.distinctUntilChanged()

    fun open(bring: Pair<WatchMedia, Long>? = null) {
        this.bring = bring
        current = this
        // The same room's music and its film would both want the loudspeaker.
        val music = session.state.value
        if (music.active && (music.code == (place as? Place.Room)?.code || music.pairId == (place as? Place.Pair)?.id)) session.park(bringBackOwn = false)
        listenJob = scope.launch {
            socket.events.collect { event ->
                when (event) {
                    is TogetherSocket.Event.Message -> runCatching { onMessage(event.type, event.body) }.onFailure { Timber.tag(TAG).w(it, "bad ${event.type}") }
                    is TogetherSocket.Event.Dropped -> {
                        _state.update { it.copy(connected = false, typing = null) }
                        if (!event.retrying && _state.value.problem == null) _state.update { it.copy(problem = Problem.Gone) }
                    }
                    is TogetherSocket.Event.Opened -> Unit
                }
            }
        }
        connectJob = scope.launch { connect() }
        if (place is Place.Pair) chat.open(place.id, this)
    }

    private suspend fun connect() {
        var key: String? = null
        val code = when (place) {
            is Place.Room -> {
                val saved = rooms.find(place.code) ?: return fail(Problem.Gone)
                token = saved.token
                base = saved.base.ifEmpty { TogetherServer.base(context) ?: return fail(Problem.Unreachable) }
                rooms.startReading(place.code, this)
                place.code
            }
            is Place.Pair -> {
                base = TogetherServer.base(context) ?: return fail(Problem.Unreachable)
                var room = partners.room(place.id)
                var tries = 0
                while (room == null) {
                    if (++tries > 6) return fail(Problem.Unreachable)
                    context.pauseBeforeRetry(1_500L * tries)
                    room = partners.room(place.id)
                }
                key = room.key
                room.code
            }
        }
        clock.reset()
        socket.hello = {
            buildJsonObject {
                put("t", "hello")
                put("v", 1)
                put("name", session.displayName)
                session.face?.let { put("avatar", it) }
                put("device", context.dataStore.get(TogetherDeviceIdKey, ""))
                put("mode", MODE_AWAY)
                if (place is Place.Room) put("stay", true)
                token?.let { put("token", it) }
                key?.let { put("key", it) }
            }
        }
        socket.open(TogetherServer.socketUrl(base, code))
    }

    /** Tries again after a [Problem]. */
    fun again() {
        _state.update { it.copy(problem = null) }
        connectJob?.cancel()
        connectJob = scope.launch { connect() }
    }

    private fun fail(why: Problem) = _state.update { it.copy(connected = false, problem = why) }

    fun close() {
        if (current === this) current = null
        // Leaving while it still looks for the room must not end in joining it.
        connectJob?.cancel()
        listenJob?.cancel()
        typingJob?.cancel()
        bring = null
        send("watch.here") { put("on", false) }
        socket.close()
        socket.hello = null
        when (place) {
            is Place.Room -> rooms.stopReading(this)
            is Place.Pair -> chat.close(this)
        }
    }

    override fun send(frame: JsonObject): Boolean = _state.value.connected && socket.send(frame)

    /** Puts [media] on for everyone. */
    fun show(media: WatchMedia, positionMs: Long) {
        val sent = send("watch.start") {
            put("media", TogetherJson.encodeToJsonElement(WatchMedia.serializer(), media))
            put("positionMs", positionMs)
        }
        if (!sent) bring = media to positionMs
    }

    /** False when it couldn't be asked for. */
    fun control(action: String, positionMs: Long? = null, rate: Float? = null): Boolean = send("watch.control") {
        put("action", action)
        positionMs?.let { put("positionMs", it) }
        rate?.let { put("rate", it) }
    }

    fun stop() = send("watch.stop")

    /** Said to one other member only; the room passes it on and forgets it. */
    fun signal(to: String, data: JsonElement): Boolean = send("signal") { put("to", to); put("data", data) }

    /** Said when the film opens here, and each time it begins or ends loading. */
    fun here(loading: Boolean) {
        if (here && loading == buffering) return
        here = true
        buffering = loading
        send("watch.here") { put("on", true); put("buffering", loading) }
    }

    fun say(text: String) {
        val now = _state.value
        when (place) {
            is Place.Room -> rooms.say(place.code, TogetherPerson(now.meId, session.displayName), this, text)
            is Place.Pair -> chat.say(text)
        }
    }

    fun typing() {
        if (place is Place.Pair) chat.typing() else send("chat.typing")
    }

    fun react(emoji: String) {
        if (emoji in TogetherReactions) send("react") { put("emoji", emoji) }
    }

    private fun onMessage(type: String, body: JsonObject) {
        when (type) {
            "welcome" -> {
                val room = body.decode("room", TogetherRoom.serializer()) ?: return
                val you = body["you"]?.jsonObject ?: return
                (body["s"] as? JsonPrimitive)?.longOrNull?.let { clock.seed(it, System.currentTimeMillis()) }
                val meId = you.str("id")
                token = you.str("token") ?: token
                val able = (body["features"] as? JsonArray)?.any { (it as? JsonPrimitive)?.contentOrNull == "watch" } == true
                if (!able) {
                    socket.close()
                    return fail(Problem.OldServer)
                }
                _state.update { it.copy(connected = true, room = room, meId = meId, problem = null) }
                if (place is Place.Room) {
                    rooms.arrived(room, meId, token, base, this)
                    received(room, meId)
                }
                // Watching already: a reconnect says so again.
                here = false
                here(buffering)
                bring?.let { (media, at) ->
                    bring = null
                    val showing = room.watch?.media
                    if (showing?.sameAs(media) != true) {
                        show(media, at)
                        // In a couple's chat the invitation is a message, so it also reaches a phone whose app is closed.
                        if (place is Place.Pair) chat.sendFilm(media)
                    }
                }
            }
            "ended", "removed" -> {
                (place as? Place.Room)?.let { rooms.forget(it.code) }
                socket.close()
                fail(Problem.Gone)
            }
            "waiting", "denied" -> {
                socket.close()
                fail(Problem.Gone)
            }
            "error" -> if (body.str("code") == "no_room" || body.str("code") == "ended") {
                socket.close()
                fail(Problem.Gone)
            }
            "react" -> {
                val from = body["from"]?.jsonObject
                _reactions.tryEmit(TogetherReaction(body.str("emoji") ?: return, from?.str("name").orEmpty(), from?.str("id") == _state.value.meId, ++reactionKey))
            }
            "signal" -> {
                val from = body["from"]?.jsonObject ?: return
                onSignal?.invoke(from.str("id") ?: return, from.str("name").orEmpty(), body["data"] ?: return)
            }
            "chat.typing" -> body["from"]?.jsonObject?.str("name")?.let { name ->
                _state.update { it.copy(typing = name) }
                typingJob?.cancel()
                typingJob = scope.launch {
                    delay(4_000)
                    _state.update { it.copy(typing = null) }
                }
            }
            else -> {
                val room = _state.value.room ?: return
                val changed = room.after(type, body) ?: return
                _state.update {
                    it.copy(
                        room = changed,
                        typing = if (type == "chat") null else it.typing,
                        by = if (type == "watch") body["by"]?.jsonObject?.str("name") else it.by,
                        action = if (type == "watch") body.str("action") else it.action,
                    )
                }
                if (place is Place.Room) {
                    if (type == "chat") body.decode("message", TogetherChatMessage.serializer())?.let {
                        rooms.heard(place.code, it, _state.value.meId)
                        received(changed, _state.value.meId)
                    } else if (type == "room") rooms.learn(changed, _state.value.meId)
                }
            }
        }
    }

    companion object {
        private const val TAG = "SanayuWatch"
        private const val MAX_LINES = 60

        /** The one that is open. */
        internal var current: WatchParty? = null
            private set
    }
}
