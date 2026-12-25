package com.sanayu.music.partner

import com.sanayu.music.social.PlaybackSnapshot
import com.sanayu.music.together.TogetherSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Tells the partner's phone what plays here, once a song has really been listened to for a moment.
 * The server decides whether that makes a sound there. Playing something is never a reason to walk into a
 * room: what someone plays outside one is theirs. Nothing is sent from a private session, or while the
 * partner is in the room and hears it anyway.
 */
@Singleton
class PartnerPresence @Inject constructor(
    private val repository: PartnerRepository,
    private val together: TogetherSession,
) {
    private var scope: CoroutineScope? = null
    private var sample: (() -> PlaybackSnapshot?)? = null
    private var pending: Job? = null
    private var pendingId: String? = null
    private var announcedId: String? = null
    private var privateSession = false

    /** [sample] runs on the main thread. */
    fun attach(sample: () -> PlaybackSnapshot?) {
        detach()
        this.sample = sample
        val newScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = newScope
        // Linking, or turning sharing back on, in the middle of a song tells the partner about that song.
        newScope.launch {
            repository.partners.map { all -> all.filter { it.joined && it.shareListening }.map { it.id } }.distinctUntilChanged().collect {
                announcedId = null
                notifyChanged(privateSession)
            }
        }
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
        // Going private in the middle of it is a wish to be alone.
        if (private && !privateSession && together.state.value.pair) together.leave()
        privateSession = private
        val now = sample?.invoke()
        val alone = together.state.value.listeners < 2
        val id = now?.takeIf { !private && it.isPlaying && alone && TogetherSession.isShareable(it.trackId) }?.trackId
        // Seeking or a metadata update in the same song must not start the wait over.
        if (id != null && id == pendingId && pending?.isActive == true) return
        pending?.cancel()
        pendingId = id
        if (id == null || id == announcedId) return
        pending = scope?.launch {
            delay(SETTLE_MS)
            val still = sample?.invoke()?.takeIf { it.isPlaying && it.trackId == id } ?: return@launch
            if (together.state.value.listeners >= 2) return@launch
            val told = repository.announce(
                PartnerSong(id, still.title.orEmpty(), still.artist.orEmpty(), still.thumbnail?.takeIf { it.startsWith("https://") }.orEmpty())
            )
            if (told) announcedId = id
        }
    }

    private companion object {
        const val SETTLE_MS = 8_000L
    }
}
