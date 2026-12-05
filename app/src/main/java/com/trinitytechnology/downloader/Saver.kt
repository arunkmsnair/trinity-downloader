package com.trinitytechnology.downloader

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException

data class Saved(val uri: Uri, val name: String, val mime: String)

/** Moves a finished file into the phone's  Download/Trinity Downloader  folder. */
object Saver {
    const val FOLDER = "Trinity Downloader"

    fun save(ctx: Context, file: File): Saved {
        val name = file.name
        val mime = mimeOf(name)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveMediaStore(ctx, file, name, mime)
        } else {
            saveLegacy(ctx, file, name, mime)
        }
    }

    private fun saveMediaStore(ctx: Context, file: File, name: String, mime: String): Saved {
        val resolver = ctx.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + FOLDER)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = resolver.insert(collection, values) ?: throw IOException("Could not create file in Downloads")
        try {
            val out = resolver.openOutputStream(uri) ?: throw IOException("Could not write file")
            out.use { o -> file.inputStream().use { it.copyTo(o) } }
            val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        file.delete()
        return Saved(uri, name, mime)
    }

    @Suppress("DEPRECATION")
    private fun saveLegacy(ctx: Context, file: File, name: String, mime: String): Saved {
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), FOLDER)
        if (!dir.exists() && !dir.mkdirs()) throw IOException("Storage permission needed")
        val base = name.substringBeforeLast('.')
        val ext = name.substringAfterLast('.', "")
        var dest = File(dir, name)
        var i = 1
        while (dest.exists()) {
            dest = File(dir, "$base ($i).$ext")
            i++
        }
        file.copyTo(dest)
        file.delete()
        MediaScannerConnection.scanFile(ctx, arrayOf(dest.absolutePath), arrayOf(mime), null)
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", dest)
        return Saved(uri, dest.name, mime)
    }
}
