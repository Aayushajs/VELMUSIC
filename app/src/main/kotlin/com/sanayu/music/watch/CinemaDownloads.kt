package com.sanayu.music.watch

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.music.innertube.SharedHttp
import com.sanayu.music.MainActivity
import com.sanayu.music.R
import com.sanayu.music.cinema.Episode
import com.sanayu.music.cinema.Subtitle
import com.sanayu.music.cinema.TitleDetails
import com.sanayu.music.cinema.VideoFile
import com.sanayu.music.db.MusicDatabase
import com.sanayu.music.db.entities.CinemaDownload
import com.sanayu.music.network.pauseBeforeRetry
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import okhttp3.Request
import timber.log.Timber
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** Films kept on the phone: a queue in the database, worked through one at a time by [CinemaDownloadWorker]. */
@Singleton
class CinemaDownloads @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: CinemaRepository,
    database: MusicDatabase,
) {
    private val dao = database.cinemaDao
    val all: Flow<List<CinemaDownload>> = dao.downloads()

    suspend fun add(details: TitleDetails, episode: Episode, file: VideoFile) {
        // Not every source lets its films be kept.
        if (!details.title.keeps) return
        val known = dao.download(details.title.id, episode.key)
        if (known?.state == CinemaDownload.DONE || known?.state == CinemaDownload.RUNNING) return
        repository.keep(details)
        val path = pathOf(details.title.id, episode, file)
        // Another size starts afresh; the same one goes on from where it stopped.
        if (known != null && known.path != path) delete(known)
        dao.setDownload(
            CinemaDownload(
                titleId = details.title.id, episodeKey = episode.key, titleName = details.title.name, episodeName = episode.name,
                url = file.url, quality = file.quality.label, path = path, bytes = file.bytes,
                doneBytes = File(folder(context), "$path.part").length(), md5 = file.md5, addedAt = System.currentTimeMillis(),
            ),
        )
        start()
    }

    suspend fun pause(download: CinemaDownload) = dao.setDownloadState(download.titleId, download.episodeKey, CinemaDownload.PAUSED)

    /** Goes on with one that was paused, or tries again one that failed. */
    suspend fun resume(download: CinemaDownload) {
        dao.setDownloadState(download.titleId, download.episodeKey, CinemaDownload.QUEUED)
        start()
    }

    suspend fun delete(download: CinemaDownload) {
        dao.deleteDownload(download.titleId, download.episodeKey)
        withContext(Dispatchers.IO) {
            val file = File(folder(context), download.path)
            file.delete()
            // The unfinished part and the subtitles are named after it.
            file.parentFile?.listFiles { one -> one.name.startsWith(file.name + ".") }?.forEach { it.delete() }
            file.parentFile?.takeIf { it.list()?.isEmpty() == true }?.delete()
        }
    }

    /** The finished file, if it is still there. */
    suspend fun fileOf(titleId: String, episodeKey: String): File? =
        dao.download(titleId, episodeKey)?.takeIf { it.state == CinemaDownload.DONE }?.let { File(folder(context), it.path) }?.takeIf { it.length() > 0 }

    /** Also called when the app opens: a download the system stopped goes on. */
    fun start() {
        val request = OneTimeWorkRequestBuilder<CinemaDownloadWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    suspend fun startIfWaiting() {
        if (dao.nextDownload() != null) start()
    }

    companion object {
        private const val WORK = "cinema-downloads"

        fun folder(context: Context): File = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: File(context.filesDir, "movies")

        fun freeBytes(context: Context): Long = runCatching { StatFs(folder(context).apply { mkdirs() }.path).availableBytes }.getOrDefault(Long.MAX_VALUE)

        internal fun pathOf(titleId: String, episode: Episode, file: VideoFile): String {
            val name = MessageDigest.getInstance("SHA-1").digest((episode.key + "\n" + file.name).toByteArray()).joinToString("") { "%02x".format(it) }.take(16)
            val ending = file.name.substringAfterLast('.', "mp4").lowercase().takeIf { it.length in 1..5 && it.all(Char::isLetterOrDigit) } ?: "mp4"
            // Shared storage doesn't take a colon in a name.
            return "${titleId.replace(':', '_')}/$name.$ending"
        }

        /** Beside the film, so that it can be read without internet too. */
        fun subtitleFile(film: File, subtitle: Subtitle): File {
            val at = MessageDigest.getInstance("SHA-1").digest(subtitle.url.toByteArray()).joinToString("") { "%02x".format(it) }.take(10)
            return File("${film.path}.$at.sub")
        }
    }
}

/** Why a download can't go on by itself. */
internal class DownloadStopped(val problem: String) : IOException(problem)

class CinemaDownloadWorker(private val context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Parts {
        fun database(): MusicDatabase
        fun repository(): CinemaRepository
    }

    private val parts = EntryPointAccessors.fromApplication(context.applicationContext, Parts::class.java)
    private val dao = parts.database().cinemaDao
    private val http = SharedHttp.client.newBuilder().readTimeout(30, TimeUnit.SECONDS).build()

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        while (true) {
            val next = dao.nextDownload() ?: break
            dao.setDownloadState(next.titleId, next.episodeKey, CinemaDownload.RUNNING)
            show(next, next.doneBytes)
            var tries = 0
            while (true) {
                try {
                    val before = File(CinemaDownloads.folder(context), next.path + ".part").length()
                    if (!fetch(next)) break
                    dao.finishRunning(next.titleId, next.episodeKey, CinemaDownload.DONE, null, File(CinemaDownloads.folder(context), next.path).length(), File(CinemaDownloads.folder(context), next.path).length())
                    if (before > 0) Timber.tag("Cinema").d("went on from %d", before)
                    break
                } catch (e: DownloadStopped) {
                    fail(next, e.problem)
                    break
                } catch (e: IOException) {
                    currentCoroutineContext().ensureActive()
                    Timber.tag("Cinema").d(e, "download interrupted")
                    if (full(next)) { fail(next, CinemaDownload.NO_SPACE); break }
                    if (++tries > TRIES) { fail(next, CinemaDownload.NO_NETWORK); break }
                    context.pauseBeforeRetry(2_000L shl tries.coerceAtMost(5))
                }
            }
        }
        Result.success()
    }

    private suspend fun fail(download: CinemaDownload, problem: String) {
        val part = File(CinemaDownloads.folder(context), download.path + ".part").length()
        dao.finishRunning(download.titleId, download.episodeKey, CinemaDownload.FAILED, problem, part, download.bytes)
    }

    private fun full(download: CinemaDownload): Boolean {
        val part = File(CinemaDownloads.folder(context), download.path + ".part").length()
        return CinemaDownloads.freeBytes(context) < (download.bytes - part).coerceAtLeast(0) + SPARE_BYTES
    }

    /** False when it was paused or deleted meanwhile. */
    private suspend fun fetch(download: CinemaDownload): Boolean {
        val target = File(CinemaDownloads.folder(context), download.path)
        val part = File(target.path + ".part")
        target.parentFile?.mkdirs()
        if (full(download)) throw DownloadStopped(CinemaDownload.NO_SPACE)
        var done = part.length()
        if (download.bytes <= 0 || done < download.bytes) {
            val request = Request.Builder().url(download.url).apply { if (done > 0) header("Range", "bytes=$done-") }.build()
            val call = http.newCall(request)
            call.execute().use { response ->
                when {
                    // The whole file is here already, or it changed: the sum below tells.
                    response.code == 416 -> Unit
                    response.code in 400..499 && response.code != 408 && response.code != 429 -> throw DownloadStopped(CinemaDownload.GONE)
                    !response.isSuccessful -> throw IOException("The server answered ${response.code}")
                    else -> {
                        // A server that doesn't know ranges sends it from the start.
                        if (response.code != 206) done = 0
                        val total = response.body?.contentLength()?.takeIf { it > 0 }?.plus(done) ?: download.bytes
                        val input = response.body?.byteStream() ?: throw IOException("Nothing came")
                        RandomAccessFile(part, "rw").use { out ->
                            out.setLength(done)
                            out.seek(done)
                            val buffer = ByteArray(128 * 1024)
                            var told = 0L
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                out.write(buffer, 0, count)
                                done += count
                                val now = System.currentTimeMillis()
                                if (now - told < 700) continue
                                told = now
                                currentCoroutineContext().ensureActive()
                                if (dao.setDownloaded(download.titleId, download.episodeKey, done, total) == 0) {
                                    call.cancel()
                                    return false
                                }
                                show(download, done, total)
                            }
                        }
                        if (total > 0 && done < total) throw IOException("Ended early")
                    }
                }
            }
        }
        if (download.md5 != null && md5(part) != download.md5) {
            part.delete()
            throw DownloadStopped(CinemaDownload.DAMAGED)
        }
        subtitles(download)
        if (dao.download(download.titleId, download.episodeKey)?.state != CinemaDownload.RUNNING) return false
        if (!part.renameTo(target)) throw IOException("Couldn't keep the file")
        return true
    }

    /** A film without its subtitles is still a film. */
    private suspend fun subtitles(download: CinemaDownload) {
        val episode = parts.repository().details(download.titleId).getOrNull()?.episodes?.firstOrNull { it.key == download.episodeKey } ?: return
        for (subtitle in episode.subtitles) {
            val file = CinemaDownloads.subtitleFile(File(CinemaDownloads.folder(context), download.path), subtitle)
            if (file.exists()) continue
            try {
                http.newCall(Request.Builder().url(subtitle.url).build()).execute().use { response ->
                    if (response.isSuccessful) response.body?.bytes()?.takeIf { it.size < 4_000_000 }?.let(file::writeBytes)
                }
            } catch (e: IOException) {
                Timber.tag("Cinema").d(e, "no subtitles")
            }
        }
    }

    private suspend fun md5(file: File): String {
        val digest = MessageDigest.getInstance("MD5")
        file.inputStream().use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
                currentCoroutineContext().ensureActive()
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private suspend fun show(download: CinemaDownload, done: Long, total: Long = download.bytes) {
        try {
            val notification = notification(download, done, total)
            setForeground(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
                else ForegroundInfo(NOTIFICATION_ID, notification),
            )
        } catch (e: IllegalStateException) {
            // Started while the app was in the background: it goes on without a notification.
            Timber.tag("Cinema").d(e, "not in the foreground")
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val next = dao.nextDownload()
        val notification = if (next != null) notification(next, next.doneBytes, next.bytes) else notification(null, 0, 0)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(NOTIFICATION_ID, notification)
    }

    private fun notification(download: CinemaDownload?, done: Long, total: Long): Notification {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.cinema_downloads), NotificationManager.IMPORTANCE_LOW),
        )
        val open = PendingIntent.getActivity(
            context, NOTIFICATION_ID,
            Intent(Intent.ACTION_VIEW, Uri.parse("sanayu://cinema/downloads"), context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.download)
            .setContentTitle(download?.titleName ?: context.getString(R.string.cinema_downloads))
            .setContentText(download?.episodeName?.takeIf { it != download.titleName })
            .setProgress(1000, if (total > 0) (done * 1000 / total).toInt() else 0, total <= 0)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setContentIntent(open)
            .build()
    }

    private companion object {
        const val TRIES = 8
        const val SPARE_BYTES = 200L * 1024 * 1024
        const val CHANNEL = "cinema_downloads"
        const val NOTIFICATION_ID = 7301
    }
}
