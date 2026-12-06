package com.codereel.app.platform

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileInputStream

/**
 * Saves exported MP4 videos to Android Gallery (`Movies/HypeFrame`) via MediaStore
 * and shares files via Android FileProvider, matching PerangkatVideoPlugin.
 */
object GallerySaver {
    fun saveVideoToGallery(context: Context, sourcePath: String, displayName: String): Result<String> {
        val src = File(sourcePath)
        if (!src.exists()) {
            return Result.failure(IllegalArgumentException("Berkas video tidak ditemukan: $sourcePath"))
        }
        val safeName = if (displayName.endsWith(".mp4", ignoreCase = true)) displayName else "$displayName.mp4"

        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, safeName)
                    put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/CodeReel")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                    ?: error("Galeri menolak berkas baru")
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(src).use { inp -> inp.copyTo(out) }
                } ?: error("Galeri tidak bisa ditulis")
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                uri.toString()
            } else {
                @Suppress("DEPRECATION")
                val moviesDir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                    "CodeReel"
                ).apply { mkdirs() }
                val dest = File(moviesDir, safeName)
                src.copyTo(dest, overwrite = true)
                dest.absolutePath
            }
        }
    }

    fun shareVideo(context: Context, sourcePath: String, title: String) {
        val file = File(sourcePath)
        if (!file.exists()) return
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Bagikan video CodeReel"))
    }
}
