package com.sanayu.music.sim

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import com.sanayu.music.MainActivity
import com.sanayu.music.R
import com.sanayu.music.call.CallPermissions
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/** How a ringing SIM call can be seen, by what its owner allows in Android's settings. */
enum class SimSight {
    /** Over the lock screen, or as a banner over other apps. */
    Full,
    /** As a notification only, also on the lock screen. */
    NotOverLock,
    /** The incoming calls' own notifications are off or silenced: no banner, and nothing when off. */
    CallsOff,
    /** Nothing, unless this app is open. Up to Android 12 only. */
    AllOff,
}

/** The SIM call on now, outside its page. Without a sound: Android rings for SIM calls itself. */
@Singleton
class SimNotifications @Inject constructor(@ApplicationContext private val context: Context) {
    private val manager = NotificationManagerCompat.from(context)
    private var shown: List<Any?>? = null

    /** The call the notification is about. */
    private var about: String? = null

    /** False at first, when a notification may be left from before the app was stopped. */
    private var begun = false

    /** [onPage] when the call's page is open, and nothing should come down over its keys. */
    fun show(calls: List<SimCall>, madeWay: String?, onPage: Boolean) {
        val live = calls.filter { it.phase != SimPhase.Ended }
        val call = live.firstOrNull { it.phase == SimPhase.Ringing } ?: live.firstOrNull { it.phase == SimPhase.Active } ?: live.firstOrNull()
        // The same again would only make it jump.
        val now = call?.let { listOf(it.id, it.phase, it.name, it.since, madeWay, onPage) }
        if (now == shown && begun) return
        begun = true
        shown = now
        // Each call has its own: Android lights up the screen for a new notification, not for one that changes.
        if (call == null || call.id != about) others(call?.id)
        about = call?.id
        if (call == null) return
        try {
            manager.notify(call.id, ID, of(call, madeWay, onPage))
        } catch (e: RuntimeException) {
            // Not allowed to notify, for one. The page is there all the same.
            Timber.tag("Sim").w(e, "couldn't notify")
        }
    }

    private fun others(than: String?) {
        about?.takeIf { it != than }?.let { manager.cancel(it, ID) }
        manager.activeNotifications.forEach { if (it.id == ID && it.tag != than) manager.cancel(it.tag, ID) }
    }

    private fun channels() = manager.createNotificationChannels(
        listOf(
            NotificationChannel(RINGING, context.getString(R.string.sim_channel_incoming), NotificationManager.IMPORTANCE_HIGH).apply { setSound(null, null); lockscreenVisibility = Notification.VISIBILITY_PUBLIC },
            NotificationChannel(ONGOING, context.getString(R.string.sim_channel_ongoing), NotificationManager.IMPORTANCE_LOW),
        )
    )

    /** What the owner lets a ringing call show. Nothing here goes round it: the settings page says what is missing. */
    fun sight(): SimSight = when {
        // From 13 on Android itself lets a call's notification through when the app's others are off.
        Build.VERSION.SDK_INT < 33 && !manager.areNotificationsEnabled() -> SimSight.AllOff
        manager.getNotificationChannel(RINGING)?.importance.let { it != null && it < NotificationManager.IMPORTANCE_HIGH } -> SimSight.CallsOff
        Build.VERSION.SDK_INT >= 34 && !context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent() -> SimSight.NotOverLock
        else -> SimSight.Full
    }

