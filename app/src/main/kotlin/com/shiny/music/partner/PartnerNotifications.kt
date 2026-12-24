package com.shiny.music.partner

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.shiny.music.MainActivity
import com.shiny.music.R
import com.shiny.music.together.TogetherSession
import kotlinx.coroutines.flow.first
import okhttp3.Request
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** Turns a push from the partner's phone into a notification. */
@Singleton
class PartnerNotifications @Inject constructor(
    private val context: android.app.Application,
    private val repository: PartnerRepository,
    private val together: TogetherSession,
) {
    /** Runs off the main thread: it may fetch the cover. */
    suspend fun onPush(data: Map<String, String>) {
        val partner = repository.partner.first()
        if (!partner.linked) return
        val from = data["name"]?.takeIf { it.isNotBlank() } ?: partner.name ?: return
        val type = data["type"]
        // A song is no news to someone already hearing it, or who turned these off; a message is.
        if (type != "partner_message" && (!partner.alerts || together.state.value.isLive)) return
        when (type) {
            "partner_message" -> show(
                title = from,
                text = when (data["kind"]) {
                    ChatMessage.KIND_HEART -> context.getString(R.string.partner_push_heart)
                    ChatMessage.KIND_VOICE -> context.getString(R.string.partner_push_voice)
                    ChatMessage.KIND_PHOTO -> context.getString(R.string.partner_push_photo)
                    ChatMessage.KIND_SONG -> context.getString(R.string.partner_push_song, data["text"].orEmpty())
                    else -> Gesture.of(data["kind"])?.let { context.getString(it.label) + " " + it.emoji } ?: data["text"].orEmpty()
                },
                link = Uri.parse("shinymusic://partner"),
                action = context.getString(R.string.partner_reply),
                cover = null,
                sound = data["quiet"] != "1",
                timeoutMs = 0,
                id = MESSAGE_ID,
                heartbeat = data["kind"] == Gesture.Miss.kind,
            )
            "partner_playing" -> {
                val title = data["title"]?.takeIf { it.isNotBlank() } ?: return
                val artist = data["artist"].orEmpty()
                show(
                    title = context.getString(R.string.partner_playing_title, from),
                    text = if (artist.isBlank()) title else "$title · $artist",
                    // The page walks into the room, where this song is already playing.
                    link = Uri.parse("shinymusic://partner"),
                    action = context.getString(R.string.partner_join),
                    cover = cover(data["thumbnail"]),
                    sound = data["alert"] == "1",
                    timeoutMs = 30 * 60_000L,
                )
            }
        }
    }

    fun showDailyNote(title: String, text: String) = show(
        title = title,
        text = text,
        link = Uri.parse("shinymusic://partner"),
        action = context.getString(R.string.home_our_room),
        cover = null,
        sound = true,
        timeoutMs = 4 * 60 * 60_000L,
        id = DAILY_ID,
        daily = true,
    )

    /** Reading the chat answers its notification. */
    fun clearMessages() = NotificationManagerCompat.from(context).cancel(MESSAGE_ID)

    private fun show(title: String, text: String, link: Uri, action: String, cover: Bitmap?, sound: Boolean, timeoutMs: Long, id: Int = NOTIFICATION_ID, heartbeat: Boolean = false, daily: Boolean = false) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val channel = if (heartbeat) HEARTBEAT_CHANNEL else if (daily) DAILY_CHANNEL else CHANNEL
        val channelName = if (heartbeat) R.string.partner_channel_miss else if (daily) R.string.daily_channel else R.string.partner_channel
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(channel, context.getString(channelName), if (daily) NotificationManager.IMPORTANCE_DEFAULT else NotificationManager.IMPORTANCE_HIGH).apply {
                // Two short beats and a rest, three times over: a heart in the hand.
                if (heartbeat) vibrationPattern = longArrayOf(0, 70, 130, 110, 620, 70, 130, 110, 620, 70, 130, 110)
            }
        )
        val open = PendingIntent.getActivity(
            context,
            id,
            Intent(Intent.ACTION_VIEW, link, context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_launcher_nobg)
            .setLargeIcon(cover)
            .setColor(0xFFB3245F.toInt())
            .setContentTitle(title)
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_SOCIAL)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setSilent(!sound)
            .setAutoCancel(true)
            .apply { if (timeoutMs > 0) setTimeoutAfter(timeoutMs) }
            .setContentIntent(open)
            .addAction(0, action, open)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(id, notification) }
    }

    private fun cover(url: String?): Bitmap? {
        if (url.isNullOrBlank() || !url.startsWith("https://")) return null
        return runCatching {
            com.music.innertube.SharedHttp.client.newBuilder().callTimeout(5, TimeUnit.SECONDS).build()
                .newCall(Request.Builder().url(url).build()).execute().use { response ->
                    val body = response.body ?: return@use null
                    if (!response.isSuccessful || body.contentLength() > MAX_COVER_BYTES) return@use null
                    val bytes = body.bytes()
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    var sample = 1
                    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 512) sample *= 2
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
                }
        }.getOrNull()
    }

    private companion object {
        const val CHANNEL = "partner"
        const val HEARTBEAT_CHANNEL = "partner_miss"
        const val NOTIFICATION_ID = 0x7B001
        const val MESSAGE_ID = 0x7B002
        const val DAILY_ID = 0x7B003
        const val DAILY_CHANNEL = "partner_daily"
        const val MAX_COVER_BYTES = 3_000_000L
    }
}
