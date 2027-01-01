package com.sanayu.music.partner

import android.content.Context
import com.sanayu.music.R
import com.sanayu.music.avatar.myAvatar
import com.sanayu.music.network.pauseBeforeRetry
import com.sanayu.music.together.ChatMemory
import com.sanayu.music.together.TogetherJson
import com.sanayu.music.together.TogetherServer
import com.sanayu.music.together.TogetherSocket
import com.sanayu.music.together.WatchMedia
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min

@Serializable
data class Reaction(val emoji: String, val mine: Boolean = false)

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
    val reactions: List<Reaction> = emptyList(),
    /** An invitation to watch this together. */
    val film: WatchMedia? = null,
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
        const val KIND_STICKER = "sticker"
        const val KIND_FILM = "film"
        const val KIND_DELETED = "deleted"
    }
}

/** The message in one line, for a notification or the list of rooms. */
internal fun ChatMessage.summary(context: Context): String = summaryOf(context, kind, text.ifEmpty { song?.title.orEmpty() })

internal fun summaryOf(context: Context, kind: String?, text: String): String = when (kind) {
    ChatMessage.KIND_HEART -> context.getString(R.string.partner_push_heart)
    ChatMessage.KIND_VOICE -> context.getString(R.string.partner_push_voice)
    ChatMessage.KIND_PHOTO -> context.getString(R.string.partner_push_photo)
    ChatMessage.KIND_SONG -> context.getString(R.string.partner_push_song, text)
    ChatMessage.KIND_STICKER -> text.ifEmpty { context.getString(R.string.chat_sticker) }
    ChatMessage.KIND_DELETED -> context.getString(R.string.chat_deleted)
    "reaction" -> context.getString(R.string.chat_reacted, text)
    else -> Gesture.of(kind)?.let { context.getString(it.label) + " " + it.emoji } ?: text
}

/** How things stand after a quarrel: what was said last, and by whom. */
@Serializable
data class Mood(val kind: String, val mine: Boolean = false, val at: Long = 0)

/** What the two share about their room: two ISO days, its name, its colours and its weather. Any may be unset. */
internal data class SharedDates(
    val since: String? = null,
    val meet: String? = null,
    val room: String? = null,
    val theme: String? = null,
    val weather: String? = null,
    /** Whether the server knows of looks at all. */
    val looks: Boolean = false,
) {
    companion object {
        fun of(json: JsonObject): SharedDates {
            fun field(key: String) = (json[key] as? JsonPrimitive)?.contentOrNull
            return SharedDates(field("since"), field("meet"), field("room"), field("theme"), field("weather"), looks = "theme" in json || "weather" in json)
        }
    }
}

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
    val last: Long = 0,
    val seen: Long = 0,
    val got: Long = 0,
    val id: Long = 0,
    val name: String? = null,
    val playing: PartnerSong? = null,
    val song: PartnerSong? = null,
    val message: ChatMessage? = null,
    val messages: List<ChatMessage> = emptyList(),
    val dates: JsonObject? = null,
    val mood: Mood? = null,
    val ourSong: OurSong? = null,
    val key: String? = null,
    val avatar: String? = null,
    /** What this server knows beyond the first protocol. */
    val features: List<String> = emptyList(),
)

