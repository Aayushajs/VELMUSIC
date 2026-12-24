package com.shiny.music.shinymusic.updater

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.shiny.music.shinymusic.updater.downloadmanager.DownloadNotificationManager
import com.shiny.music.shinymusic.updater.downloadmanager.UpdateDownloadWorker
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.io.File

/** Fetches a new version and hands it to Android's installer, without leaving the app. */
object InAppUpdate {
    sealed interface Step {
        data class Downloading(val fraction: Float) : Step
        data class Ready(val file: File) : Step
        data object Failed : Step
    }

    private const val WORK = "update_download"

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

    /** Android asks once whether this app may install updates. */
    fun mayInstall(context: Context): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    fun askToInstall(context: Context) {
        context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
    }

    fun install(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.FileProvider", file)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
