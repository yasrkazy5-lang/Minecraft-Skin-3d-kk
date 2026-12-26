package com.kkmc.skin3d.capture

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.FileOutputStream

/** Saves exported photos and videos into the phone gallery (Pictures / Movies). */
object MediaStoreSaver {
    const val ALBUM = "Minecraft Skin 3D KK"
    const val MIME_PNG = "image/png"
    const val MIME_MP4 = "video/mp4"

    data class Saved(val uri: Uri, val displayName: String)

    /** Saves a PNG. The alpha channel of [bitmap] is kept (transparent background stays transparent). */
    fun saveImage(context: Context, bitmap: android.graphics.Bitmap, baseName: String, appFolder: File): Saved? {
        val name = "$baseName.png"
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, name)
                    put(MediaStore.Images.Media.MIME_TYPE, MIME_PNG)
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$ALBUM")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
                resolver.openOutputStream(uri)?.use { out ->
                    bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
                } ?: return null
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                Saved(uri, name)
            } else {
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), ALBUM)
                if (!dir.exists()) dir.mkdirs()
                val file = File(dir, name)
                FileOutputStream(file).use { out -> bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out) }
                MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf(MIME_PNG), null)
                Saved(Uri.fromFile(file), name)
            }
        } catch (t: Throwable) {
            null
        }
    }

    /** Copies a finished MP4 into the gallery. */
    fun saveVideo(context: Context, source: File, baseName: String): Saved? {
        val name = "$baseName.mp4"
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, name)
                    put(MediaStore.Video.Media.MIME_TYPE, MIME_MP4)
                    put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/$ALBUM")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return null
                resolver.openOutputStream(uri)?.use { out ->
                    source.inputStream().use { input -> input.copyTo(out) }
                } ?: return null
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                Saved(uri, name)
            } else {
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), ALBUM)
                if (!dir.exists()) dir.mkdirs()
                val file = File(dir, name)
                source.inputStream().use { input -> file.outputStream().use { out -> input.copyTo(out) } }
                MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf(MIME_MP4), null)
                Saved(Uri.fromFile(file), name)
            }
        } catch (t: Throwable) {
            null
        }
    }
}
