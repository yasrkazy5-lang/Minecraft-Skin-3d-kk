package com.kkmc.skin3d.data

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.kkmc.skin3d.capture.MediaStoreSaver

/** Reads the photos and videos this app saved to the phone gallery. */
class GalleryRepository(private val context: Context) {
    data class GalleryItem(
        val uri: Uri,
        val name: String,
        val isVideo: Boolean,
        val dateAdded: Long,
        val sizeBytes: Long,
        val durationMs: Long = 0,
    )

    fun query(): List<GalleryItem> {
        val out = ArrayList<GalleryItem>()
        try {
            val relPath = "${MediaStoreSaver.ALBUM}/"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                queryCol(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, false, out, relPath)
                queryCol(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, out, relPath)
            } else {
                val picDir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_PICTURES).absolutePath + "/" + MediaStoreSaver.ALBUM + "/"
                val movDir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_MOVIES).absolutePath + "/" + MediaStoreSaver.ALBUM + "/"
                queryColOld(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, false, out, picDir)
                queryColOld(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, out, movDir)
            }
        } catch (_: Throwable) {
        }
        out.sortByDescending { it.dateAdded }
        return out
    }

    private fun queryCol(base: Uri, isVideo: Boolean, out: MutableList<GalleryItem>, relPath: String) {
        val projection = arrayOf(
            MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.DATE_ADDED, MediaStore.MediaColumns.SIZE,
        )
        val selection = if (isVideo) "${MediaStore.Video.Media.RELATIVE_PATH} LIKE ?" else "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?"
        val args = arrayOf("%$relPath%")
        context.contentResolver.query(base, projection, selection, args, "${MediaStore.MediaColumns.DATE_ADDED} DESC")?.use { c ->
            val idCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val nameCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val dateCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)
            val sizeCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
            while (c.moveToNext()) {
                val id = c.getLong(idCol)
                val uri = ContentUris.withAppendedId(base, id)
                out.add(GalleryItem(uri, c.getString(nameCol) ?: "", isVideo, c.getLong(dateCol), c.getLong(sizeCol)))
            }
        }
    }

    private fun queryColOld(base: Uri, isVideo: Boolean, out: MutableList<GalleryItem>, dirPath: String) {
        val projection = arrayOf(
            MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.DATE_ADDED, MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATA,
        )
        context.contentResolver.query(base, projection, null, null, "${MediaStore.MediaColumns.DATE_ADDED} DESC")?.use { c ->
            val idCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val nameCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val dateCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)
            val sizeCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
            val dataCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATA)
            while (c.moveToNext()) {
                val data = c.getString(dataCol) ?: continue
                if (!data.startsWith(dirPath)) continue
                out.add(GalleryItem(ContentUris.withAppendedId(base, c.getLong(idCol)), c.getString(nameCol) ?: "", isVideo, c.getLong(dateCol), c.getLong(sizeCol)))
            }
        }
    }

    fun thumbnail(item: GalleryItem, sizePx: Int): Bitmap? {
        return try {
            if (item.isVideo && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                context.contentResolver.loadThumbnail(item.uri, android.util.Size(sizePx, sizePx), null)
            } else if (item.isVideo) {
                MediaStore.Video.Thumbnails.getThumbnail(
                    context.contentResolver, ContentUris.parseId(item.uri), MediaStore.Video.Thumbnails.MINI_KIND, null)
            } else {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(item.uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                var sample = 1
                while (opts.outWidth / (sample * 2) >= sizePx && opts.outHeight / (sample * 2) >= sizePx) sample *= 2
                val o2 = BitmapFactory.Options().apply { inSampleSize = sample }
                context.contentResolver.openInputStream(item.uri)?.use { BitmapFactory.decodeStream(it, null, o2) }
            }
        } catch (t: Throwable) {
            null
        }
    }

    fun delete(item: GalleryItem): Boolean {
        return try {
            context.contentResolver.delete(item.uri, null, null) > 0
        } catch (t: Throwable) {
            false
        }
    }
}
