package com.sanayu.music.partner

import com.sanayu.music.models.MediaMetadata
import com.sanayu.music.together.TogetherSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The linked pair's one listening room. Neither ever types a code for it: a phone walks in when it
 * plays something or opens the couple's page, and from then on both hear, and control, the same song.
 */
@Singleton
class CoupleRoom @Inject constructor(
    private val repository: PartnerRepository,
    private val together: TogetherSession,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val entering = Mutex()
    private var idleJob: Job? = null
    private var pick: MediaMetadata? = null

    /** The couple's page is on screen: stay in the room even when nothing plays. */
    var pageOpen = false
        set(value) {
            field = value
            if (value) idleJob?.cancel()
        }

    init {
        // Unlinking, or choosing to listen alone, ends it on this phone.
        scope.launch {
            repository.partner.map { it.joined && it.together }.distinctUntilChanged().collect { if (!it) leave() }
        }
        // Half a minute of the same song, together, is a song heard together.
        scope.launch {
            together.state.map { state ->
                state.room?.playback?.takeIf { state.pair && state.listeners > 1 && it.playing }?.track
            }.distinctUntilChangedBy { it?.id }.collectLatest { track ->
                if (track == null || track.local) return@collectLatest
                delay(HEARD_MS)
                repository.heard(PartnerSong(track.id, track.title, track.artist, track.thumbnail.orEmpty()))
            }
        }
    }

    /** Walks in, unless already there. [playing] is this phone's own new pick, which both then hear. */
    fun enter(playing: MediaMetadata? = null) {
        idleJob?.cancel()
        // Kept even while already on the way in: the last pick is the one that counts.
        if (playing != null) pick = playing
        if (together.state.value.active) return
        scope.launch {
            entering.withLock {
                val partner = repository.partner.first()
                if (!partner.joined || !partner.together || together.state.value.active) return@launch
                val room = repository.room() ?: return@launch
                together.enter(room.code, room.key)
                val arrived = withTimeoutOrNull(10_000) { together.state.first { it.isLive || !it.active } } ?: return@launch
                // The one already inside leads, so a pick made out here has to be handed to the room.
                val mine = pick
                pick = null
                if (mine != null && arrived.isGuest && arrived.room?.playback?.track?.id != mine.id) together.playNow(mine)
            }
        }
    }

    /** Nothing plays here any more. The room is kept a while, for a pause between two songs. */
    fun paused() {
        if (pageOpen || !together.state.value.pair || idleJob?.isActive == true) return
        idleJob = scope.launch {
            delay(IDLE_MS)
            if (!pageOpen) leave()
        }
    }

    fun leave() {
        idleJob?.cancel()
        if (together.state.value.pair) together.leave()
    }

    private companion object {
        const val HEARD_MS = 30_000L
        const val IDLE_MS = 5 * 60_000L
    }
}
