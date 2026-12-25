package com.sanayu.music.partner

import com.sanayu.music.models.MediaMetadata
import com.sanayu.music.together.TogetherSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The listening room each linked pair has. Neither ever types a code for it. A phone walks in only when
 * its owner asks to listen together; until then what they play is theirs alone, and playing something
 * of one's own walks out again.
 */
@Singleton
class CoupleRoom @Inject constructor(
    private val repository: PartnerRepository,
    private val together: TogetherSession,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** The pair whose room this phone is on its way into. */
    private val _entering = MutableStateFlow<String?>(null)
    val entering: StateFlow<String?> = _entering.asStateFlow()

    init {
        // Unlinking ends it on this phone.
        scope.launch {
            repository.partners.map { all -> all.filter { it.joined }.map { it.id } }.distinctUntilChanged().collect { joined ->
                val here = together.state.value.pairId
                if (here != null && here !in joined) together.leave()
            }
        }
        // Half a minute of the same song, together, is a song heard together.
        scope.launch {
            together.state.map { state ->
                val track = state.room?.playback?.takeIf { state.pair && state.listeners > 1 && it.playing }?.track
                track?.let { state.pairId to it }
            }.distinctUntilChangedBy { it?.first to it?.second?.id }.collectLatest { heard ->
                val (pair, track) = heard ?: return@collectLatest
                if (pair == null || track.local) return@collectLatest
                delay(HEARD_MS)
                repository.heard(pair, PartnerSong(track.id, track.title, track.artist, track.thumbnail.orEmpty()))
            }
        }
    }

    /** Walks into [pair]'s room, out of any other. [pick] then plays for both; without one, what the room is on does. */
    fun enter(pair: String, pick: MediaMetadata? = null, onFailed: () -> Unit = {}) {
        val now = together.state.value
        if (now.pairId == pair && now.isLive) {
            pick?.let(together::playNow)
            return
        }
        if (_entering.value == pair) return
        _entering.value = pair
        scope.launch {
            try {
                val room = repository.room(pair)
                if (room == null || _entering.value != pair) {
                    if (room == null) onFailed()
                    return@launch
                }
                together.enter(pair, room.code, room.key)
                val arrived = withTimeoutOrNull(ARRIVE_MS) { together.state.first { it.pairId != pair || it.isLive } }
                if (arrived == null || arrived.pairId != pair) return@launch onFailed()
                if (pick != null && arrived.room?.playback?.track?.id != pick.id) together.playNow(pick)
            } finally {
                if (_entering.value == pair) _entering.value = null
            }
        }
    }

    fun leave(pair: String) {
        if (_entering.value == pair) _entering.value = null
        if (together.state.value.pairId == pair) together.leave()
    }

    private companion object {
        const val HEARD_MS = 30_000L
        const val ARRIVE_MS = 12_000L
    }
}
