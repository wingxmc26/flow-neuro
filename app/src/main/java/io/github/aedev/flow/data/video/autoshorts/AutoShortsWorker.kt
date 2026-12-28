package io.github.aedev.flow.data.video.autoshorts

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import io.github.aedev.flow.data.profile.ProfileWork
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

/** WorkManager persists this schedule, so it survives the app closing and the phone restarting. */
class AutoShortsWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Dependencies {
        fun autoShortsDownloader(): AutoShortsDownloader
    }

    override suspend fun doWork(): Result {
        if (!ProfileWork.belongsHere(this)) return Result.success()
        val downloader =
            EntryPointAccessors.fromApplication(applicationContext, Dependencies::class.java).autoShortsDownloader()
        return try {
            val manual = inputData.getBoolean(KEY_MANUAL, false)
            // A retried run carries on with its batch instead of counting from zero again.
            val continuing = manual && (inputData.getBoolean(KEY_CONTINUE, false) || runAttemptCount > 0)
            val more = downloader.run(manual, continuing)
            when {
                more && manual -> {
                    enqueueNow(applicationContext, continuing = true)
                    Result.success()
                }

                // A weak connection gives empty pages; try again rather than leave the rest to another tap.
                manual && downloader.isShort() && runAttemptCount < MAX_SEARCH_ATTEMPTS -> {
                    downloader.keepBatchOpen()
                    Result.retry()
                }

                else -> {
                    Result.success()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("AutoShortsWorker", "Run failed", e)
            val limit = if (inputData.getBoolean(KEY_MANUAL, false)) MAX_SEARCH_ATTEMPTS else MAX_ATTEMPTS
            if (runAttemptCount < limit) {
                if (inputData.getBoolean(KEY_MANUAL, false)) downloader.keepBatchOpen()
                Result.retry()
            } else {
                Result.success()
            }
        }
    }

    companion object {
        private const val PERIODIC = "auto_shorts_periodic"
        private const val NOW = "auto_shorts_now"
        private const val KEY_MANUAL = "manual"
        private const val KEY_CONTINUE = "continue"
        private const val MAX_ATTEMPTS = 3
        private const val MAX_SEARCH_ATTEMPTS = 20
        private const val RETRY_SECONDS = 30L

        /** Matches the schedule to [settings]; call after every settings change. */
        fun apply(
            context: Context,
            settings: AutoShortsSettings,
        ) {
            val rules = settings.effective()
            val work = WorkManager.getInstance(context)
            if (rules.mode == AutoShortsMode.MANUAL || rules.paused) {
                work.cancelUniqueWork(PERIODIC)
                return
            }
            val constraints =
                Constraints
                    .Builder()
                    .setRequiredNetworkType(if (rules.allowMobileData) NetworkType.CONNECTED else NetworkType.UNMETERED)
                    .setRequiresCharging(rules.chargingOnly)
                    .build()
            // WorkManager's shortest period is 15 minutes.
            val request =
                PeriodicWorkRequestBuilder<AutoShortsWorker>(rules.intervalMinutes.coerceAtLeast(15).toLong(), TimeUnit.MINUTES)
                    .setConstraints(constraints)
                    .setInputData(ProfileWork.data(context))
                    .addTag(ProfileWork.tag(context))
                    .build()
            work.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, request)
        }

        fun stopNow(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(NOW)
        }

        /** Carries on looking for the rest of a paused batch. */
        fun resume(context: Context) = enqueueNow(context, continuing = true)

        /** A new tap replaces a batch still being collected. */
        fun runNow(context: Context) = enqueueNow(context, continuing = false)

        private fun enqueueNow(
            context: Context,
            continuing: Boolean,
        ) {
            val request =
                OneTimeWorkRequestBuilder<AutoShortsWorker>()
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .setInputData(ProfileWork.data(context, workDataOf(KEY_MANUAL to true, KEY_CONTINUE to continuing)))
                    .setBackoffCriteria(BackoffPolicy.LINEAR, RETRY_SECONDS, TimeUnit.SECONDS)
                    .addTag(ProfileWork.tag(context))
                    .build()
            val policy = if (continuing) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.REPLACE
            WorkManager.getInstance(context).enqueueUniqueWork(NOW, policy, request)
        }
    }
}
