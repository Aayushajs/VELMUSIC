package com.sanayu.music.partner

import android.content.Context
import com.sanayu.music.together.TogetherJson
import com.sanayu.music.together.TogetherServer
import com.sanayu.music.together.TogetherSocket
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
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min

/** The message another one answers, as much of it as a bubble shows. */
@Serializable
data class Quote(val id: Long, val mine: Boolean = false, val kind: String = ChatMessage.KIND_TEXT, val text: String = "")

@Serializable
data class ChatMessage(
    val id: Long = 0,
    val key: String,
    val mine: Boolean = false,
    val kind: String = KIND_TEXT,
    val text: String = "",
    val song: PartnerSong? = null,
    val at: Long = 0,
    val reply: Quote? = null,
    /** The number of a picture kept on the server. */
    val photo: Long? = null,
    /** A recording kept on the server, and how long it is in milliseconds. */
    val voice: Long? = null,
    val length: Long? = null,
) {
    /** Written here and not yet answered by the server. */
    val pending: Boolean get() = id == 0L

    fun quoted() = Quote(id, mine, kind, text.ifEmpty { song?.title.orEmpty() }.take(140))

    companion object {
        const val KIND_TEXT = "text"
        const val KIND_SONG = "song"
        const val KIND_HEART = "heart"
        const val KIND_PHOTO = "photo"
        const val KIND_VOICE = "voice"
    }
}

/** How things stand after a quarrel: what was said last, and by whom. */
@Serializable
data class Mood(val kind: String, val mine: Boolean = false, val at: Long = 0)

/** Two ISO days and the name the two gave their room; any may be unset. */
@Serializable
data class SharedDates(val since: String? = null, val meet: String? = null, val room: String? = null)

@Serializable
data class OurSong(val id: String, val title: String, val artist: String = "", val thumbnail: String = "", val times: Int = 0) {
    fun song() = PartnerSong(id, title, artist, thumbnail)
}

@Serializable
private data class Frame(
    val t: String,
    val you: String? = null,
    val partner: String? = null,
    val online: Boolean = false,
    val seen: Long = 0,
    val id: Long = 0,
    val name: String? = null,
    val playing: PartnerSong? = null,
    val song: PartnerSong? = null,
    val message: ChatMessage? = null,
    val messages: List<ChatMessage> = emptyList(),
    val dates: SharedDates? = null,
    val mood: Mood? = null,
    val ourSong: OurSong? = null,
)

data class ChatState(
    val connected: Boolean = false,
    val name: String? = null,
    val online: Boolean = false,
    val typing: Boolean = false,
    /** The last message of mine they have read. */
    val seenId: Long = 0,
    val playing: PartnerSong? = null,
    /** Oldest first; the ones still being sent at the end. */
    val messages: List<ChatMessage> = emptyList(),
    val hasOlder: Boolean = false,
    val mood: Mood? = null,
    val ourSong: OurSong? = null,
)

/** [known] with [news] added: the server's copy replaces the one written here, and order follows its ids. */
internal fun merge(known: List<ChatMessage>, news: List<ChatMessage>): List<ChatMessage> {
    val byKey = LinkedHashMap<String, ChatMessage>()
    known.forEach { byKey[it.key] = it }
    news.forEach { byKey[it.key] = it }
    val (pending, saved) = byKey.values.partition { it.pending }
    return saved.sortedBy { it.id } + pending
}

