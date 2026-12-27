package io.github.aedev.flow.ui.screens.autoshorts

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.local.LikedVideosRepository
import io.github.aedev.flow.data.local.PlayerPreferences
import io.github.aedev.flow.data.local.PlaylistRepository
import io.github.aedev.flow.data.local.ViewHistory
import io.github.aedev.flow.data.local.entity.DownloadItemStatus
import io.github.aedev.flow.data.local.entity.DownloadWithItems
import io.github.aedev.flow.data.shorts.isShortComplete
import io.github.aedev.flow.data.video.VideoDownloadManager
import io.github.aedev.flow.data.video.autoshorts.AutoShortsNetwork
import io.github.aedev.flow.data.video.autoshorts.AutoShortsPolicy
import io.github.aedev.flow.data.video.autoshorts.AutoShortsSettings
import io.github.aedev.flow.data.video.autoshorts.AutoShortsState
import io.github.aedev.flow.data.video.autoshorts.AutoShortsStore
import io.github.aedev.flow.data.video.autoshorts.AutoShortsWorker
import io.github.aedev.flow.data.video.downloader.tags.DownloadKind
import io.github.aedev.flow.data.video.downloader.work.DownloadController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class OfflineShort(
    val id: String,
    val title: String,
    val channel: String,
    val thumbnail: String,
    val path: String,
    val createdAt: Long,
    val bytes: Long,
    val watched: Boolean,
    val disliked: Boolean,
    /** Saved or favourite: never deleted automatically. */
    val kept: Boolean,
)

data class AutoShortsUi(
    val state: AutoShortsState = AutoShortsState(),
    val shorts: List<OfflineShort> = emptyList(),
    val active: Int = 0,
    val pending: Int = 0,
    val failed: Int = 0,
    val queuedLastHour: Int = 0,
    val queuedLastDay: Int = 0,
    val autoBytes: Long = 0L,
    val freeBytes: Long = 0L,
    val loaded: Boolean = false,
    val batchDone: Int = 0,
    /** 0 when nothing is being downloaded. */
    val batchTotal: Int = 0,
)