data class ChatState(
    /** Whose conversation this is; empty before one is open. */
    val pair: String = "",
    val connected: Boolean = false,
    val name: String? = null,
    val online: Boolean = false,
    /** When they were last here, or 0 if the server doesn't know. */
    val lastHere: Long = 0,
    val typing: Boolean = false,
    /** The last message of mine they have read. */
    val seenId: Long = 0,
    /** The last message of mine that reached their phone. */
    val gotId: Long = 0,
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

/**
 * One pair's conversation, connected while its page is on screen. Someone linked with several people
 * has a conversation with each; [open] says which one this is about.
 */
@Singleton
class PartnerChat @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: PartnerRepository,
    private val memory: ChatMemory,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val http by lazy { TogetherSocket.httpClient() }
    private val _state = MutableStateFlow(ChatState())
    val state: StateFlow<ChatState> = _state.asStateFlow()

    private var socket: WebSocket? = null
    private var wanted = false
    private var attempts = 0
    private var job: Job? = null
    private var typingJob: Job? = null
    private var retryJob: Job? = null
    private var typingSentAt = 0L
    private var loadingOlder = false

    private var reader: Any? = null

    /** [by] is the page that shows it; only it can close the conversation again. */
    fun open(pair: String, by: Any) {
        if (pair.isEmpty()) return
        reader = by
        if (_state.value.pair != pair) {
            close()
            _state.value = ChatState(pair = pair)
        }
        wanted = true
        attempts = 0
        connect()
    }

    fun close(by: Any) {
        if (reader === by) close()
    }

    /**
     * A push came for message [id] of [pair]. True when that conversation is open, which shows it itself. If it isn't
     * there yet the connection is dead without having said so, and is made anew.
     */
    suspend fun pushed(pair: String, id: Long): Boolean = withContext(Dispatchers.Main) {
        if (!wanted || _state.value.pair != pair) return@withContext false
        if (_state.value.connected && _state.value.messages.none { it.id == id }) socket?.cancel()
        true
    }

    private fun close() {
        wanted = false
        job?.cancel()
        typingJob?.cancel()
        retryJob?.cancel()
        socket?.close(1000, null)
        socket = null
        _state.update { it.copy(connected = false, online = false, typing = false) }
    }

    fun say(text: String, reply: Quote? = null) {
        if (text.isNotBlank()) add(ChatMessage(key = newKey(), mine = true, text = text.trim(), at = System.currentTimeMillis(), reply = reply))
    }

    fun sendSong(song: PartnerSong) =
        add(ChatMessage(key = newKey(), mine = true, kind = ChatMessage.KIND_SONG, song = song, at = System.currentTimeMillis()))

    /** Asks the other to come and watch. An app that doesn't know films shows the words. */
    fun sendFilm(film: WatchMedia) =
        add(ChatMessage(key = newKey(), mine = true, kind = ChatMessage.KIND_FILM, text = "🎬 ${film.title}", film = film, at = System.currentTimeMillis()))

    /** A heart, a hug, a sorry: something said without typing. */
    fun gesture(kind: String) = add(ChatMessage(key = newKey(), mine = true, kind = kind, at = System.currentTimeMillis()))

    /** Takes back one's own sorry, or time apart, without waiting for the other. */
    fun okayNow() = send("okay") {}

    /** One of the app's own stickers: an emoji and a few words, drawn by the phone that shows it. */
    fun sticker(text: String, reply: Quote? = null) =
        add(ChatMessage(key = newKey(), mine = true, kind = ChatMessage.KIND_STICKER, text = text, at = System.currentTimeMillis(), reply = reply))

    /** [emoji] null takes one's own reaction back. */
    fun react(message: ChatMessage, emoji: String?) {
        if (message.pending) return
        val sent = send("react") { put("id", message.id); put("emoji", emoji) }
        if (sent) change(message.key) { it.copy(reactions = it.reactions.filterNot { r -> r.mine } + listOfNotNull(emoji?.let { e -> Reaction(e, mine = true) })) }
    }

    /** Off both phones. False when there is no connection to say so over. */
    fun delete(message: ChatMessage): Boolean {
        if (message.pending) {
            _state.update { it.copy(messages = it.messages.filterNot { m -> m.key == message.key }) }
            keepPending()
            return true
        }
        return send("delete") { put("id", message.id) }
    }

    /** Off this phone only. */
    fun hide(message: ChatMessage) {
        val pair = _state.value.pair
        scope.launch { memory.hide(pair, message.key) }
    }

    /** The room's colours and weather, for both. */
    fun setLook(theme: String?, weather: String?) {
        val pair = _state.value.pair
        scope.launch { repository.keepLook(pair, theme, weather) }
        send("dates") { put("theme", theme); put("weather", weather) }
    }

    private fun change(key: String, how: (ChatMessage) -> ChatMessage) =
        _state.update { it.copy(messages = it.messages.map { m -> if (m.key == key) how(m) else m }) }

    /** [photo] is already on the server ([PartnerRepository.savePhoto]), under [pair]. */
    fun sendPhoto(pair: String, photo: Long, sticker: Boolean = false) {
        if (pair != _state.value.pair) return
        add(ChatMessage(key = newKey(), mine = true, kind = if (sticker) ChatMessage.KIND_STICKER else ChatMessage.KIND_PHOTO, photo = photo, at = System.currentTimeMillis()))
    }

    /** Puts a picture, some words or a song into [pair]'s conversation, open or not; they go out when it next is. */
    suspend fun leave(pair: String, photo: Long?, song: PartnerSong?, words: String = "", sticker: Boolean = false) {
        val now = System.currentTimeMillis()
        val messages = listOfNotNull(
            photo?.let { ChatMessage(key = newKey(), mine = true, kind = if (sticker) ChatMessage.KIND_STICKER else ChatMessage.KIND_PHOTO, photo = it, at = now) },
            words.takeIf { it.isNotBlank() }?.let { ChatMessage(key = newKey(), mine = true, text = it, at = now) },
            song?.let { ChatMessage(key = newKey(), mine = true, kind = ChatMessage.KIND_SONG, song = it, at = now) },
        )
        if (_state.value.pair == pair) messages.forEach(::add)
        else memory.keepPending(pair, ChatMessage.serializer(), memory.pending(pair, ChatMessage.serializer()) + messages)
    }

    fun sendVoice(pair: String, voice: Long, lengthMs: Long) {
        if (pair != _state.value.pair) return
        add(ChatMessage(key = newKey(), mine = true, kind = ChatMessage.KIND_VOICE, voice = voice, length = lengthMs, at = System.currentTimeMillis()))
    }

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

    /** Their phone shows a second tick from here on, whether or not this has been read. */
    private fun got(messages: List<ChatMessage>) {
        messages.lastOrNull { !it.mine }?.let { last -> send("got") { put("id", last.id) } }
    }

    fun loadOlder() {
        val first = _state.value.messages.firstOrNull { !it.pending } ?: return
        if (loadingOlder || !_state.value.hasOlder) return
        loadingOlder = send("history") { put("before", first.id) }
    }

    private fun add(message: ChatMessage) {
        _state.update { it.copy(messages = merge(it.messages, listOf(message))) }
        keepPending()
        if (!post(message)) return
        // Answered in a moment, or the connection is dead without having said so.
        val key = message.key
        scope.launch {
            delay(ANSWER_MS)
            if (wanted && _state.value.connected && _state.value.messages.any { it.key == key && it.pending }) socket?.cancel()
        }
    }

    private fun keepPending() {
        val now = _state.value
        scope.launch { memory.keepPending(now.pair, ChatMessage.serializer(), now.messages.filter { it.pending }) }
    }

    private fun postPending() = _state.value.messages.filter { it.pending }.forEach { post(it) }

    private suspend fun keepLast() {
        val now = _state.value
        val last = now.messages.lastOrNull { !it.pending } ?: return
        repository.keepLast(now.pair, last.summary(context), last.mine, last.at, unread = false)
    }

    private fun post(message: ChatMessage) = send("send") {
        put("key", message.key)
        put("kind", message.kind)
        put("text", message.text)
        message.photo?.let { put("photo", it) }
        message.voice?.let { put("voice", it); put("length", message.length) }
        message.reply?.let { put("reply", it.id) }
        message.film?.let { put("film", TogetherJson.encodeToJsonElement(WatchMedia.serializer(), it)) }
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
            val pair = _state.value.pair
            val credential = repository.credential(pair) ?: return@launch
            val base = TogetherServer.base(context) ?: return@launch
            val unsent = memory.pending(pair, ChatMessage.serializer())
            if (unsent.isNotEmpty()) _state.update { state ->
                // One that got through before the app closed isn't written a second time.
                val known = state.messages.mapTo(HashSet()) { it.key }
                state.copy(messages = merge(state.messages, unsent.filterNot { it.key in known }))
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
        if (unlinked) return repository.refresh(_state.value.pair)
        if (!wanted) return
        val wait = min(20_000L, 700L shl min(attempts++, 5))
        job?.cancel()
        job = scope.launch {
            context.pauseBeforeRetry(wait)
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
                        lastHere = frame.last,
                        seenId = frame.seen,
                        gotId = frame.got,
                        playing = frame.playing,
                        messages = merge(it.messages, frame.messages),
                        hasOlder = it.hasOlder || frame.messages.size >= PAGE,
                        mood = frame.mood,
                        ourSong = frame.ourSong,
                    )
                }
                frame.dates?.let { repository.keepDates(_state.value.pair, SharedDates.of(it)) }
                keepPending()
                keepLast()
                got(frame.messages)
                // What was written while away, or never answered. The key keeps it from arriving twice.
                postPending()
                repository.myName()?.takeIf { it != frame.you }?.let { name -> send("name") { put("name", name) } }
                if ("avatar" in frame.features) {
                    repository.keepAvatar(_state.value.pair, frame.avatar)
                    // The server drops it when it is the one it has.
                    context.myAvatar.first()?.let { mine -> send("avatar") { put("avatar", mine) } }
                }
            }
            "message" -> frame.message?.let { message ->
                _state.update { it.copy(messages = merge(it.messages, listOf(message)), typing = it.typing && message.mine) }
                if (message.mine) keepPending() else got(listOf(message))
                keepLast()
            }
            // Too many at once: the rest goes when the server will take it.
            "slow_down" -> if (retryJob?.isActive != true) retryJob = scope.launch {
                delay(RETRY_MS)
                postPending()
            }
            "history" -> {
                loadingOlder = false
                _state.update { it.copy(messages = merge(it.messages, frame.messages), hasOlder = frame.messages.size >= PAGE) }
            }
            "mood" -> _state.update { it.copy(mood = frame.mood) }
            "dates" -> frame.dates?.let { repository.keepDates(_state.value.pair, SharedDates.of(it)) }
            "typing" -> {
                _state.update { it.copy(typing = true) }
                typingJob?.cancel()
                typingJob = scope.launch {
                    delay(TYPING_EVERY_MS + 1_500)
                    _state.update { it.copy(typing = false) }
                }
            }
            "got" -> _state.update { it.copy(gotId = maxOf(it.gotId, frame.id)) }
            "seen" -> _state.update { it.copy(seenId = maxOf(it.seenId, frame.id)) }
            "online" -> _state.update { it.copy(online = frame.online, lastHere = if (frame.last > 0) frame.last else it.lastHere, typing = it.typing && frame.online) }
            "playing" -> _state.update { it.copy(playing = frame.song) }
            "avatar" -> repository.keepAvatar(_state.value.pair, frame.avatar)
            "name" -> frame.name?.let { name ->
                _state.update { it.copy(name = name) }
                repository.refresh(_state.value.pair)
            }
        }
    }

    private fun newKey() = UUID.randomUUID().toString()

    private companion object {
        const val PAGE = 50
        const val TYPING_EVERY_MS = 2_500L
        const val CLOSE_UNLINKED = 4410
        const val ANSWER_MS = 12_000L
        const val RETRY_MS = 4_000L
    }
}
