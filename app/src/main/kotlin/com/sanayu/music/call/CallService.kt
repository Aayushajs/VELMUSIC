package com.sanayu.music.call

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

/** Keeps the app running, and allowed to use the microphone and camera, for as long as there is a call. */
@AndroidEntryPoint
class CallService : Service() {
    @Inject lateinit var calls: CallManager
    @Inject lateinit var notifications: CallNotifications

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watching = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val call = calls.state.value?.takeIf { it.live }
        // Android insists on this even when the call is over before the service is up.
        show(call)
        if (call == null) {
            leave()
        } else if (!watching) {
            watching = true
            scope.launch {
                calls.state.distinctUntilChangedBy { it?.let { now -> listOf(now.id, now.name, now.phase, now.camera, now.held) } }.collect { now ->
                    if (now?.live == true) show(now) else leave()
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun leave() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun show(call: CallState?) {
        val notification = call?.let(notifications::of) ?: notifications.placeholder()
        if (Build.VERSION.SDK_INT < 29) return startForeground(CallNotifications.ID, notification)
        val base = ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
        val full = if (Build.VERSION.SDK_INT >= 30 && call != null && call.phase != CallPhase.Incoming) {
            base or
                (if (CallPermissions.microphone(this)) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0) or
                (if (call.camera && CallPermissions.camera(this)) ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA else 0)
        } else base
        // The microphone is refused to an app that isn't on screen; the call itself still goes on.
        if (!attempt { startForeground(CallNotifications.ID, notification, full) } && full != base) {
            attempt { startForeground(CallNotifications.ID, notification, base) }
        }
    }

    private inline fun attempt(block: () -> Unit): Boolean = try {
        block()
        true
    } catch (e: RuntimeException) {
        // SecurityException, or ForegroundServiceStartNotAllowedException.
        Timber.tag("Call").w(e, "foreground")
        false
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        /** Without the service a call still rings, by its notification alone. */
        fun start(context: Context) {
            try {
                context.startForegroundService(Intent(context, CallService::class.java))
            } catch (e: RuntimeException) {
                Timber.tag("Call").w(e, "service not started")
            }
        }
    }
}
