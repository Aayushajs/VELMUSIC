package com.sanayu.music.call

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.content.ContextCompat
import com.sanayu.music.MainActivity
import com.sanayu.music.R
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CallNotifications @Inject constructor(@ApplicationContext private val context: Context) {
    private val manager = NotificationManagerCompat.from(context)

    private fun channels() {
        val ringing = NotificationChannel(RINGING, context.getString(R.string.call_channel_incoming), NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE) ?: Settings.System.DEFAULT_RINGTONE_URI,
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
            )
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 900, 900)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        manager.createNotificationChannels(
            listOf(
                ringing,
                NotificationChannel(ONGOING, context.getString(R.string.call_channel_ongoing), NotificationManager.IMPORTANCE_LOW),
                NotificationChannel(MISSED, context.getString(R.string.call_channel_missed), NotificationManager.IMPORTANCE_DEFAULT),
            )
        )
    }

    /** What the service shows for as long as there is a call. */
    fun of(call: CallState): Notification {
        channels()
        val ringing = call.phase == CallPhase.Incoming
        val who = Person.Builder().setName(call.name.ifBlank { context.getString(R.string.call_partner) }).setImportant(true).build()
        val page = PendingIntent.getActivity(context, 1, CallActivity.show(context), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val end = PendingIntent.getBroadcast(
            context, 2, Intent(context, CallActionReceiver::class.java).putExtra(CallActionReceiver.CALL, call.id), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val style = if (ringing) {
            // Through the page: it asks for the microphone if need be, and being on screen is what lets a newer Android give it.
            val answer = PendingIntent.getActivity(context, 3, CallActivity.answer(context, call.id), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            NotificationCompat.CallStyle.forIncomingCall(who, end, answer)
        } else NotificationCompat.CallStyle.forOngoingCall(who, end)
        return NotificationCompat.Builder(context, if (ringing) RINGING else ONGOING)
            .setSmallIcon(R.drawable.ic_launcher_nobg)
            .setColor(0xFFB3245F.toInt())
            .setStyle(style.setIsVideo(call.video))
            .setContentTitle(call.name)
            .setContentText(context.getString(call.statusText()))
            .setContentIntent(page)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(if (ringing) NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .apply {
                // Over the lock screen where Android allows it; at the top of the screen where it doesn't.
                if (ringing) setFullScreenIntent(page, true) else setOnlyAlertOnce(true)
                if (call.id == hushed) setSilent(true)
                call.connectedAt?.let {
                    setUsesChronometer(true)
                    setShowWhen(true)
                    setWhen(System.currentTimeMillis() - (SystemClock.elapsedRealtime() - it))
                }
            }
            .build()
            // Rings on, instead of once.
            .apply { if (ringing && call.id != hushed) flags = flags or Notification.FLAG_INSISTENT }
    }

    /** Something to stand on for the moment it takes a service to find out that its call is over. */
    fun placeholder(): Notification {
        channels()
        return NotificationCompat.Builder(context, ONGOING).setSmallIcon(R.drawable.ic_launcher_nobg).setContentTitle(context.getString(R.string.call_ended)).setSilent(true).build()
    }

    fun ring(call: CallState) = post(null, ID, of(call))

    private var hushed: String? = null

    fun hush(call: CallState) {
        hushed = call.id
        post(null, ID, of(call))
    }

    fun quiet() = manager.cancel(ID)

    fun missed(pair: String, name: String, video: Boolean, at: Long) {
        channels()
        val open = PendingIntent.getActivity(
            context,
            pair.hashCode(),
            Intent(Intent.ACTION_VIEW, Uri.parse("sanayu://partner").buildUpon().appendQueryParameter("id", pair).build(), context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val back = PendingIntent.getActivity(
            context, pair.hashCode(), CallActivity.place(context, pair, video).setAction("back:$pair"), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        post(
            pair, MISSED_ID,
            NotificationCompat.Builder(context, MISSED)
                .setSmallIcon(R.drawable.ic_launcher_nobg)
                .setColor(0xFFB3245F.toInt())
                .setContentTitle(name)
                .setContentText(context.getString(if (video) R.string.call_missed_video else R.string.call_missed_voice))
                .setCategory(NotificationCompat.CATEGORY_MISSED_CALL)
                .setWhen(at.takeIf { it > 0 } ?: System.currentTimeMillis())
                .setShowWhen(true)
                .setAutoCancel(true)
                .setContentIntent(open)
                .addAction(0, context.getString(R.string.call_back), back)
                .build(),
        )
    }

    fun clearMissed(pair: String) = manager.cancel(pair, MISSED_ID)

    private fun post(tag: String?, id: Int, notification: Notification) {
        // Android shows a call even where the app's notifications are off, so only the others stop here.
        if (tag != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        try {
            manager.notify(tag, id, notification)
        } catch (e: RuntimeException) {
            Timber.tag("Call").w(e, "couldn't notify")
        }
    }

    companion object {
        const val ID = 0x7B010
        private const val MISSED_ID = 0x7B011
        private const val RINGING = "call_incoming"
        private const val ONGOING = "call_ongoing"
        private const val MISSED = "call_missed"
    }
}

/** Decline and Hang up on the notification. */
@AndroidEntryPoint
class CallActionReceiver : BroadcastReceiver() {
    @Inject lateinit var calls: CallManager

    override fun onReceive(context: Context, intent: Intent) {
        // Of that call: a button pressed late must not end the next one.
        if (calls.state.value?.id == intent.getStringExtra(CALL)) calls.hangUp()
    }

    companion object {
        const val CALL = "call"
    }
}
