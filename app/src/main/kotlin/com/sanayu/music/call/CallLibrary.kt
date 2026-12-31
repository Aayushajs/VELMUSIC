package com.sanayu.music.call

import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.music.innertube.SharedHttp
import com.music.innertube.YouTube
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.tukaani.xz.XZInputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * WebRTC's native half: 4 MB that only calls need. The APKs for one kind of processor leave it out
 * (packCallLibrary in app/build.gradle.kts) and name, in assets/calls.txt, its SHA-256 and where the
 * release they belong to has it. It is fetched once, as soon as there is someone to call, kept until
 * a release comes with another one, and never used unless it is exactly the file the APK names.
 */
object CallLibrary {
    private const val NAMED = "calls.txt"
    private val fetching = Mutex()

    /** Null when the APK carries the library itself. */
    private class Named(val sha256: String, val url: String)

    @Volatile private var named: Result<Named?>? = null

    private fun named(context: Context): Named? = (named ?: runCatching {
        try {
            context.assets.open(NAMED).bufferedReader().use { it.readLines() }.let { Named(it[0], it[1]) }
        } catch (_: FileNotFoundException) {
            null
        }
    }.also { named = it }).getOrThrow()

    private fun home(context: Context) = File(context.noBackupFilesDir, "calls")
    private fun file(context: Context, it: Named) = File(home(context), "${it.sha256}.so")

    fun ready(context: Context): Boolean = named(context)?.let { file(context, it).exists() } ?: true

    /** Gets it if it isn't here yet. Throws when it can't be had now. */
    suspend fun fetch(context: Context) {
        val it = named(context) ?: return
        fetching.withLock {
            if (file(context, it).exists()) return
            withContext(Dispatchers.IO) {
                val call = SharedHttp.client.newBuilder().proxy(YouTube.proxy).callTimeout(5, TimeUnit.MINUTES).build()
                    .newCall(Request.Builder().url(it.url).build())
                runInterruptible {
                    call.execute().use { response ->
                        if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                        keep(context, it, response.body.byteStream())
                    }
                }
            }
        }
    }

    /** Has it ready ahead of the first call, however long that takes to work out. */
    suspend fun fetchInTime(context: Context) = try {
        fetch(context)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w("Call", "the call library comes later", e)
        val again = OneTimeWorkRequestBuilder<CallLibraryWorker>()
            .setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork("call-library", ExistingWorkPolicy.KEEP, again)
        Unit
    }

    /** All of it is here and is what the APK names before any of it is unpacked, which takes a slow phone a while. */
    private fun keep(context: Context, it: Named, from: InputStream) {
        val home = home(context).apply { mkdirs() }
        val packed = File(home, "packed")
        val part = File(home, "part")
        part.delete()
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            packed.outputStream().use { out -> DigestInputStream(from, digest).copyTo(out, 64 * 1024) }
            val sha256 = digest.digest().joinToString("") { b -> "%02x".format(b) }
            if (sha256 != it.sha256) throw IOException("this isn't the call library")
            part.outputStream().use { out -> XZInputStream(packed.inputStream().buffered()).use { xz -> xz.copyTo(out, 256 * 1024) } }
            part.setReadOnly()
            val file = file(context, it)
            if (!part.renameTo(file)) throw IOException("the call library couldn't be put in place")
            home.listFiles()?.forEach { old -> if (old != file) old.delete() }
        } finally {
            packed.delete()
            part.delete()
        }
    }

    // The file is one the signed APK names by its hash, in the app's own storage.
    @SuppressLint("UnsafeDynamicallyLoadedCode")
    internal fun load(context: Context, name: String): Boolean {
        val it = named(context)
        if (it == null) {
            System.loadLibrary(name)
            return true
        }
        val file = file(context, it)
        try {
            System.load(file.absolutePath)
        } catch (e: UnsatisfiedLinkError) {
            // Damaged since: the next call gets it again.
            file.delete()
            throw e
        }
        return true
    }
}

class CallLibraryWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = try {
        CallLibrary.fetch(applicationContext)
        Result.success()
    } catch (e: IOException) {
        if (runAttemptCount < 12) Result.retry() else Result.failure()
    }
}
