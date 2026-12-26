package com.sanayu.music.extras.updater

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.sanayu.music.extras.updater.downloadmanager.DownloadNotificationManager
import com.sanayu.music.extras.updater.downloadmanager.UpdateDownloadWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import java.security.MessageDigest

/**
 * Fetches a new version and hands it to Android's installer, without leaving the app. Only a file that can
 * really replace this app is handed over.
 */
object InAppUpdate {
    sealed interface Step {
        data class Downloading(val fraction: Float) : Step
        data class Ready(val file: File) : Step
        data object Failed : Step
    }

    /** How handing the file to Android went. */
    sealed interface Outcome {
        data object Installing : Outcome

        /** Signed with another key than the installed app: Android never replaces it with this file. */
        data object OtherKey : Outcome

        /** Not newer than what is installed. */
        data object NotNewer : Outcome

        data object NoSpace : Outcome

        /** This build may not install apps, or the phone forbids it. */
        data object NotAllowed : Outcome

        /** Anything else; [reason] is what Android said. */
        data class Failed(val reason: String) : Outcome
    }

    private const val WORK = "update_download"

    private val outcome = MutableStateFlow<Outcome?>(null)

    /** The last install's end, or null before one. */
    val result: StateFlow<Outcome?> = outcome.asStateFlow()

    /** Keeps going if the app is put away; the notification shows how far it is. */
    fun download(context: Context, url: String, version: String, size: String): Flow<Step> {
        DownloadNotificationManager.initialize(context)
        val request = OneTimeWorkRequestBuilder<UpdateDownloadWorker>()
            .setInputData(workDataOf("apk_url" to url, "version" to version, "file_size" to size))
            .build()
        val work = WorkManager.getInstance(context)
        work.enqueueUniqueWork(WORK, ExistingWorkPolicy.REPLACE, request)
        return work.getWorkInfoByIdFlow(request.id).map { info ->
            when (info?.state) {
                WorkInfo.State.SUCCEEDED -> info.outputData.getString("file_path")?.let(::File)?.takeIf { it.exists() }?.let(Step::Ready) ?: Step.Failed
                WorkInfo.State.FAILED, WorkInfo.State.CANCELLED -> Step.Failed
                else -> Step.Downloading(info?.progress?.getFloat("progress", 0f) ?: 0f)
            }
        }
    }

    /** Whether this build may install apps at all: the build without Google's services may not. */
    fun canEverInstall(context: Context): Boolean =
        context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions?.contains(Manifest.permission.REQUEST_INSTALL_PACKAGES) == true

    /** Android asks once whether this app may install updates. */
    fun mayInstall(context: Context): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    fun askToInstall(context: Context) {
        context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Null when [file] can replace this app; otherwise why it can't. */
    fun check(context: Context, file: File): Outcome? {
        val manager = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES else @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES
        val coming = manager.getPackageArchiveInfo(file.absolutePath, flags) ?: return Outcome.Failed("The file isn't an app")
        val here = manager.getPackageInfo(context.packageName, flags)
        return when {
            coming.packageName != context.packageName -> Outcome.Failed("Another app's file")
            PackageInfoCompat.getLongVersionCode(coming) <= PackageInfoCompat.getLongVersionCode(here) -> Outcome.NotNewer
            signers(coming).isEmpty() || signers(coming).intersect(signers(here)).isEmpty() -> Outcome.OtherKey
            else -> null
        }
    }

    @Suppress("DEPRECATION")
    private fun signers(info: PackageInfo): Set<String> {
        val all = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.let { if (it.hasMultipleSigners()) it.apkContentsSigners else it.signingCertificateHistory }
        } else info.signatures
        return all.orEmpty().map { signature -> MessageDigest.getInstance("SHA-256").digest(signature.toByteArray()).joinToString("") { "%02x".format(it) } }.toSet()
    }

    /** A downloaded update that this app has already reached is of no use: it is deleted so it can't be installed again. */
    suspend fun tidy(context: Context) = withContext(Dispatchers.IO) {
        val folder = context.getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS) ?: return@withContext
        folder.walkTopDown().filter { it.isFile && it.extension.equals("apk", ignoreCase = true) }.forEach { file ->
            if (check(context, file) != null) file.delete()
        }
    }

    /**
     * Hands [file] to Android's installer, which asks the person and says itself how it went. A file that
     * can't replace this app (an older one left from an earlier update, or another key) is refused first:
     * Android would put the same version back and call it done.
     */
    suspend fun install(context: Context, file: File) {
        val problem = withContext(Dispatchers.IO) { if (file.exists()) check(context, file) else Outcome.Failed("The file is gone") }
        outcome.value = problem ?: Outcome.Installing
        if (problem != null) {
            Timber.i("update refused: %s", problem)
            if (problem == Outcome.NotNewer) file.delete()
            return
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.FileProvider", file)
        try {
            context.startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (e: android.content.ActivityNotFoundException) {
            outcome.value = Outcome.NotAllowed
        }
    }

    internal fun refused(why: Outcome) {
        outcome.value = why
    }

    fun forget() {
        outcome.value = null
    }
}
