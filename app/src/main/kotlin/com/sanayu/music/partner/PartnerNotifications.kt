package com.sanayu.music.partner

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
import com.sanayu.music.MainActivity
import com.sanayu.music.R
import com.sanayu.music.call.CallManager
import com.sanayu.music.call.WireCall
import com.sanayu.music.together.ChatNotifications
import com.sanayu.music.together.TogetherRooms
import com.sanayu.music.together.TogetherSession
import com.sanayu.music.together.title
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    private val rooms: TogetherRooms,
    private val chats: ChatNotifications,
    private val calls: dagger.Lazy<CallManager>,
    private val chat: dagger.Lazy<PartnerChat>,
) {
    /** Runs off the main thread: it may fetch the cover. */
    suspend fun onPush(data: Map<String, String>) {
        val type = data["type"]
        if (type == "room_message" || type == "room_request") return onRoomPush(type, data)
        if (type == "call_invite" || type == "call_over") return onCallPush(type, data)
        val all = repository.partners.first()
        // Older servers don't say whose push it is; with one partner there is nothing to say.
        val partner = data["pair"]?.let { id -> all.firstOrNull { it.id == id } } ?: all.singleOrNull() ?: all.firstOrNull { it.name == data["name"] } ?: return
        val from = data["name"]?.takeIf { it.isNotBlank() } ?: partner.name ?: return
        // A song is no news to someone already hearing it, or who turned these off; a message is.
        if (type != "partner_message" && (!partner.alerts || together.state.value.let { it.isLive && it.pairId == partner.id })) return
        when (type) {
            "partner_message" -> {
                val text = summaryOf(context, data["kind"], data["text"].orEmpty())
                val at = data["at"]?.toLongOrNull() ?: System.currentTimeMillis()
                val id = data["id"]?.toLongOrNull()
                coroutineScope {
                    // First of all: the other phone is waiting for its second tick.
                    if (id != null) launch { repository.got(partner.id, id) }
                    if (id != null && chat.get().pushed(partner.id, id)) return@coroutineScope
                    repository.keepLast(partner.id, text, mine = false, at = at, unread = true)
                    chats.showPair(partner.id, from, text, at, quiet = data["quiet"] == "1", heartbeat = data["kind"] == Gesture.Miss.kind)
                }
            }
            "partner_playing" -> {
                val title = data["title"]?.takeIf { it.isNotBlank() } ?: return
                val artist = data["artist"].orEmpty()
                show(
                    title = context.getString(R.string.partner_playing_title, from),
                    text = if (artist.isBlank()) title else "$title · $artist",
                    // The page then walks into the room, where this song is already playing.
                    link = Uri.parse("sanayu://partner").buildUpon().appendQueryParameter("id", partner.id).appendQueryParameter("listen", "1").build(),
                    action = context.getString(R.string.partner_join),
                    cover = cover(data["thumbnail"]),
                    sound = data["alert"] == "1",
                    timeoutMs = 30 * 60_000L,
                    tag = partner.id,
                )
            }
        }
    }

    private suspend fun onRoomPush(type: String, data: Map<String, String>) {
        val code = data["code"] ?: return
        val from = data["name"]?.takeIf { it.isNotBlank() } ?: return
        val room = rooms.find(code) ?: return
        val at = data["at"]?.toLongOrNull() ?: System.currentTimeMillis()
        val text = if (type == "room_request") context.getString(R.string.together_request_text) else data["text"].orEmpty()
        coroutineScope {
            if (type == "room_message") launch { rooms.gotByPush(room, at) }
            if (type == "room_message") rooms.heardOf(code, from, text, at)
            chats.showRoom(code, room.title(context), from, text, at)
        }
    }

    /** Only says that there is a call; what is needed to take it is asked of the server, as this pair. */
    private suspend fun onCallPush(type: String, data: Map<String, String>) = withContext(Dispatchers.Main) {
        val id = data["call"] ?: return@withContext
        if (type == "call_over") return@withContext calls.get().gone(id)
        calls.get().incoming(
            pair = data["pair"] ?: return@withContext,
            call = WireCall(id, video = data["video"] == "1", state = "inviting", at = data["at"]?.toLongOrNull() ?: 0, expires = data["expires"]?.toLongOrNull() ?: 0),
        )
    }

    fun showDailyNote(title: String, text: String) = show(
        title = title,
        text = text,
        link = Uri.parse("sanayu://partner"),
        action = context.getString(R.string.home_our_room),
        cover = null,
        sound = true,
        timeoutMs = 4 * 60 * 60_000L,
        id = DAILY_ID,
        daily = true,
    )

    /** Reading the chat answers its notifications. */
    fun clear(pair: String) {
        chats.clear(pair)
        NotificationManagerCompat.from(context).cancel(pair, NOTIFICATION_ID)
    }

    private fun show(title: String, text: String, link: Uri, action: String, cover: Bitmap?, sound: Boolean, timeoutMs: Long, id: Int = NOTIFICATION_ID, daily: Boolean = false, tag: String? = null) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val channel = if (daily) DAILY_CHANNEL else CHANNEL
        val channelName = if (daily) R.string.daily_channel else R.string.partner_channel
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(channel, context.getString(channelName), if (daily) NotificationManager.IMPORTANCE_DEFAULT else NotificationManager.IMPORTANCE_HIGH)
        )
        val open = PendingIntent.getActivity(
            context,
            id + (tag?.hashCode() ?: 0),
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
        runCatching { NotificationManagerCompat.from(context).notify(tag, id, notification) }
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
        const val DAILY_ID = 0x7B003
        const val DAILY_CHANNEL = "partner_daily"
        const val MAX_COVER_BYTES = 3_000_000L
    }
}
