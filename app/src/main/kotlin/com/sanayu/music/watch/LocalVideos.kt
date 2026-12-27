package com.sanayu.music.watch

import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.net.toFile
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.sanayu.music.cinema.Episode
import com.sanayu.music.cinema.Source
import com.sanayu.music.cinema.Title
import com.sanayu.music.cinema.TitleDetails
import com.sanayu.music.cinema.VideoFile
import com.sanayu.music.together.TogetherJson
import com.sanayu.music.together.WatchMedia
import com.sanayu.music.utils.dataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import timber.log.Timber
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/** Before the fingerprint of a film of one's own, where the player names titles. The Archive's names have no colon. */
internal const val OWN = "own:"

/** What the player, and the page that opens it, call this. */
val WatchMedia.titleId: String
    get() = when (kind) {
        WatchMedia.FILE -> OWN + id
        // A film is its only episode; a series has its playlist's name.
        WatchMedia.YOUTUBE -> (if (id == episode) "yt:" else "yts:") + id
        WatchMedia.WIKIMEDIA -> "wm:$id"
        WatchMedia.BLENDER -> "bl:$id"
        "moviebox" -> "mb:$id"
        else -> id
    }

/** [episode] of this as a room knows it. */
fun TitleDetails.media(episode: Episode): WatchMedia {
    val own = title.id.startsWith(OWN)
    return WatchMedia(
        kind = when (title.source) {
            null -> WatchMedia.FILE
            Source.Archive -> WatchMedia.ARCHIVE
            Source.YouTube, Source.YouTubeSeries -> WatchMedia.YOUTUBE
            Source.Wikimedia -> WatchMedia.WIKIMEDIA
            Source.Blender -> WatchMedia.BLENDER
            Source.MovieBox -> "moviebox"
        },
        id = title.id.substringAfter(':'), title = title.name, episode = episode.key,
        name = episode.name.takeIf { it != title.name }, poster = title.poster.takeUnless { own }, durationMs = episode.durationMs,
    )
}

/** A film of one's own on this phone. [print] tells it from every other, and is the same for a copy of it elsewhere. */
@Serializable
data class LocalVideo(val print: String, val name: String, val uri: String, val bytes: Long, val durationMs: Long = 0) {
    /** Copied from someone else's phone into this app's own folder. */
    val given: Boolean get() = uri.startsWith("file:")

    /** As the player knows titles. */
    fun details() = TitleDetails(Title(OWN + print, name), episodes = listOf(Episode("", name, durationMs = durationMs, files = listOf(VideoFile(name, uri, bytes)))))
}

/**
 * Tells a film by its length and what is at its beginning, its middle and its end. Reading all of it would
 * take a phone minutes, and what is sent is checked block by block anyway ([DirectWire]).
 */
internal fun fingerprint(file: FileChannel): String {
    val size = file.size()
    val digest = MessageDigest.getInstance("SHA-256")
    digest.update(ByteBuffer.allocate(8).putLong(size).array())
    val buffer = ByteBuffer.allocate(256 * 1024)
    for (from in listOf(0L, (size / 2 - SAMPLE / 2).coerceAtLeast(0), (size - SAMPLE).coerceAtLeast(0))) {
        var at = from
        val end = minOf(size, from + SAMPLE)
        while (at < end) {
            buffer.clear()
            buffer.limit(minOf(buffer.capacity().toLong(), end - at).toInt())
            val count = file.read(buffer, at)
            if (count <= 0) break
            digest.update(buffer.array(), 0, count)
            at += count
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

private const val SAMPLE = 2L * 1024 * 1024

/** The films this person opened from their phone, or was given by someone. They stay where they are; only what they are called is kept. */
@Singleton
class LocalVideos @Inject constructor(@ApplicationContext private val context: Context) {
    private val key = stringPreferencesKey("localVideos")
    private val serializer = ListSerializer(LocalVideo.serializer())

    val all: Flow<List<LocalVideo>> = context.dataStore.data.map { read(it[key]) }.distinctUntilChanged()

    private fun read(json: String?) = json?.let { runCatching { TogetherJson.decodeFromString(serializer, it) }.getOrNull() }.orEmpty()

    /** Null for one this phone never had, or no longer has. */
    suspend fun find(print: String): LocalVideo? = all.first().firstOrNull { it.print == print }?.takeIf { withContext(Dispatchers.IO) { opens(Uri.parse(it.uri)) } }

    private fun opens(uri: Uri) = try {
        context.contentResolver.openFileDescriptor(uri, "r")?.use { true } ?: false
    } catch (e: IOException) {
        false
    } catch (e: SecurityException) {
        false
    }

    /** Takes in a film the person picked, called [name] or as its file is. Null when it can't be read. */
    suspend fun add(uri: Uri, name: String? = null): LocalVideo? = withContext(Dispatchers.IO) {
        try {
            if (uri.scheme == "content") try {
                // So that it still opens next week.
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (e: SecurityException) {
                Timber.tag("Cinema").d(e, "only for now")
            }
            var size = 0L
            val print = context.contentResolver.openFileDescriptor(uri, "r")?.use { FileInputStream(it.fileDescriptor).channel.let { channel -> size = channel.size(); fingerprint(channel) } } ?: return@withContext null
            val video = LocalVideo(print, name?.trim()?.take(120)?.ifEmpty { null } ?: nameOf(uri), uri.toString(), size, lengthOf(uri))
            context.dataStore.edit { prefs -> prefs[key] = TogetherJson.encodeToString(serializer, (listOf(video) + read(prefs[key]).filterNot { it.print == print }).take(KEEP)) }
            video
        } catch (e: IOException) {
            Timber.tag("Cinema").w(e, "can't read the film")
            null
        } catch (e: SecurityException) {
            Timber.tag("Cinema").w(e, "may not read the film")
            null
        }
    }

    /** Off the list. A copy this app was given goes with it; a file of the person's own is left alone. */
    suspend fun forget(video: LocalVideo) {
        if (video.given) withContext(Dispatchers.IO) { Uri.parse(video.uri).toFile().delete() }
        context.dataStore.edit { prefs -> prefs[key] = TogetherJson.encodeToString(serializer, read(prefs[key]).filterNot { it.print == video.print }) }
    }

    private fun nameOf(uri: Uri): String {
        val name = if (uri.scheme == "file") uri.toFile().name else context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        return name?.substringBeforeLast('.')?.trim()?.take(120)?.ifEmpty { null } ?: "Video"
    }

    private fun lengthOf(uri: Uri): Long = try {
        MediaMetadataRetriever().run {
            try {
                setDataSource(context, uri)
                extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
            } finally {
                release()
            }
        }
    } catch (e: RuntimeException) {
        // It says so for a format it doesn't know; the player may still.
        0
    }

    private companion object {
        const val KEEP = 100
    }
}
