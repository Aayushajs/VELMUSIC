package com.shiny.music.partner

import com.shiny.music.social.PlaybackSnapshot
import com.shiny.music.together.TogetherSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Tells the partner's phone what plays here, once a song has really been listened to for a moment.
 * The server decides whether that makes a sound there. Nothing is sent from a private session, or
 * while a room is live: then the partner is already listening along.
 */
@Singleton
class PartnerPresence @Inject constructor(private val repository: PartnerRepository) {
    private var scope: CoroutineScope? = null
    private var sample: (() -> PlaybackSnapshot?)? = null
    private var pending: Job? = null
    private var pendingId: String? = null
    private var announcedId: String? = null

    /** [sample] runs on the main thread. */
    fun attach(sample: () -> PlaybackSnapshot?) {
        detach()
        this.sample = sample
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    }

    fun detach() {
        scope?.cancel()
        scope = null
        sample = null
        pending = null
        pendingId = null
        announcedId = null
    }

    fun notifyChanged(private: Boolean) {
        val now = sample?.invoke()
        val id = now?.takeIf { !private && it.isPlaying && it.roomCode == null && TogetherSession.isShareable(it.trackId) }?.trackId
        // Seeking or a metadata update in the same song must not start the wait over.
        if (id != null && id == pendingId && pending?.isActive == true) return
        pending?.cancel()
        pendingId = id
        if (id == null || id == announcedId) return
        pending = scope?.launch {
            delay(SETTLE_MS)
            val still = sample?.invoke()?.takeIf { it.isPlaying && it.trackId == id } ?: return@launch
            announcedId = id
            repository.announce(
                PartnerSong(id, still.title.orEmpty(), still.artist.orEmpty(), still.thumbnail?.takeIf { it.startsWith("https://") }.orEmpty())
            )
        }
    }

    private companion object {
        const val SETTLE_MS = 8_000L
    }
}
