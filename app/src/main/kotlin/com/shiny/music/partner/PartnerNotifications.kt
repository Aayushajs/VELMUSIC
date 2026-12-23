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
        if (!partner.linked || !partner.alerts || together.state.value.isLive) return
        val from = data["from"]?.takeIf { it.isNotBlank() } ?: partner.name ?: return
        when (data["type"]) {
            "partner_playing" -> {
                val id = data["id"]?.takeIf(TogetherSession::isShareable) ?: return
                val title = data["title"]?.takeIf { it.isNotBlank() } ?: return
                val artist = data["artist"].orEmpty()
                show(
                    title = context.getString(R.string.partner_playing_title, from),
                    text = if (artist.isBlank()) title else "$title · $artist",
                    link = Uri.parse("https://music.youtube.com/watch?v=$id"),
                    action = context.getString(R.string.partner_play_too),
                    cover = cover(data["thumbnail"]),
                    sound = data["alert"] == "1",
                    timeoutMs = 30 * 60_000L,
                )
            }
            "partner_invite" -> {
                val code = data["code"]?.let(TogetherSession::normalizeCode) ?: return
                show(
                    title = context.getString(R.string.partner_invite_title, from),
                    text = context.getString(R.string.partner_invite_text),
                    link = Uri.parse("shinymusic://listen?code=$code"),
                    action = context.getString(R.string.partner_join),
                    cover = null,
                    sound = true,
                    timeoutMs = 10 * 60_000L,
                )
            }
        }
    }

    private fun show(title: String, text: String, link: Uri, action: String, cover: Bitmap?, sound: Boolean, timeoutMs: Long) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.partner_channel), NotificationManager.IMPORTANCE_HIGH)
        )
        val open = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            Intent(Intent.ACTION_VIEW, link, context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_nobg)
            .setLargeIcon(cover)
            .setColor(0xFFB3245F.toInt())
            .setContentTitle(title)
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_SOCIAL)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setSilent(!sound)
            .setAutoCancel(true)
            .setTimeoutAfter(timeoutMs)
            .setContentIntent(open)
            .addAction(0, action, open)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification) }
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
        const val NOTIFICATION_ID = 0x7B001
        const val MAX_COVER_BYTES = 3_000_000L
    }
}
