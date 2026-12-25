package com.sanayu.music.playback

import androidx.media3.common.Player
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.transformLatest

/** Why a song that was asked for isn't sounding yet. */
enum class Waiting { No, Loading, Slow, Offline }

/** What is wrong right now, before any patience: [Waiting.Loading] turns [Waiting.Slow] only with time. */
internal fun waitingFor(playbackState: Int, playWhenReady: Boolean, retrying: Boolean, connected: Boolean): Waiting = when {
    !playWhenReady -> Waiting.No
    // The player gave up and the service tries again by itself, when there is a network if not before.
    retrying -> if (connected) Waiting.Slow else Waiting.Offline
    playbackState != Player.STATE_BUFFERING -> Waiting.No
    else -> if (connected) Waiting.Loading else Waiting.Offline
}

/** Most songs start in a moment: a ring that only flashes would make them feel slower. */
private const val SHOW_AFTER_MS = 350L
private const val SLOW_AFTER_MS = 4_000L

@OptIn(ExperimentalCoroutinesApi::class)
internal fun Flow<Waiting>.withPatience(showAfterMs: Long = SHOW_AFTER_MS, slowAfterMs: Long = SLOW_AFTER_MS): Flow<Waiting> = distinctUntilChanged().transformLatest { now ->
    if (now == Waiting.No) return@transformLatest emit(now)
    delay(showAfterMs)
    emit(now)
    if (now == Waiting.Loading) {
        delay(slowAfterMs - showAfterMs)
        emit(Waiting.Slow)
    }
}.distinctUntilChanged()
