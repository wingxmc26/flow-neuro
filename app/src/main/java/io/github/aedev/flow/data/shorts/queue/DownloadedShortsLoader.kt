package io.github.aedev.flow.data.shorts.queue

import io.github.aedev.flow.data.local.dao.DownloadDao
import io.github.aedev.flow.data.local.entity.DownloadItemStatus
import io.github.aedev.flow.data.model.ShortVideo
import io.github.aedev.flow.data.video.downloader.tags.DownloadKind
import kotlinx.coroutines.flow.first

/** The finished Short downloads as one page, newest first. */
internal class DownloadedShortsLoader(
    private val downloadDao: DownloadDao,
    private val excludedIds: suspend () -> Set<String> = { emptySet() },
) : ShortsQueueLoader {
    override suspend fun initial(): ShortsQueuePage {
        val excluded = excludedIds()
        return ShortsQueuePage(
            items =
                downloadDao
                    .getAllDownloadsWithItems()
                    .first()
                    .filter { it.download.kind == DownloadKind.SHORT && it.overallStatus == DownloadItemStatus.COMPLETED && it.primaryFilePath != null }
                    .filter { it.download.videoId !in excluded }
                    .sortedByDescending { it.download.createdAt }
                    .map {
                        ShortVideo(
                            id = it.download.videoId,
                            thumbnailUrl = it.download.thumbnailPath ?: it.download.thumbnailUrl,
                            title = it.download.title,
                            channelName = it.download.uploader,
                        )
                    },
        )
    }

    override suspend fun more(cursor: String?): ShortsQueuePage = ShortsQueuePage(emptyList())
}