/** The two phones' conversation, connected while its page is on screen. */
@Singleton
class PartnerChat @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: PartnerRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val http by lazy { TogetherSocket.httpClient() }
    private val _state = MutableStateFlow(ChatState())
    val state: StateFlow<ChatState> = _state.asStateFlow()

    private var socket: WebSocket? = null
    private var pair: String? = null
    private var wanted = false
    private var attempts = 0
    private var job: Job? = null
    private var typingJob: Job? = null
    private var typingSentAt = 0L
    private var loadingOlder = false

    fun open() {
        wanted = true
        attempts = 0
        connect()
    }

    fun close() {
        wanted = false
        job?.cancel()
        typingJob?.cancel()
        socket?.close(1000, null)
        socket = null
        _state.update { it.copy(connected = false, online = false, typing = false) }
    }

    fun say(text: String, reply: Quote? = null) {
        if (text.isNotBlank()) add(ChatMessage(key = newKey(), mine = true, text = text.trim(), at = System.currentTimeMillis(), reply = reply))
    }

    fun sendSong(song: PartnerSong) =
        add(ChatMessage(key = newKey(), mine = true, kind = ChatMessage.KIND_SONG, song = song, at = System.currentTimeMillis()))

    /** A heart, a hug, a sorry: something said without typing. */
    fun gesture(kind: String) = add(ChatMessage(key = newKey(), mine = true, kind = kind, at = System.currentTimeMillis()))

    /** Takes back one's own sorry, or time apart, without waiting for the other. */
    fun okayNow() = send("okay") {}

    /** [photo] is already on the server ([PartnerRepository.savePhoto]). */
    fun sendPhoto(photo: Long, caption: String) =
        add(ChatMessage(key = newKey(), mine = true, kind = ChatMessage.KIND_PHOTO, photo = photo, text = caption, at = System.currentTimeMillis()))

    fun sendVoice(voice: Long, lengthMs: Long) =
        add(ChatMessage(key = newKey(), mine = true, kind = ChatMessage.KIND_VOICE, voice = voice, length = lengthMs, at = System.currentTimeMillis()))

    fun setDate(key: String, day: String?) {
        send("dates") { put(key, day) }
    }

    /** Null goes back to the two names. */
    fun nameRoom(name: String?) {
        send("dates") { put("room", name) }
    }

    fun typing() {
        val now = System.currentTimeMillis()
        if (now - typingSentAt < TYPING_EVERY_MS) return
        typingSentAt = now
        send("typing")
    }

    fun seen(id: Long) {
        if (id > 0) send("seen") { put("id", id) }
    }

    fun loadOlder() {
        val first = _state.value.messages.firstOrNull { !it.pending } ?: return
        if (loadingOlder || !_state.value.hasOlder) return
        loadingOlder = send("history") { put("before", first.id) }
    }

    private fun add(message: ChatMessage) {
        _state.update { it.copy(messages = merge(it.messages, listOf(message))) }
        post(message)
    }

    private fun post(message: ChatMessage) = send("send") {
        put("key", message.key)
        put("kind", message.kind)
        put("text", message.text)
        message.photo?.let { put("photo", it) }
        message.voice?.let { put("voice", it); put("length", message.length) }
        message.reply?.let { put("reply", it.id) }
        message.song?.let { put("song", TogetherJson.encodeToJsonElement(PartnerSong.serializer(), it)) }
    }

    private fun send(type: String, fields: JsonObjectBuilder.() -> Unit = {}): Boolean {
        if (!_state.value.connected) return false
        val frame: JsonObject = buildJsonObject { put("t", type); fields() }
        return socket?.send(frame.toString()) ?: false
    }

    private fun connect() {
        job?.cancel()
        job = scope.launch {
            val credential = repository.credential() ?: return@launch
            val base = TogetherServer.base(context) ?: return@launch
            if (pair != credential) {
                // Another partner, another conversation.
                pair = credential
                _state.value = ChatState()
            }
            val request = Request.Builder()
                .url("$base/v1/pairs/socket")
                .header("Authorization", "Bearer $credential")
                .build()
            socket?.cancel()
            socket = http.newWebSocket(request, Listener())
        }
    }

    private inner class Listener : WebSocketListener() {
        // OkHttp calls from its own thread; everything here belongs to the main one.
        private fun onMain(webSocket: WebSocket, block: suspend () -> Unit) {
            scope.launch(Dispatchers.Main) { if (webSocket === socket) block() }
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val frame = runCatching { TogetherJson.decodeFromString(Frame.serializer(), text) }.getOrNull() ?: return
            onMain(webSocket) { receive(frame) }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) =
            onMain(webSocket) { dropped(unlinked = code == CLOSE_UNLINKED) }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            val unlinked = response?.code == 401
            onMain(webSocket) { dropped(unlinked) }
        }
    }

    private suspend fun dropped(unlinked: Boolean) {
        socket = null
        loadingOlder = false
        _state.update { it.copy(connected = false, online = false, typing = false) }
        if (unlinked) return repository.refresh()
        if (!wanted) return
        val wait = min(20_000L, 700L shl min(attempts++, 5))
        job?.cancel()
        job = scope.launch {
            delay(wait)
            if (wanted) connect()
        }
    }

    private suspend fun receive(frame: Frame) {
        when (frame.t) {
            "hello" -> {
                attempts = 0
                loadingOlder = false
                _state.update {
                    it.copy(
                        connected = true,
                        name = frame.partner,
                        online = frame.online,
                        seenId = frame.seen,
                        playing = frame.playing,
                        messages = merge(it.messages, frame.messages),
                        hasOlder = it.hasOlder || frame.messages.size >= PAGE,
                        mood = frame.mood,
                        ourSong = frame.ourSong,
                    )
                }
                frame.dates?.let { repository.keepDates(it) }
                // What was written while away, or never answered. The key keeps it from arriving twice.
                _state.value.messages.filter { it.pending }.forEach { post(it) }
                repository.myName()?.takeIf { it != frame.you }?.let { name -> send("name") { put("name", name) } }
            }
            "message" -> frame.message?.let { message ->
                _state.update { it.copy(messages = merge(it.messages, listOf(message)), typing = it.typing && message.mine) }
            }
            "history" -> {
                loadingOlder = false
                _state.update { it.copy(messages = merge(it.messages, frame.messages), hasOlder = frame.messages.size >= PAGE) }
            }
            "mood" -> _state.update { it.copy(mood = frame.mood) }
            "dates" -> frame.dates?.let { repository.keepDates(it) }
            "typing" -> {
                _state.update { it.copy(typing = true) }
                typingJob?.cancel()
                typingJob = scope.launch {
                    delay(TYPING_EVERY_MS + 1_500)
                    _state.update { it.copy(typing = false) }
                }
            }
            "seen" -> _state.update { it.copy(seenId = maxOf(it.seenId, frame.id)) }
            "online" -> _state.update { it.copy(online = frame.online, typing = it.typing && frame.online) }
            "playing" -> _state.update { it.copy(playing = frame.song) }
            "name" -> frame.name?.let { name ->
                _state.update { it.copy(name = name) }
                repository.refresh()
            }
        }
    }

    private fun newKey() = UUID.randomUUID().toString()

    private companion object {
        const val PAGE = 50
        const val TYPING_EVERY_MS = 2_500L
        const val CLOSE_UNLINKED = 4410
    }
}
