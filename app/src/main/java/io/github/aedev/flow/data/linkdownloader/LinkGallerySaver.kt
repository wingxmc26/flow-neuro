package io.github.aedev.flow.data.linkdownloader

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.video.storage.DownloadNaming
import java.io.File
import java.io.IOException
import javax.inject.Inject

/** Moves a finished link download into Movies/Flow, where the gallery sees it. */
class LinkGallerySaver
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        fun save(file: File) {
            val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "video/mp4"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values =
                    ContentValues().apply {
                        put(MediaStore.Video.Media.DISPLAY_NAME, file.name)
                        put(MediaStore.Video.Media.MIME_TYPE, mime)
                        put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/" + FOLDER)
                        put(MediaStore.Video.Media.IS_PENDING, 1)
                    }
                val resolver = context.contentResolver
                val target =
                    resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                        ?: throw IOException("The gallery refused the file")
                try {
                    val output = resolver.openOutputStream(target) ?: throw IOException("No stream for $target")
                    output.use { sink -> file.inputStream().use { it.copyTo(sink) } }
                    resolver.update(target, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
                } catch (e: IOException) {
                    resolver.delete(target, null, null)
                    throw e
                }
            } else {
                @Suppress("DEPRECATION")
                val folder = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), FOLDER)
                folder.mkdirs()
                val target = File(folder, DownloadNaming.unique(file.name) { File(folder, it).exists() })
                file.copyTo(target)
                MediaScannerConnection.scanFile(context, arrayOf(target.absolutePath), arrayOf(mime), null)
            }
        }

        private companion object {
            const val FOLDER = "Flow"
        }
    }
