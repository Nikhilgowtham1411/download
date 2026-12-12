package com.nikhil.grabit

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import java.io.File
import java.io.IOException
import java.io.OutputStream

data class Saved(val uri: Uri, val name: String, val mime: String)

/** Saves files into Movies/GrabIt, Pictures/GrabIt, Music/GrabIt or Download/GrabIt (visible in Gallery). */
object Saver {
    class Out(val uri: Uri, val os: OutputStream)

    private fun spec(mime: String): Pair<Uri, String> = when {
        mime.startsWith("video/") -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_MOVIES
        mime.startsWith("image/") -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_PICTURES
        mime.startsWith("audio/") -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_MUSIC
        else -> MediaStore.Downloads.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_DOWNLOADS
    }

    fun open(ctx: Context, name: String, mime: String): Out {
        val (base, dir) = spec(mime)
        val v = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$dir/GrabIt")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = ctx.contentResolver.insert(base, v) ?: throw IOException("Cannot create file")
        val os = ctx.contentResolver.openOutputStream(uri) ?: throw IOException("Cannot open file")
        return Out(uri, os)
    }

    fun finish(ctx: Context, uri: Uri) {
        val v = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
        ctx.contentResolver.update(uri, v, null, null)
    }

    fun saveFile(ctx: Context, f: File): Saved {
        val ext = f.extension.lowercase()
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: if (ext == "mkv") "video/x-matroska" else "application/octet-stream"
        val out = open(ctx, f.name, mime)
        out.os.use { os -> f.inputStream().use { it.copyTo(os) } }
        finish(ctx, out.uri)
        return Saved(out.uri, f.name, mime)
    }
}
