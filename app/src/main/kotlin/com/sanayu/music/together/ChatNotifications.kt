package com.sanayu.music.together

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.content.ContextCompat
import com.sanayu.music.MainActivity
import com.sanayu.music.R
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * New messages, one notification a conversation: the unread ones build up in it as they come, and a tap
 * opens that conversation and no other. [conversation] is a pair id or a room code.
 */
@Singleton
class ChatNotifications @Inject constructor(@ApplicationContext private val context: Context) {
    fun showPair(pair: String, from: String, text: String, at: Long, quiet: Boolean = false, heartbeat: Boolean = false) =
        show(pair, title = null, from, text, at, Uri.parse("sanayu://partner").buildUpon().appendQueryParameter("id", pair).build(), quiet, heartbeat)

    fun showRoom(code: String, room: String, from: String, text: String, at: Long) =
        show(code, room, from, text, at, roomLink(code), quiet = false, heartbeat = false)

    /** Reading a conversation answers its notification. */
    fun clear(conversation: String) = NotificationManagerCompat.from(context).cancel(conversation, ID)

    private fun show(conversation: String, title: String?, from: String, text: String, at: Long, link: Uri, quiet: Boolean, heartbeat: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = if (heartbeat) HEARTBEAT else CHANNEL
        manager.createNotificationChannel(
            NotificationChannel(channel, context.getString(if (heartbeat) R.string.partner_channel_miss else R.string.chat_channel), NotificationManager.IMPORTANCE_HIGH).apply {
                // Two short beats and a rest, three times over: a heart in the hand.
                if (heartbeat) vibrationPattern = longArrayOf(0, 70, 130, 110, 620, 70, 130, 110, 620, 70, 130, 110)
            }
        )
        val shown = runCatching { manager.activeNotifications.firstOrNull { it.id == ID && it.tag == conversation }?.notification }.getOrNull()
        val style = shown?.let { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(it) }
            ?: NotificationCompat.MessagingStyle(Person.Builder().setName(context.getString(R.string.partner_you)).build())
        style.setConversationTitle(title).setGroupConversation(title != null)
        style.addMessage(text, at, Person.Builder().setName(from).setKey(from).build())
        val open = PendingIntent.getActivity(
            context,
            conversation.hashCode(),
            Intent(Intent.ACTION_VIEW, link, context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_launcher_nobg)
            .setColor(0xFFB3245F.toInt())
            .setStyle(style)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setWhen(at)
            .setSilent(quiet)
            .setAutoCancel(true)
            .setContentIntent(open)
            .addAction(0, context.getString(R.string.partner_reply), open)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(conversation, ID, notification) }
    }

    companion object {
        private const val ID = 0x7B002
        private const val CHANNEL = "chats"
        private const val HEARTBEAT = "partner_miss"

        fun roomLink(code: String): Uri = Uri.parse("sanayu://together").buildUpon().appendQueryParameter("room", code).build()
    }
}
