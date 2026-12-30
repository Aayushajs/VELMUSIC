package com.sanayu.music.ui.liquid.together

import android.content.Context
import android.net.ConnectivityManager
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.sanayu.music.constants.AudioQuality
import com.sanayu.music.playback.PlayerConnection
import com.sanayu.music.utils.StreamTransport
import com.sanayu.music.utils.YTPlayerUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Half a minute of a song before it is picked, in a player of its own: the queue, and a room that listens
 * along, never notice. Whatever is playing goes quiet meanwhile. Main thread only.
 */
@OptIn(UnstableApi::class)
internal class SongPreview(private val context: Context, private val scope: CoroutineScope, private val connection: () -> PlayerConnection?) {
    private var player: ExoPlayer? = null
    private var job: Job? = null
    private var volume: Float? = null

    var song by mutableStateOf<String?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    /** The last song that couldn't be played. */
    var failed by mutableStateOf<String?>(null)
        private set

    fun toggle(id: String) {
        val stopping = song == id
        stop()
        if (stopping) return
        failed = null
        song = id
        loading = true
        job = scope.launch {
            val stream = withContext(Dispatchers.IO) {
                YTPlayerUtils.playerResponseForPlayback(
                    videoId = id,
                    audioQuality = AudioQuality.OPUS,
                    connectivityManager = context.getSystemService(ConnectivityManager::class.java),
                    preferSmallStream = true,
                )
            }.getOrNull() ?: return@launch fail(id)
            val fresh = ExoPlayer.Builder(context).build()
            player = fresh
            fresh.addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) = fail(id)

                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_ENDED) stop()
                    if (state == Player.STATE_READY && loading) begin()
                }
            })
            fresh.setMediaSource(ProgressiveMediaSource.Factory(StreamTransport.dataSourceFactory).createMediaSource(MediaItem.fromUri(stream.streamUrl)))
            // Past the opening, where a song sounds like itself.
            if ((stream.videoDetails?.lengthSeconds?.toLongOrNull() ?: 0) > 90) fresh.seekTo(StartMs)
            fresh.playWhenReady = true
            fresh.prepare()
        }
    }

    private fun begin() {
        loading = false
        connection()?.player?.let { volume = it.volume; it.volume *= 0.1f }
        job = scope.launch {
            delay(LengthMs)
            stop()
        }
    }

    private fun fail(id: String) {
        stop()
        failed = id
    }

    fun stop() {
        job?.cancel()
        job = null
        player?.release()
        player = null
        volume?.let { connection()?.player?.volume = it }
        volume = null
        song = null
        loading = false
    }

    companion object {
        private const val StartMs = 40_000L
        const val LengthMs = 30_000L
    }
}
