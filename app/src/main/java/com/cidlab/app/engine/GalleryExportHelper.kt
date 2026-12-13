package com.cidlab.app.engine

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object GalleryExportHelper {
    private fun sanitizeTitle(displayTitle: String): String {
        val cleaned = displayTitle
            .trim()
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .trimStart('.', ' ')
        val base = cleaned.ifBlank { "CIDLab_${System.currentTimeMillis()}" }
        return if (base.endsWith(".mp4", ignoreCase = true)) base else "$base.mp4"
    }

    suspend fun saveVideoToGallery(
        context: Context,
        sourceFile: File,
        displayTitle: String
    ): Pair<Uri, String> = withContext(Dispatchers.IO) {
        val safeTitle = sanitizeTitle(displayTitle)
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, safeTitle)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/CIDLab")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("Could not create MediaStore entry")

        try {
            resolver.openOutputStream(uri)?.use { out ->
                sourceFile.inputStream().use { input -> input.copyTo(out) }
            } ?: error("Failed writing video to Movies/CIDLab")

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
            }
        } catch (err: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw err
        }
        uri to "Movies/CIDLab/$safeTitle"
    }
}
