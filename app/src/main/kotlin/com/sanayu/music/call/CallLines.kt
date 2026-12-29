package com.sanayu.music.call

import android.content.Context
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import com.sanayu.music.network.pauseBeforeRetry
import com.sanayu.music.partner.PartnerRepository
import com.sanayu.music.together.TogetherJson
import com.sanayu.music.together.TogetherServer
import com.sanayu.music.together.TogetherSocket
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min
import kotlin.random.Random

/**
 * One connection per linked pair, on which calls are announced. Open while the app is on screen, so that a call
 * rings here without any push, and for as long as a call lasts. The conversation has a connection of its own
 * ([com.sanayu.music.partner.PartnerChat]): that one says "is looking at the chat", which this one must not.
 */
@Singleton
class CallLines @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: PartnerRepository,
) : CallWire {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val http by lazy { TogetherSocket.httpClient() }
    override var listener: ((LineEvent) -> Unit)? = null

    private val lines = HashMap<String, Line>()
    private val held = HashSet<String>()
    private var linked = emptySet<String>()
    private var onScreen = false
    private var started = false

    /** Called once, on the main thread. */
    fun start() {
        if (started) return
        started = true
        ProcessLifecycleOwner.get().lifecycle.addObserver(LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START || event == Lifecycle.Event.ON_STOP) {
                onScreen = event == Lifecycle.Event.ON_START
                sort()
            }
        })
        scope.launch {
            repository.partners.map { all -> all.filter { it.joined }.mapTo(HashSet()) { it.id } }.distinctUntilChanged().collect {
                linked = it
                sort()
            }
        }
    }

    private fun wanted(pair: String) = pair in held || (onScreen && pair in linked)

    private fun sort() {
        (held + linked).forEach { if (wanted(it) && it !in lines) lines[it] = Line(it).also(Line::connect) }
        lines.keys.filterNot(::wanted).forEach { lines.remove(it)?.close() }
    }

    override fun hold(pair: String) {
        held += pair
        sort()
        lines[pair]?.beat()
    }

    override fun release(pair: String) {
        held -= pair
        sort()
    }

    override fun hurry(pair: String) {
        lines[pair]?.let { it.attempts = 0; it.connect() }
    }

    override fun isUp(pair: String) = lines[pair]?.up == true

    override fun send(pair: String, frame: JsonObject): Boolean =
        lines[pair]?.takeIf { it.up }?.socket?.send(frame.toString()) ?: false

    private inner class Line(val pair: String) {
        var socket: WebSocket? = null
        var up = false
        var attempts = 0
        private var job: Job? = null
        private var pulse: Job? = null
        private var answered = true

        fun connect() {
            job?.cancel()
            pulse?.cancel()
            up = false
            socket?.cancel()
            socket = null
            job = scope.launch {
                val credential = repository.credential(pair) ?: return@launch
                val base = TogetherServer.base(context) ?: return@launch
                val request = Request.Builder().url("$base/v1/pairs/call/socket").header("Authorization", "Bearer $credential").build()
                socket = http.newWebSocket(request, Listener())
            }
        }

        fun close() {
            job?.cancel()
            pulse?.cancel()
            up = false
            socket?.close(1000, null)
            socket = null
        }

        /** Notices a dead connection long before the network says so; sooner when a call hangs on it. */
        fun beat() {
            pulse?.cancel()
            if (!up) return
            answered = true
            pulse = scope.launch {
                while (isActive) {
                    delay(if (pair in held) CALL_BEAT_MS else IDLE_BEAT_MS)
                    if (!answered) return@launch connect()
                    answered = false
                    socket?.send("ping")
                }
            }
        }

        private fun dropped(status: Int?) {
            val was = up
            up = false
            socket = null
            pulse?.cancel()
            val unlinked = status == 401 || status == CLOSE_UNLINKED
            if (was || unlinked) listener?.invoke(LineEvent.Down(pair, unlinked))
            if (unlinked) {
                scope.launch { repository.refresh(pair) }
                return
            }
            // A server from before there were calls: no use in asking often.
            val wait = if (status == 404) OLD_SERVER_MS else min(20_000L, 700L shl min(attempts++, 5)) + Random.nextLong(0, 400)
            job?.cancel()
            job = scope.launch {
                context.pauseBeforeRetry(wait)
                if (wanted(pair)) connect()
            }
        }

        private inner class Listener : WebSocketListener() {
            // OkHttp calls from its own thread; everything here belongs to the main one.
            private fun onMain(webSocket: WebSocket, block: () -> Unit) {
                scope.launch(Dispatchers.Main) { if (webSocket === socket) block() }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (text == "pong") return onMain(webSocket) { answered = true }
                val body = runCatching { TogetherJson.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
                val type = (body["t"] as? JsonPrimitive)?.contentOrNull ?: return
                onMain(webSocket) {
                    answered = true
                    if (type != "call.hello") return@onMain listener?.invoke(LineEvent.Said(pair, type, body)) ?: Unit
                    up = true
                    attempts = 0
                    beat()
                    val call = body["call"]?.let { runCatching { TogetherJson.decodeFromJsonElement(WireCall.serializer(), it) }.getOrNull() }
                    listener?.invoke(LineEvent.Up(pair, call))
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = onMain(webSocket) { dropped(code) }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                val status = response?.code
                onMain(webSocket) { dropped(status) }
            }
        }
    }

    private companion object {
        const val CLOSE_UNLINKED = 4410
        const val IDLE_BEAT_MS = 20_000L
        const val CALL_BEAT_MS = 7_000L
        const val OLD_SERVER_MS = 10 * 60_000L
    }
}
