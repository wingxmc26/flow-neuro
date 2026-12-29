package io.github.aedev.flow.data.linkdownloader

import android.content.Context
import android.util.Log
import com.yausername.aria2c.Aria2c
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import com.yausername.youtubedl_android.YoutubeDLRequest
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

data class LinkInfo(
    val url: String,
    val title: String,
    val thumbnail: String?,
    val qualities: List<Int>,
    /** What yt-dlp read from the page. */
    val infoFile: String? = null,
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

        private val updating = Mutex()

        // The first call unpacks Python, FFmpeg and aria2c, which takes a few seconds.
        private suspend fun prepare() =
            lock.withLock {
                if (!ready) {
                    YoutubeDL.getInstance().init(context)
                    FFmpeg.getInstance().init(context)
                    Aria2c.getInstance().init(context)
                    ready = true
                }
            }

        suspend fun probe(url: String): LinkInfo =
            withContext(Dispatchers.IO) {
                prepare()
                val request = baseRequest(listOf(url)).addOption("--dump-json")
                val json = YoutubeDL.getInstance().execute(request, null, null).out
                val info = Json.parseToJsonElement(json).jsonObject
                val sizes =
                    (info["formats"] as? JsonArray)
                        .orEmpty()
                        .mapNotNull { it as? JsonObject }
                        .filter { it.text("vcodec") != "none" }
                        .map { it.number("width") to it.number("height") }
                // Kept so that the download does not have to read the page a second time.
                val folder = File(context.cacheDir, "link_info").apply { mkdirs() }
                folder.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > DAY_MILLIS }?.forEach { it.delete() }
                val saved = File(folder, "${UUID.randomUUID()}.json").apply { writeText(json) }
                LinkInfo(url, info.text("title") ?: url, info.text("thumbnail"), LinkRules.qualities(sizes), saved.path)
            }

        /** Downloads into [directory]; [processId] is what [cancel] takes. Blocks until the file is whole. */
        suspend fun download(
            url: String,
            infoFile: String?,
            quality: Int,
            directory: File,
            processId: String,
            onProgress: (Float) -> Unit,
        ): File =
            withContext(Dispatchers.IO) {
                prepare()

                fun run(request: YoutubeDLRequest) {
                    request
                        .addOption("--no-mtime")
                        .addOption("--retries", 10)
                        .addOption("--fragment-retries", 10)
                        .addOption("-f", "bv*+ba/b")
                        .addOption("-S", LinkRules.sortOrder(quality))
                        .addOption("--merge-output-format", "mp4")
                        .addOption("-o", "${directory.absolutePath}/%(title).80B [%(id)s].%(ext)s")
                    YoutubeDL.getInstance().execute(request, processId) { progress, _, _ -> onProgress(progress) }
                }

                val saved = infoFile?.let(::File)?.takeIf { it.isFile }
                try {
                    // aria2c fetches over several connections; the saved page skips reading it again.
                    val request =
                        if (saved != null) {
                            baseRequest(emptyList()).addOption("--load-info-json", saved.path)
                        } else {
                            baseRequest(listOf(url))
                        }
                    run(request.addOption("--downloader", "libaria2c.so"))
                } catch (e: YoutubeDL.CanceledException) {
                    throw e
                } catch (e: YoutubeDLException) {
                    // Saved media addresses expire and some servers refuse aria2c: read afresh, plain.
                    Log.w(TAG, "Fast download failed, trying the plain way", e)
                    run(baseRequest(listOf(url)))
                }
                directory
                    .listFiles()
                    .orEmpty()
                    .filter { it.isFile && !it.name.endsWith(".part") && !it.name.endsWith(".aria2") }
                    .maxByOrNull { it.length() }
                    ?: error("The download produced no file")
            }

        fun cancel(processId: String) {
            YoutubeDL.getInstance().destroyProcessById(processId)
        }

        /** Fetches the newest yt-dlp once a day; an old one stops working as sites change. */
        suspend fun updateIfStale() {
            if (System.currentTimeMillis() - updateMarker().lastModified() > DAY_MILLIS) update()
        }

        /**
         * Replaces yt-dlp with its latest release. The library's own updater gives up after a few
         * seconds and is rate limited by GitHub's API, so the file is fetched directly.
         */
        suspend fun update() {
            withContext(Dispatchers.IO) {
                prepare()
                updating.withLock {
                    val target = File(context.noBackupFilesDir, "${YoutubeDL.baseName}/${YoutubeDL.ytdlpDirName}/${YoutubeDL.ytdlpBin}")
                    val part = File(target.path + ".new")
                    val client =
                        OkHttpClient
                            .Builder()
                            .connectTimeout(30, TimeUnit.SECONDS)
                            .readTimeout(60, TimeUnit.SECONDS)
                            .build()
                    try {
                        client.newCall(Request.Builder().url(LATEST).build()).execute().use { response ->
                            if (!response.isSuccessful) throw IOException("GitHub answered ${response.code}")
                            part.outputStream().use { response.body.byteStream().copyTo(it) }
                        }
                        if (part.length() < SMALLEST_BINARY) throw IOException("The update was cut short")
                        if (!part.renameTo(target)) throw IOException("Could not replace the engine")
                        updateMarker().apply {
                            createNewFile()
                            setLastModified(System.currentTimeMillis())
                        }
                    } finally {
                        part.delete()
                    }
                }
            }
        }

        private fun updateMarker() = File(context.noBackupFilesDir, "yt-dlp.updated")

        private fun baseRequest(urls: List<String>) =
            YoutubeDLRequest(urls)
                .addOption("--no-playlist")
                .addOption("--no-warnings")
                .addOption("--socket-timeout", 20)

        private fun JsonObject.text(name: String): String? = (this[name] as? JsonPrimitive)?.contentOrNull

        private fun JsonObject.number(name: String): Int = (this[name] as? JsonPrimitive)?.intOrNull ?: 0

        private companion object {
            const val TAG = "LinkDownloadEngine"
            const val LATEST = "https://github.com/yt-dlp/yt-dlp/releases/latest/download/yt-dlp"
            const val DAY_MILLIS = 24 * 3_600_000L
            const val SMALLEST_BINARY = 1_000_000L
        }
    }
