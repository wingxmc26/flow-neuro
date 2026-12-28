package io.github.aedev.flow.data.video.autoshorts

import io.github.aedev.flow.data.shorts.queue.ChannelShortsLoader
import io.github.aedev.flow.data.model.ShortVideo
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.async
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
         * One scheduled pass, or with [manual] a "Download now" tap: that follows the viewer's count,
         * quality and network choices instead of the schedule and count limits. A large count takes
         * longer than one worker may run, so true means [continuing] it in another one.
         */
        suspend fun run(
            manual: Boolean,
            continuing: Boolean = false,
        ): Boolean =
            running.withLock {
                cleanUp()
                val state = store.read()
                val now = System.currentTimeMillis()
                val batchInProgress = state.batchRunning && now - state.batchStartedAt < BATCH_STALE_MS
                val wanted: Int
                val height: Int
                val block: AutoShortsBlock?
                if (manual) {
                    val plan = AutoShortsPolicy.manualPlan(state.settings, conditions())
                    wanted = if (continuing && plan.block == null) state.batchWanted - queuedSince(state.batchStartedAt) else plan.count
                    height = plan.height
                    block = plan.block
                } else {
                    val allowance = allowanceFor(state, now)
                    wanted = allowance.count
                    height = state.settings.effective().downloadHeight
                    block = allowance.block
                }
                store.update { it.copy(lastRunAt = now, lastBlock = block) }
                if (wanted <= 0) {
                    if (manual) store.update { it.copy(batchRunning = false) }
                    return@withLock false
                }
                // A scheduled pass between two parts of a large batch must not restart its count.
                val ownsBatch = manual || !batchInProgress
                if (ownsBatch) {
                    store.update {
                        if (continuing) {
                            it.copy(batchRunning = true)
                        } else {
                            it.copy(batchStartedAt = now, batchWanted = wanted, batchRunning = true, batchPaused = false)
                        }
                    }
                }
                var more = false
                try {
                    more = queueFromFeed(state, height, wanted)
                } finally {
                    if (ownsBatch && !more) store.update { it.copy(batchRunning = false) }
                }
                more
            }

        /** Whether the latest "Download now" still has Shorts to find, for a reason that may pass. */
        fun isShort(): Boolean {
            val state = store.read()
            return !state.batchPaused &&
                state.lastBlock == null &&
                state.batchWanted > queuedSince(state.batchStartedAt)
        }

        /** Keeps the batch shown as running while another try for it is waiting. */
        fun keepBatchOpen() = store.update { it.copy(batchRunning = true) }

        private fun queuedSince(startedAt: Long): Int = store.read().log.count { it.queuedAt >= startedAt }

        private suspend fun allowanceFor(
            state: AutoShortsState,
            now: Long,
        ): AutoShortsAllowance {
            val onDevice =
                downloadDao.getAllDownloadsWithItemsOnce().count { it.download.kind == DownloadKind.SHORT }
            return AutoShortsPolicy.allowance(
                settings = state.settings,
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

        /** Queues up to [wanted] new Shorts; true when time ran out with some still to find. */
        private suspend fun queueFromFeed(
            state: AutoShortsState,
            height: Int,
            wanted: Int,
        ): Boolean {
            val rules = state.settings.effective()
            // A Short queued once is never queued again, even after it was deleted.
            val seen = state.log.mapTo(HashSet()) { it.videoId }
            val deadline = System.currentTimeMillis() + RUN_BUDGET_MS
            val seeds = ArrayList<String>()
            var queued = 0
            var dry = 0
            val channels = state.settings.channelIds.takeIf { it.isNotEmpty() }?.let(::ChannelPages)
            var page = channels?.next() ?: feed.openFeed(null)
            // Chosen channels end when their tabs do; the feed is given up after too many pages with nothing new.
            while (queued < wanted && if (channels != null) page.isNotEmpty() else dry < MAX_DRY_PAGES) {
                val before = queued
                val fresh = page.filter { it.id !in seen && downloadDao.getDownloadWithItems(it.id) == null }
                for (group in fresh.chunked(METADATA_PARALLEL)) {
                    if (queued >= wanted) break
                    if (System.currentTimeMillis() >= deadline) return true
                    if (conditions().freeBytes < rules.minFreeMb * BYTES_PER_MB) {
                        store.update { it.copy(lastBlock = AutoShortsBlock.LOW_STORAGE) }
                        return false
                    }
                    // The reel is a Short, which keeps it out of the gallery and the video list.
                    val videos = coroutineScope { group.map { async { describe(it.toVideo()).copy(isShort = true) } }.awaitAll() }
                    for (video in videos) {
                        if (queued >= wanted) break
                        seen += video.id
                        if (feed.isBlocked(video.channelId, video.title, video.channelName)) continue
                        if (!AutoShortsPolicy.matchesKeywords(rules.keywords, video.title, video.channelName, video.description)) continue
                        val outcome =
                            try {
                                queuer.queue(video, false, height)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Log.w(TAG, "Could not queue ${video.id}", e)
                                QueueOutcome.UNAVAILABLE
                            }
                        if (outcome == QueueOutcome.QUEUED) {
                            queued++
                            seeds += video.id
                            store.update { it.copy(log = it.log + AutoShortsEntry(video.id, System.currentTimeMillis())) }
                            feed.recordShown(video.id)
                        }
                    }
                }
                dry = if (queued == before) dry + 1 else 0
                if (queued >= wanted || (channels == null && dry >= MAX_DRY_PAGES)) break
                if (System.currentTimeMillis() >= deadline) return true
                if (channels != null) {
                    page = channels.next()
                    continue
                }
                // One feed runs out long before hundreds: then start again from a Short just found.
                page = if (dry == 0 && page.isNotEmpty()) feed.nextPage() else emptyList()
                if (page.isEmpty()) page = feed.openFeed(seeds.randomOrNull() ?: seen.randomOrNull())
            }
            Log.d(TAG, "Queued $queued of $wanted Shorts")
            return false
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
            if (state.settings.deleteDisliked) deleteDisliked()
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

        /** Saved Shorts and favourites are never deleted automatically, whatever their rating. */
        private suspend fun deleteDisliked() {
            val kept = store.read().favourites + playlists.getSavedShortsFlow().first().map { it.id }
            val disliked = liked.dislikedVideoIds() - kept
            downloadDao
                .getAllDownloadsWithItemsOnce()
                .filter { it.download.kind == DownloadKind.SHORT && it.download.videoId in disliked }
                .forEach { downloads.deleteDownload(it.download.videoId) }
        }

        /** The chosen channels' Shorts tabs, a page from each in turn. */
        private class ChannelPages(
            channelIds: Set<String>,
        ) {
            private val waiting =
                ArrayDeque(channelIds.map { ChannelShortsLoader("https://www.youtube.com/channel/$it") to false })

            suspend fun next(): List<ShortVideo> {
                while (waiting.isNotEmpty()) {
                    val (loader, started) = waiting.removeFirst()
                    val page =
                        try {
                            if (started) loader.more(null) else loader.initial()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.w(TAG, "Could not read a channel's Shorts", e)
                            continue
                        }
                    if (!page.exhausted) waiting.addLast(loader to true)
                    if (page.items.isNotEmpty()) return page.items
                }
                return emptyList()
            }
        }

        private companion object {
            const val TAG = "AutoShortsDownloader"
            const val MAX_DRY_PAGES = 12
            const val METADATA_PARALLEL = 4
            const val RUN_BUDGET_MS = 7 * 60_000L
            const val BATCH_STALE_MS = 6 * 3_600_000L
            const val BYTES_PER_MB = 1024L * 1024L
            const val METADATA_TIMEOUT_MS = 8_000L
        }
    }