    /** Where that is changed. */
    fun settings(sight: SimSight): Intent {
        // It has to be there to be shown.
        channels()
        return when (sight) {
            SimSight.NotOverLock -> CallPermissions.fullScreenSettings(context)
            SimSight.CallsOff -> Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName).putExtra(Settings.EXTRA_CHANNEL_ID, RINGING)
            else -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }
    }

    /** This app has stopped being the Phone app while its owner was looking elsewhere, as when a pair is unlinked. */
    fun left(choose: Intent) {
        val app = context.getString(R.string.app_name)
        val text = context.getString(R.string.sim_left_message, app)
        note(
            NotificationCompat.Builder(context, NOTE)
                .setContentTitle(context.getString(R.string.sim_left_title))
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(PendingIntent.getActivity(context, 14, choose, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        )
    }

    /** Beside the Phone app nothing else would tell why the partner's call has just ended. */
    fun madeWay(name: String) {
        val text = context.getString(R.string.sim_made_way_beside, name.ifBlank { context.getString(R.string.call_partner) })
        note(
            NotificationCompat.Builder(context, NOTE)
                .setContentTitle(context.getString(R.string.sim_title))
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setSilent(true)
                .setTimeoutAfter(10 * 60_000L)
        )
    }

    /** The own Phone app is back, and the permissions that came with this one being it are gone. */
    fun finish(pair: String) {
        val text = context.getString(R.string.sim_finish_message)
        val page = Intent(Intent.ACTION_VIEW, Uri.parse("sanayu://partner").buildUpon().appendQueryParameter("id", pair).appendQueryParameter("sim", "1").build(), context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        note(
            NotificationCompat.Builder(context, NOTE)
                .setContentTitle(context.getString(R.string.sim_finish_title))
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(PendingIntent.getActivity(context, 15, page, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        )
    }

    private fun note(what: NotificationCompat.Builder) {
        manager.createNotificationChannel(NotificationChannel(NOTE, context.getString(R.string.sim_title), NotificationManager.IMPORTANCE_DEFAULT))
        try {
            manager.notify(NOTE_ID, what.setSmallIcon(R.drawable.ic_launcher_nobg).setColor(0xFFB3245F.toInt()).setAutoCancel(true).build())
        } catch (e: RuntimeException) {
            Timber.tag("Sim").w(e, "couldn't notify")
        }
    }

    private fun of(call: SimCall, madeWay: String?, onPage: Boolean): Notification {
        channels()
        val ringing = call.phase == SimPhase.Ringing
        val name = call.name ?: context.getString(R.string.sim_private_number)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val page = PendingIntent.getActivity(context, 11, SimCallActivity.show(context), flags)
        val end = PendingIntent.getBroadcast(context, 12, Intent(context, SimActionReceiver::class.java).putExtra(SimActionReceiver.CALL, call.id), flags)
        val builder = NotificationCompat.Builder(context, if (ringing && !onPage) RINGING else ONGOING)
            .setSmallIcon(R.drawable.ic_launcher_nobg)
            .setColor(0xFFB3245F.toInt())
            .setContentTitle(name)
            .setContentText(
                when {
                    ringing && madeWay != null -> context.getString(R.string.sim_made_way, madeWay)
                    ringing -> context.getString(if (call.bySim) R.string.sim_incoming else R.string.sim_incoming_other)
                    call.phase == SimPhase.Holding -> context.getString(R.string.sim_on_hold)
                    call.phase == SimPhase.Active -> context.getString(R.string.call_active)
                    else -> context.getString(R.string.call_calling)
                }
            )
            .setContentIntent(page)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
        if (ringing && !onPage) {
            val answer = PendingIntent.getActivity(context, 13, SimCallActivity.answer(context, call.id), flags)
            builder.setStyle(NotificationCompat.CallStyle.forIncomingCall(Person.Builder().setName(name).setImportant(true).build(), end, answer))
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setFullScreenIntent(page, true)
        } else {
            builder.addAction(0, context.getString(R.string.call_key_end), end).setPriority(NotificationCompat.PRIORITY_LOW).setSilent(true)
            if (call.since > 0) builder.setUsesChronometer(true).setShowWhen(true).setWhen(call.since)
        }
        return builder.build()
    }

    private companion object {
        const val ID = 0x7B020
        const val RINGING = "sim_incoming"
        const val ONGOING = "sim_ongoing"
        const val NOTE_ID = 0x7B021
        const val NOTE = "sim_note"
    }
}

/** Decline and End on the notification. */
@RequiresApi(29)
@AndroidEntryPoint
class SimActionReceiver : BroadcastReceiver() {
    @Inject lateinit var phone: SimPhone

    override fun onReceive(context: Context, intent: Intent) {
        phone.hangUp(intent.getStringExtra(CALL) ?: return)
    }

    companion object {
        const val CALL = "call"
    }
}