@HiltViewModel
class AutoShortsViewModel
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val store: AutoShortsStore,
        private val downloads: VideoDownloadManager,
        private val controller: DownloadController,
        private val viewHistory: ViewHistory,
        private val preferences: PlayerPreferences,
        private val liked: LikedVideosRepository,
        private val playlists: PlaylistRepository,
    ) : ViewModel() {
        val ui =
            combine(
                store.state,
                downloads.allDownloads,
                viewHistory.getVideoHistoryFlow(),
                liked.getAllLikedVideos(),
                playlists.getSavedShortsFlow(),
            ) { state, rows, _, _, _ ->
                build(state, rows.filter { it.download.kind == DownloadKind.SHORT })
            }.flowOn(Dispatchers.IO)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), AutoShortsUi())

        private suspend fun build(
            state: AutoShortsState,
            rows: List<DownloadWithItems>,
        ): AutoShortsUi {
            val now = System.currentTimeMillis()
            val autoIds = state.log.mapTo(HashSet()) { it.videoId }
            val finished = rows.filter { it.overallStatus == DownloadItemStatus.COMPLETED }
            val disliked = liked.dislikedVideoIds()
            val saved = playlists.getSavedShortsFlow().first().mapTo(HashSet()) { it.id }
            val batch =
                state.log
                    .filter { state.batchStartedAt > 0L && it.queuedAt >= state.batchStartedAt }
                    .mapTo(HashSet()) { it.videoId }
            val batchRows = rows.filter { it.download.videoId in batch }
            val batchBusy =
                state.batchRunning ||
                    batchRows.any {
                        it.overallStatus == DownloadItemStatus.PENDING || it.overallStatus == DownloadItemStatus.DOWNLOADING
                    }
            return AutoShortsUi(
                batchDone = batchRows.count { it.overallStatus == DownloadItemStatus.COMPLETED },
                batchTotal = if (!batchBusy) 0 else if (state.batchRunning) state.batchWanted else batch.size,
                state = state,
                shorts =
                    finished.mapNotNull { row ->
                        val path = row.primaryFilePath ?: return@mapNotNull null
                        val id = row.download.videoId
                        val progress = viewHistory.getWatchProgress(id)
                        OfflineShort(
                            id = id,
                            title = row.download.title,
                            channel = row.download.uploader,
                            thumbnail = row.download.thumbnailPath ?: row.download.thumbnailUrl,
                            path = path,
                            createdAt = row.download.createdAt,
                            bytes = row.totalSize,
                            watched = progress != null && isShortComplete(progress.position, progress.duration),
                            disliked = id in disliked,
                            kept = id in saved || id in state.favourites,
                        )
                    },
                active = rows.count { it.overallStatus == DownloadItemStatus.DOWNLOADING },
                pending =
                    rows.count {
                        it.overallStatus == DownloadItemStatus.PENDING || it.overallStatus == DownloadItemStatus.PAUSED
                    },
                failed = rows.count { it.overallStatus == DownloadItemStatus.FAILED },
                queuedLastHour = AutoShortsPolicy.queuedLastHour(state.log, now),
                queuedLastDay = AutoShortsPolicy.queuedLastDay(state.log, now),
                autoBytes = finished.filter { it.download.videoId in autoIds }.sumOf { it.totalSize },
                freeBytes = (context.getExternalFilesDir(null) ?: context.filesDir).usableSpace,
                loaded = true,
            )
        }

        fun change(transform: (AutoShortsSettings) -> AutoShortsSettings) {
            store.update { it.copy(settings = transform(it.settings)) }
            AutoShortsWorker.apply(context, store.read().settings)
        }

        fun downloadNow() {
            viewModelScope.launch {
                // The download queue has one network rule for the whole app, so an explicit choice sets it.
                when (store.read().settings.manualNetwork) {
                    AutoShortsNetwork.WIFI -> preferences.setDownloadOverWifiOnly(true)
                    AutoShortsNetwork.ANY -> preferences.setDownloadOverWifiOnly(false)
                    AutoShortsNetwork.AUTO -> Unit
                }
                AutoShortsWorker.runNow(context)
            }
        }

        fun cancelUnfinished() {
            AutoShortsWorker.stopNow(context)
            viewModelScope.launch {
                downloads.allDownloads
                    .first()
                    .filter { it.download.kind == DownloadKind.SHORT && it.overallStatus != DownloadItemStatus.COMPLETED }
                    .forEach { controller.cancel(it.download.videoId) }
            }
        }

        fun retryFailed() {
            viewModelScope.launch {
                downloads.allDownloads
                    .first()
                    .filter { it.download.kind == DownloadKind.SHORT && it.overallStatus == DownloadItemStatus.FAILED }
                    .forEach { controller.retry(it.download.videoId) }
            }
        }

        fun delete(
            id: String,
            onDone: () -> Unit,
        ) {
            viewModelScope.launch {
                downloads.deleteDownload(id)
                onDone()
            }
        }

        /** Liked, saved and favourite Shorts are kept: clearing what was watched must not take them with it. */
        fun clearWatched(onDone: () -> Unit) {
            viewModelScope.launch {
                val kept =
                    store.read().favourites +
                        liked.getAllLikedVideos().first().map { it.videoId } +
                        playlists.getSavedShortsFlow().first().map { it.id }
                ui.value.shorts
                    .filter { it.watched && it.id !in kept }
                    .forEach { downloads.deleteDownload(it.id) }
                onDone()
            }
        }

        fun deleteDisliked(
            includeKept: Boolean,
            onDone: () -> Unit,
        ) {
            val ids = ui.value.shorts.filter { it.disliked && (includeKept || !it.kept) }.map { it.id }
            viewModelScope.launch {
                ids.forEach { downloads.deleteDownload(it) }
                onDone()
            }
        }

        /** Removes every downloaded Short, favourites included, and drops whatever is still queued. */
        fun clearAll(onDone: () -> Unit) {
            AutoShortsWorker.stopNow(context)
            viewModelScope.launch {
                downloads.allDownloads
                    .first()
                    .filter { it.download.kind == DownloadKind.SHORT }
                    .forEach {
                        val id = it.download.videoId
                        if (it.overallStatus != DownloadItemStatus.COMPLETED) controller.cancel(id)
                        downloads.deleteDownload(id)
                    }
                onDone()
            }
        }
    }
