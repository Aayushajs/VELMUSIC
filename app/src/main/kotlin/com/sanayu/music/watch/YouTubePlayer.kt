package com.sanayu.music.watch

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlin.math.abs

/**
 * YouTube's own embedded player, driven like any other. YouTube allows its videos to be shown only this way:
 * with its own controls, nothing lying over it, and only while it is on the screen. A media item's id is the
 * video's. Main thread only.
 */
@OptIn(UnstableApi::class)
class YouTubePlayer(private val context: Context, private val onTouched: (Touch) -> Unit) : SimpleBasePlayer(Looper.getMainLooper()) {
    /** What was pressed on YouTube's own controls. */
    sealed interface Touch {
        data class Play(val on: Boolean) : Touch
        data class Seek(val toMs: Long) : Touch
    }

    /** Another one after the system ended the page behind the first. */
    var view by mutableStateOf(newView())
        private set
    private val main = Handler(Looper.getMainLooper())
    private var item: MediaItem? = null
    private var state = Player.STATE_IDLE
    private var error: PlaybackException? = null
    private var want = false
    private var ready = false
    private var moving = false
    private var atMs = 0L
    private var atTime = 0L
    private var lengthMs = 0L
    private var loadedMs = 0L
    private var rate = 1f
    /** When this app last told the page something: what it says just after is the answer to that. */
    private var toldAt = 0L
    /** Tells the page that is on now from what an older one still says. */
    private var page = 0

