package io.github.aedev.flow.data.linkdownloader

import android.content.Context
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class LinkInfo(
    val url: String,
    val title: String,
    val thumbnail: String?,
    val qualities: List<Int>,
)

/**
 * yt-dlp on the device. No account or cookies are ever handed to it, so it reaches only what a
 * signed-out visitor can.
 */
@Singleton
class LinkDownloadEngine
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        private val lock = Mutex()
        private var ready = false

        // The first call unpacks Python and FFmpeg, which takes a few seconds.
        private suspend fun prepare() =
            lock.withLock {
                if (!ready) {
                    YoutubeDL.getInstance().init(context)
                    FFmpeg.getInstance().init(context)
                    ready = true
                }
            }

        suspend fun probe(url: String): LinkInfo =
            withContext(Dispatchers.IO) {
                prepare()
                val info = YoutubeDL.getInstance().getInfo(YoutubeDLRequest(url).addOption("--no-playlist"))
                val sizes =
                    info.formats
                        .orEmpty()
                        .filter { it.vcodec != "none" }
                        .map { it.width to it.height }
                LinkInfo(url, info.title ?: url, info.thumbnail, LinkRules.qualities(sizes))
            }

        /** Downloads into [directory]; [processId] is what [cancel] takes. Blocks until the file is whole. */
        suspend fun download(
            url: String,
            quality: Int,
            directory: File,
            processId: String,
            onProgress: (Float) -> Unit,
        ): File =
            withContext(Dispatchers.IO) {
                prepare()
                val request =
                    YoutubeDLRequest(url)
                        .addOption("--no-playlist")
                        .addOption("--no-mtime")
                        .addOption("-f", "bv*+ba/b")
                        .addOption("-S", LinkRules.sortOrder(quality))
                        .addOption("--merge-output-format", "mp4")
                        .addOption("-o", "${directory.absolutePath}/%(title).80B [%(id)s].%(ext)s")
                YoutubeDL.getInstance().execute(request, processId) { progress, _, _ -> onProgress(progress) }
                directory
                    .listFiles()
                    .orEmpty()
                    .filter { it.isFile && !it.name.endsWith(".part") }
                    .maxByOrNull { it.length() }
                    ?: error("The download produced no file")
            }

        fun cancel(processId: String) {
            YoutubeDL.getInstance().destroyProcessById(processId)
        }

        /** Fetches the newest yt-dlp; sites change often and an old one stops working. */
        suspend fun update() {
            withContext(Dispatchers.IO) {
                prepare()
                YoutubeDL.getInstance().updateYoutubeDL(context, YoutubeDL.UpdateChannel.STABLE)
            }
        }
    }
