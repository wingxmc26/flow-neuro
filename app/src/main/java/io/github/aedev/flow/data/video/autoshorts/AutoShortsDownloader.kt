package io.github.aedev.flow.data.video.autoshorts

import android.content.Context
import android.os.BatteryManager
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.local.LikedVideosRepository
import io.github.aedev.flow.data.local.PlaylistRepository
import io.github.aedev.flow.data.local.ViewHistory
import io.github.aedev.flow.data.local.dao.DownloadDao
import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.model.toVideo
import io.github.aedev.flow.data.repository.YouTubeRepository
import io.github.aedev.flow.data.shorts.ShortsFeedRepository
import io.github.aedev.flow.data.shorts.isShortComplete
import io.github.aedev.flow.data.video.BackgroundDownloadQueuer
import io.github.aedev.flow.data.video.QueueOutcome
import io.github.aedev.flow.data.video.VideoDownloadManager
import io.github.aedev.flow.data.video.downloader.tags.DownloadKind
import io.github.aedev.flow.utils.NetworkState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Calendar
import javax.inject.Inject
import javax.inject.Singleton

/** Picks Shorts from the FlowNeuro Shorts feed and hands them to the ordinary download queue. */
@Singleton
class AutoShortsDownloader
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val store: AutoShortsStore,
        private val feed: ShortsFeedRepository,
        private val youTube: YouTubeRepository,
        private val queuer: BackgroundDownloadQueuer,
        private val downloads: VideoDownloadManager,
        private val downloadDao: DownloadDao,
        private val viewHistory: ViewHistory,
        private val liked: LikedVideosRepository,
        private val playlists: PlaylistRepository,
    ) {
        private val running = Mutex()

        /**
         * One scheduled pass, or with [manual] a "Download now" tap: that skips the mode, schedule
         * and count limits, but never the network or storage rules.
         */
        suspend fun run(manual: Boolean): AutoShortsAllowance =
            running.withLock {
                cleanUp()
                val state = store.read()
                val now = System.currentTimeMillis()
                val allowance = allowanceFor(state, manual, now)
                store.update { it.copy(lastRunAt = now, lastBlock = allowance.block) }
                if (allowance.count > 0) queueFromFeed(state, manual, allowance.count)
                allowance
            }

        private suspend fun allowanceFor(
            state: AutoShortsState,
            manual: Boolean,
            now: Long,
        ): AutoShortsAllowance {
            var rules = state.settings.effective()
            if (manual) {
                rules =
                    rules.copy(
                        mode = AutoShortsMode.CUSTOM,
                        paused = false,
                        windowEnabled = false,
                        chargingOnly = false,
                        minBatteryPercent = 0,
                        maxPerHour = 0,
                        maxPerDay = 0,
                        maxOnDevice = 0,
                    )
            }
            val onDevice =
                downloadDao.getAllDownloadsWithItemsOnce().count { it.download.kind == DownloadKind.SHORT }
            return AutoShortsPolicy.allowance(
                settings = rules,
                conditions = conditions(),
                log = state.log,
                onDevice = onDevice,
                nowMs = now,
                hourOfDay = Calendar.getInstance().get(Calendar.HOUR_OF_DAY),
            )
        }

        fun conditions(): DeviceConditions {
            val battery = context.getSystemService(BatteryManager::class.java)
            return DeviceConditions(
                metered = NetworkState.isMetered(context),
                charging = battery.isCharging,
                batteryPercent = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY),
                freeBytes = (context.getExternalFilesDir(null) ?: context.filesDir).usableSpace,
            )
        }

        private suspend fun queueFromFeed(
            state: AutoShortsState,
            manual: Boolean,
            wanted: Int,
        ) {
            val rules = state.settings.effective()
            // A Short queued once is never queued again, even after it was deleted.
            val seen = state.log.mapTo(HashSet()) { it.videoId }
            var queued = 0
            var page = feed.openFeed(null)
            var pages = 0
            while (queued < wanted && page.isNotEmpty() && pages < MAX_PAGES) {
                for (short in page) {
                    if (queued >= wanted) break
                    if (short.id in seen || downloadDao.getDownloadWithItems(short.id) != null) continue
                    val video = describe(short.toVideo())
                    if (feed.isBlocked(video.channelId, video.title, video.channelName)) continue
                    if (!AutoShortsPolicy.matchesKeywords(rules.keywords, video.title, video.channelName, video.description)) continue
                    val outcome =
                        try {
                            queuer.queue(video, false, rules.downloadHeight)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.w(TAG, "Could not queue ${video.id}", e)
                            QueueOutcome.UNAVAILABLE
                        }
                    if (outcome == QueueOutcome.QUEUED) {
                        queued++
                        seen += video.id
                        store.update { it.copy(log = it.log + AutoShortsEntry(video.id, System.currentTimeMillis())) }
                        feed.recordShown(video.id)
                    }
                }
                pages++
                if (queued < wanted && pages < MAX_PAGES) page = feed.nextPage()
            }
            Log.d(TAG, "Queued $queued of $wanted Shorts (manual=$manual)")
        }

        /** Feed reels arrive as an id and a poster; title and channel come from the watch page. */
        private suspend fun describe(video: Video): Video =
            try {
                withTimeoutOrNull(METADATA_TIMEOUT_MS) { youTube.enrichFromWatchMetadata(video) } ?: video
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "No metadata for ${video.id}", e)
                video
            }

        /** Deletes watched auto downloads, only when the viewer turned cleanup on. */
        suspend fun cleanUp() {
            val state = store.read()
            if (!state.settings.effective().cleanupEnabled) return
            val watchedAt = HashMap<String, Long>()
            state.log.forEach { entry ->
                val progress = viewHistory.getWatchProgress(entry.videoId) ?: return@forEach
                if (isShortComplete(progress.position, progress.duration)) watchedAt[entry.videoId] = progress.timestamp
            }
            val kept = HashSet(state.favourites)
            kept += state.ratings.filterValues { it }.keys
            kept += liked.getAllLikedVideos().first().map { it.videoId }
            kept += playlists.getSavedShortsFlow().first().map { it.id }
            AutoShortsPolicy
                .cleanupCandidates(state.settings, state.log, watchedAt, kept, System.currentTimeMillis())
                .forEach { downloads.deleteDownload(it) }
        }

        private companion object {
            const val TAG = "AutoShortsDownloader"
            const val MAX_PAGES = 4
            const val METADATA_TIMEOUT_MS = 8_000L
        }
    }