    override fun getState(): State {
        val now = item
        return State.Builder()
            .setAvailableCommands(Commands)
            .setPlayWhenReady(want, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackParameters(PlaybackParameters(rate))
            .setPlaybackState(if (now == null && state != Player.STATE_IDLE) Player.STATE_ENDED else state)
            .setPlayerError(error.takeIf { state == Player.STATE_IDLE })
            .apply {
                if (now == null) return@apply
                val length = if (lengthMs > 0) lengthMs * 1000 else C.TIME_UNSET
                setPlaylist(listOf(MediaItemData.Builder(now.mediaId).setMediaItem(now).setDurationUs(length).setIsSeekable(true).build()))
                val at = position()
                setContentPositionMs(if (moving && state == Player.STATE_READY) PositionSupplier.getExtrapolating(at, rate) else PositionSupplier.getConstant(at))
                setContentBufferedPositionMs(PositionSupplier.getConstant(maxOf(loadedMs, at)))
            }
            .build()
    }

    private fun position(): Long {
        val on = if (moving && state == Player.STATE_READY) ((SystemClock.elapsedRealtime() - atTime) * rate).toLong() else 0
        return (atMs + on).let { if (lengthMs > 0) it.coerceAtMost(lengthMs) else it }
    }

    private fun setAt(ms: Long) {
        atMs = ms
        atTime = SystemClock.elapsedRealtime()
    }

    override fun handleSetMediaItems(items: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long): ListenableFuture<*> {
        item = items.firstOrNull()
        moving = false
        lengthMs = 0
        loadedMs = 0
        setAt(if (startPositionMs == C.TIME_UNSET) 0 else startPositionMs)
        if (state != Player.STATE_IDLE) open()
        return Futures.immediateVoidFuture()
    }

    override fun handlePrepare(): ListenableFuture<*> {
        error = null
        open()
        return Futures.immediateVoidFuture()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        want = playWhenReady
        tell(if (want) "p.playVideo()" else "p.pauseVideo()")
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        setAt(if (positionMs == C.TIME_UNSET) 0 else positionMs)
        if (state == Player.STATE_ENDED) state = Player.STATE_BUFFERING
        tell("p.seekTo(${atMs / 1000.0},true)")
        return Futures.immediateVoidFuture()
    }

    override fun handleSetPlaybackParameters(playbackParameters: PlaybackParameters): ListenableFuture<*> {
        // It knows only a few speeds and says itself which one it took.
        if (playbackParameters.speed in Speeds) {
            setAt(position())
            rate = playbackParameters.speed
            tell("p.setPlaybackRate($rate)")
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> {
        close()
        return Futures.immediateVoidFuture()
    }

    override fun handleRelease(): ListenableFuture<*> {
        close()
        main.removeCallbacksAndMessages(null)
        view.destroy()
        return Futures.immediateVoidFuture()
    }

    private fun open() {
        val video = item?.mediaId ?: return
        state = Player.STATE_BUFFERING
        ready = false
        moving = false
        page++
        toldAt = SystemClock.elapsedRealtime()
        // YouTube wants to know which app shows it: the address the page claims is this app's name.
        val origin = "https://${context.packageName}"
        view.loadDataWithBaseURL(origin, page(video, atMs / 1000, origin, page), "text/html", "utf-8", null)
    }

    private fun close() {
        page++
        ready = false
        moving = false
        state = Player.STATE_IDLE
        view.loadUrl("about:blank")
    }

    private fun tell(what: String) {
        toldAt = SystemClock.elapsedRealtime()
        if (ready) view.evaluateJavascript(what, null)
    }

    private fun fail(code: Int, message: String) {
        close()
        error = PlaybackException(message, null, code)
        invalidateState()
    }

    private fun said(what: String, value: String) {
        val answer = SystemClock.elapsedRealtime() - toldAt < ANSWER_MS
        when (what) {
            "ready" -> {
                ready = true
                if (rate != 1f) tell("p.setPlaybackRate($rate)")
                if (want) tell("p.playVideo()") else state = Player.STATE_READY
            }
            "state" -> {
                setAt(position())
                val now = value.toIntOrNull() ?: return
                moving = now == PLAYING
                state = when (now) {
                    ENDED -> Player.STATE_ENDED
                    BUFFERING -> Player.STATE_BUFFERING
                    UNSTARTED -> if (want) Player.STATE_BUFFERING else Player.STATE_READY
                    else -> Player.STATE_READY
                }
                if (!answer && ((now == PLAYING && !want) || (now == PAUSED && want))) {
                    want = now == PLAYING
                    onTouched(Touch.Play(want))
                }
            }
            "at" -> {
                val (at, length, loaded) = value.split(',').map { it.toDoubleOrNull() ?: 0.0 }.takeIf { it.size == 3 } ?: return
                val expected = position()
                val told = (at * 1000).toLong()
                // Until the film begins, and during what is shown before it, there is no place to speak of.
                if (length <= 0 || (told == 0L && !moving)) return
                val moved = lengthMs > 0 && !answer && abs(told - expected) > JUMP_MS
                lengthMs = (length * 1000).toLong()
                loadedMs = (loaded * length * 1000).toLong()
                setAt(told)
                if (moved) onTouched(Touch.Seek(told))
            }
            "rate" -> {
                setAt(position())
                rate = value.toFloatOrNull()?.takeIf { it > 0 } ?: rate
            }
            "error" -> return when (value.toIntOrNull()) {
                GONE -> fail(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND, "The video is gone")
                // The owner lets it play only on YouTube's own site, or not in this country.
                else -> fail(PlaybackException.ERROR_CODE_NOT_AVAILABLE_IN_REGION, "YouTube says $value")
            }
        }
        invalidateState()
    }

    /** What the page may call. */
    private inner class Phone {
        @JavascriptInterface
        fun said(from: Int, what: String, value: String) {
            main.post { if (from == page) this@YouTubePlayer.said(what, value) }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun newView(): WebView = WebView(context).apply {
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        setBackgroundColor(android.graphics.Color.BLACK)
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        addJavascriptInterface(Phone(), "Phone")
        webViewClient = object : WebViewClient() {
            // YouTube's own links leave for YouTube; the page here is never anything but the player.
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (!request.isForMainFrame) return false
                if (request.url.scheme == "https") runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, request.url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                return true
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (!ready && request.url.path.orEmpty().let { it == "/iframe_api" || it.startsWith("/embed/") }) {
                    fail(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, "YouTube can't be reached")
                }
            }

            override fun onRenderProcessGone(gone: WebView, detail: RenderProcessGoneDetail): Boolean {
                (gone.parent as? ViewGroup)?.removeView(gone)
                gone.destroy()
                this@YouTubePlayer.view = newView()
                fail(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, "The player's page was ended")
                return true
            }
        }
    }

    companion object {
        private const val UNSTARTED = -1
        private const val ENDED = 0
        private const val PLAYING = 1
        private const val PAUSED = 2
        private const val BUFFERING = 3
        private const val GONE = 100
        private const val ANSWER_MS = 1_500L
        private const val JUMP_MS = 3_000L
        private val Speeds = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
        private val Commands = Player.Commands.Builder().addAll(
            Player.COMMAND_PLAY_PAUSE, Player.COMMAND_PREPARE, Player.COMMAND_STOP, Player.COMMAND_RELEASE, Player.COMMAND_SET_MEDIA_ITEM,
            Player.COMMAND_CHANGE_MEDIA_ITEMS, Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, Player.COMMAND_SEEK_TO_DEFAULT_POSITION, Player.COMMAND_SEEK_BACK,
            Player.COMMAND_SEEK_FORWARD, Player.COMMAND_SET_SPEED_AND_PITCH, Player.COMMAND_GET_CURRENT_MEDIA_ITEM, Player.COMMAND_GET_TIMELINE, Player.COMMAND_GET_METADATA,
        ).build()

        /** The page around the player. [video] has been checked to be nothing but an id. */
        private fun page(video: String, startS: Long, origin: String, page: Int) = """
            <!DOCTYPE html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
            <meta name="referrer" content="strict-origin-when-cross-origin">
            <style>html,body,#p{margin:0;border:0;width:100%;height:100%;background:#000;overflow:hidden}</style></head>
            <body><div id="p"></div><script>
            var p;
            function say(what, value) { Phone.said($page, what, String(value)); }
            function onYouTubeIframeAPIReady() {
              p = new YT.Player('p', {
                width: '100%', height: '100%', videoId: '$video',
                playerVars: {controls: 1, playsinline: 1, fs: 0, rel: 0, start: $startS, origin: '$origin', widget_referrer: '$origin'},
                events: {
                  onReady: function () {
                    say('ready', 1);
                    setInterval(function () { say('at', p.getCurrentTime() + ',' + p.getDuration() + ',' + p.getVideoLoadedFraction()); }, 500);
                  },
                  onStateChange: function (e) { say('state', e.data); },
                  onPlaybackRateChange: function (e) { say('rate', e.data); },
                  onError: function (e) { say('error', e.data); }
                }
              });
            }
            </script><script src="https://www.youtube.com/iframe_api"></script></body></html>
        """.trimIndent()

        fun watchPage(video: String): Uri = Uri.parse("https://www.youtube.com/watch?v=$video")
    }
}
