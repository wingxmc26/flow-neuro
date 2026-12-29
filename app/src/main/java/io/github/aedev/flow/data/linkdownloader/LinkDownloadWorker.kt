package io.github.aedev.flow.data.linkdownloader

import android.app.Notification
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import io.github.aedev.flow.R
import io.github.aedev.flow.notification.NotificationHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

data class LinkDownload(
    val id: UUID,
    val title: String,
    val state: WorkInfo.State,
    val percent: Int,
)

/** Downloads one pasted link, one at a time, as a foreground job so leaving the app does not stop it. */
class LinkDownloadWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Dependencies {
        fun linkDownloadEngine(): LinkDownloadEngine

        fun linkGallerySaver(): LinkGallerySaver
    }

    override suspend fun doWork(): Result {
        val url = inputData.getString(KEY_URL) ?: return Result.failure()
        val title = inputData.getString(KEY_TITLE).orEmpty()
        val dependencies = EntryPointAccessors.fromApplication(applicationContext, Dependencies::class.java)
        val engine = dependencies.linkDownloadEngine()
        val directory = File(applicationContext.cacheDir, "link_downloads/$id").apply { mkdirs() }
        return try {
            showForeground(title, 0)
            coroutineScope {
                var percent = 0
                val download =
                    async {
                        val info = inputData.getString(KEY_INFO)
                        engine.download(url, info, inputData.getInt(KEY_QUALITY, 0), directory, id.toString()) {
                            percent = it.toInt().coerceIn(0, 100)
                        }
                    }
                val report =
                    async {
                        while (isActive) {
                            setProgress(workDataOf(KEY_PERCENT to percent))
                            showForeground(title, percent)
                            delay(REPORT_MILLIS)
                        }
                    }
                try {
                    dependencies.linkGallerySaver().save(download.await())
                } catch (e: CancellationException) {
                    // yt-dlp is its own process and keeps running unless it is killed.
                    engine.cancel(id.toString())
                    throw e
                } finally {
                    report.cancel()
                }
            }
            directory.deleteRecursively()
            Result.success()
        } catch (e: CancellationException) {
            // Stopped by the system it runs again and resumes; cancelled by hand, the cache is cleared by Android.
            throw e
        } catch (e: Exception) {
            Log.w("LinkDownloadWorker", "Download failed", e)
            // A weak connection drops; the partial file stays so the next try carries on from it.
            if (runAttemptCount < MAX_RETRIES) {
                Result.retry()
            } else {
                directory.deleteRecursively()
                Result.failure()
            }
        }
    }

    private suspend fun showForeground(
        title: String,
        percent: Int,
    ) {
        val notification: Notification =
            NotificationCompat
                .Builder(applicationContext, NotificationHelper.CHANNEL_DOWNLOADS)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(title.ifEmpty { applicationContext.getString(R.string.neuro_link_tab) })
                .setProgress(100, percent, percent == 0)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .build()
        val info =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                ForegroundInfo(NOTIFICATION_ID, notification)
            }
        // Android may refuse a foreground start from the background; the download still runs.
        try {
            setForeground(info)
        } catch (e: IllegalStateException) {
            Log.w("LinkDownloadWorker", "Running without a notification", e)
        }
    }

    companion object {
        private const val QUEUE = "link_downloads"
        private const val KEY_URL = "url"
        private const val KEY_INFO = "info"
        private const val MAX_RETRIES = 5
        private const val RETRY_SECONDS = 30L
        private const val KEY_TITLE = "title"
        private const val KEY_QUALITY = "quality"
        private const val KEY_PERCENT = "percent"
        private const val TITLE_TAG = "title:"
        private const val NOTIFICATION_ID = 7302
        private const val REPORT_MILLIS = 1000L

        fun enqueue(
            context: Context,
            info: LinkInfo,
            quality: Int,
        ) {
            val title = info.title.take(120)
            val request =
                OneTimeWorkRequestBuilder<LinkDownloadWorker>()
                    .setInputData(
                        workDataOf(KEY_URL to info.url, KEY_INFO to info.infoFile, KEY_TITLE to title, KEY_QUALITY to quality),
                    ).setBackoffCriteria(BackoffPolicy.LINEAR, RETRY_SECONDS, TimeUnit.SECONDS)
                    .addTag(QUEUE)
                    .addTag(TITLE_TAG + title)
                    .build()
            // APPEND_OR_REPLACE keeps later downloads alive when an earlier one fails.
            WorkManager.getInstance(context).enqueueUniqueWork(QUEUE, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        }

        fun downloads(context: Context): Flow<List<LinkDownload>> =
            WorkManager.getInstance(context).getWorkInfosByTagFlow(QUEUE).map { infos ->
                infos
                    .map { info ->
                        LinkDownload(
                            id = info.id,
                            title =
                                info.tags
                                    .firstOrNull { it.startsWith(TITLE_TAG) }
                                    ?.removePrefix(TITLE_TAG)
                                    .orEmpty(),
                            state = info.state,
                            percent = info.progress.getInt(KEY_PERCENT, 0),
                        )
                    }.sortedBy { it.state.isFinished }
            }

        fun cancel(
            context: Context,
            id: UUID,
        ) {
            WorkManager.getInstance(context).cancelWorkById(id)
        }
    }
}
