package io.github.aedev.flow.data.video.storage

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.local.dao.DownloadDao
import io.github.aedev.flow.data.local.entity.DownloadItemStatus
import io.github.aedev.flow.data.video.autoshorts.AutoShortsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** Copies a downloaded Short into Movies/Flow, where the gallery sees it. The in-app copy stays. */
@Singleton
class ShortsGalleryExporter
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val downloadDao: DownloadDao,
        private val store: AutoShortsStore,
    ) {
        /** Copies now when the file is here, or returns null after noting it for when the download finishes. */
        suspend fun exportOrQueue(videoId: String): Boolean? {
            val row = downloadDao.getDownloadWithItems(videoId)
            if (row?.overallStatus == DownloadItemStatus.COMPLETED) return export(videoId)
            store.update { it.copy(galleryPending = it.galleryPending + videoId) }
            return null
        }

        suspend fun exportIfRequested(videoId: String) {
            if (videoId !in store.read().galleryPending) return
            if (export(videoId)) store.update { it.copy(galleryPending = it.galleryPending - videoId) }
        }

        private suspend fun export(videoId: String): Boolean =
            withContext(Dispatchers.IO) {
                val row = downloadDao.getDownloadWithItems(videoId) ?: return@withContext false
                val path = row.primaryFilePath ?: return@withContext false
                val name = DownloadNaming.fileName(row.download.title, videoId, "mp4", null, null)
                try {
                    val source =
                        if (DownloadFiles.isDocument(path)) {
                            context.contentResolver.openInputStream(Uri.parse(path))
                        } else {
                            File(path).inputStream()
                        } ?: return@withContext false
                    source.use { input ->
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            val values =
                                ContentValues().apply {
                                    put(MediaStore.Video.Media.DISPLAY_NAME, name)
                                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                                    put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/" + FOLDER)
                                    put(MediaStore.Video.Media.IS_PENDING, 1)
                                }
                            val resolver = context.contentResolver
                            val target =
                                resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                                    ?: return@withContext false
                            try {
                                val output = resolver.openOutputStream(target) ?: throw IOException("No stream for $target")
                                output.use { input.copyTo(it) }
                                resolver.update(target, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
                            } catch (e: IOException) {
                                resolver.delete(target, null, null)
                                throw e
                            }
                        } else {
                            @Suppress("DEPRECATION")
                            val folder = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), FOLDER)
                            folder.mkdirs()
                            val target = File(folder, DownloadNaming.unique(name) { File(folder, it).exists() })
                            target.outputStream().use { input.copyTo(it) }
                            MediaScannerConnection.scanFile(context, arrayOf(target.absolutePath), arrayOf("video/mp4"), null)
                        }
                    }
                    true
                } catch (e: IOException) {
                    Log.w(TAG, "Could not save $videoId to the gallery", e)
                    false
                } catch (e: SecurityException) {
                    Log.w(TAG, "No permission to save $videoId to the gallery", e)
                    false
                }
            }

        private companion object {
            const val TAG = "ShortsGalleryExporter"
            const val FOLDER = "Flow"
        }
    }
