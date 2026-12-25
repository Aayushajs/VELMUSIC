package com.sanayu.music.utils

import android.os.Build
import android.os.Trace
import androidx.annotation.ChecksSdkIntAtLeast
import java.util.concurrent.atomic.AtomicInteger

object PerfTrace {
    const val HOME_READY = "SanayuHomeReady"
    const val HOME_LOAD = "SanayuHomeLoad"
    const val SNAPSHOT_BUILD = "SanayuSnapshotBuild"
    const val FEED_BUILD = "SanayuFeedBuild"
    const val CONTROL_PAUSE = "SanayuControlPause"
    const val CONTROL_RESUME = "SanayuControlResume"
    const val CONTROL_NEXT = "SanayuControlNext"

    /** Everything here came with Android 10; before it there is nothing to write to. */
    @ChecksSdkIntAtLeast(api = Build.VERSION_CODES.Q)
    private fun isTracing(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && Trace.isEnabled()

    private fun close(name: String, cookie: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Trace.endAsyncSection(name, cookie)
    }

    private val cookies = AtomicInteger()
    private const val HOME_READY_COOKIE = -1
    private const val CONTROL_COOKIE = -2

    @Volatile private var homeReadyOpen = false
    private var openControl: String? = null

    inline fun <T> async(name: String, block: () -> T): T {
        val cookie = begin(name)
        try {
            return block()
        } finally {
            end(name, cookie)
        }
    }

    fun begin(name: String): Int {
        if (!isTracing()) return 0
        val cookie = cookies.incrementAndGet()
        Trace.beginAsyncSection(name, cookie)
        return cookie
    }

    fun end(name: String, cookie: Int) {
        if (cookie != 0) close(name, cookie)
    }

    fun homeReadyBegin() {
        if (!isTracing()) return
        homeReadyOpen = true
        Trace.beginAsyncSection(HOME_READY, HOME_READY_COOKIE)
    }

    fun homeReadyEnd() {
        if (!homeReadyOpen) return
        homeReadyOpen = false
        close(HOME_READY, HOME_READY_COOKIE)
    }

    fun controlBegin(name: String) {
        if (!isTracing()) return
        controlEnd()
        openControl = name
        Trace.beginAsyncSection(name, CONTROL_COOKIE)
    }

    fun controlEnd(name: String? = null) {
        val open = openControl ?: return
        if (name != null && name != open) return
        openControl = null
        close(open, CONTROL_COOKIE)
    }
}
