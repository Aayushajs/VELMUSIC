package com.sanayu.music.watch

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async

/**
 * Asks for the same thing once however many want it at the same time. The work belongs to [scope], not to whoever
 * came first: one that is cancelled leaves the others waiting for their answer, and only when nobody waits any
 * longer does the work stop. [scope] needs a supervisor, so that one failure doesn't end it.
 */
internal class SharedRequests<T>(private val scope: CoroutineScope) {
    private class Running<T>(val work: Deferred<T>) {
        var waiting = 0
    }

    private val running = HashMap<String, Running<T>>()

    suspend fun get(key: String, ask: suspend () -> T): T {
        val one = synchronized(running) {
            val now = running[key]?.takeUnless { it.work.isCompleted } ?: Running(scope.async(start = CoroutineStart.LAZY) { ask() }).also { running[key] = it }
            now.waiting++
            now
        }
        try {
            return one.work.await()
        } finally {
            synchronized(running) {
                if (--one.waiting == 0) {
                    if (running[key] === one) running.remove(key)
                    one.work.cancel()
                }
            }
        }
    }
}
