package com.sanayu.music.utils

import com.sanayu.music.BuildConfig

/**
 * Switches for measuring the fast-start paths on an emulator, set from a shell and read live:
 *
 * ```
 * adb shell setprop debug.sanayu.slow VISIONOS:3000   # delay that client's first /player request (ms)
 * adb shell setprop debug.sanayu.weaknet 1            # 1: treat the connection as weak; 0: never weak
 * adb shell setprop debug.sanayu.hedge 0              # no hedged second request (the old behaviour)
 * adb shell setprop debug.sanayu.cronet 0             # streams on OkHttp even when Cronet is ready
 * ```
 *
 * Debug builds only: in release every switch reads as unset.
 */
object DebugFaults {

    private val get by lazy {
        runCatching { Class.forName("android.os.SystemProperties").getMethod("get", String::class.java) }.getOrNull()
    }

    private fun prop(name: String): String? {
        if (!BuildConfig.DEBUG) return null
        return runCatching { get?.invoke(null, name) as? String }.getOrNull()?.takeIf { it.isNotEmpty() }
    }

    /** Extra delay before [clientName]'s first stream request, from `debug.sanayu.slow=CLIENT:ms`. */
    fun slowClientDelayMs(clientName: String): Long {
        val (client, ms) = prop("debug.sanayu.slow")?.split(':')?.takeIf { it.size == 2 } ?: return 0
        return if (client == clientName) ms.toLongOrNull() ?: 0 else 0
    }

    /** true/false forces the weak-network decision; null leaves it to the measurement. */
    val weakNetworkOverride: Boolean? get() = when (prop("debug.sanayu.weaknet")) { "1" -> true; "0" -> false; else -> null }
    val hedgeDisabled: Boolean get() = prop("debug.sanayu.hedge") == "0"
    val cronetDisabled: Boolean get() = prop("debug.sanayu.cronet") == "0"
}
