package com.kkmc.skin3d.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import android.provider.OpenableColumns
import com.kkmc.skin3d.skin.SkinFormat
import com.kkmc.skin3d.skin.SkinLayout
import com.kkmc.skin3d.skin.SkinModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.io.FileOutputStream

/**
 * Loads, validates and stores Minecraft skins.
 *  - Accepts 64x64 (modern, classic & slim) and 64x32 (legacy) PNG files.
 *  - Legacy skins are converted to the 64x64 layout (limbs mirrored into their proper slots).
 *  - Slim (Alex) vs classic (Steve) is detected from the arm strip or taken from the user override.
 */
class SkinRepository(private val context: Context) {
    data class LoadedSkin(
        val key: String,
        val name: String,
        val bitmap: Bitmap,
        val model: SkinModel,
        val format: SkinFormat,
        val slimDetected: Boolean,
    )

    data class SkinEntry(val key: String, val name: String, val bitmap: Bitmap, val builtin: Boolean)

    data class ImportResult(val ok: Boolean, val error: String? = null, val key: String? = null)

    private val prefs = context.getSharedPreferences("skins", Context.MODE_PRIVATE)
    private val dir = File(context.filesDir, "skins").apply { mkdirs() }

    private val _current = MutableStateFlow<LoadedSkin?>(null)
    val current: StateFlow<LoadedSkin?> = _current
    private val _library = MutableStateFlow<List<SkinEntry>>(emptyList())
    val library: StateFlow<List<SkinEntry>> = _library

    private var override = "auto"

    companion object {
        val BUILTINS = listOf(
            Triple("default_steve", "Steve", "skins/default_steve.png"),
            Triple("default_alex", "Alex (Slim)", "skins/default_alex.png"),
            Triple("legacy_classic", "Classic 64x32", "skins/legacy_classic.png"),
        )
    }

    fun initialize(override: String) {
        this.override = override
        reloadLibrary()
        val savedKey = prefs.getString("current_key", null)
        val key = if (savedKey != null && findEntry(savedKey) != null) savedKey else "default_steve"
        select(key)
    }

    fun setOverride(value: String) {
        override = value
        _current.value?.let { cur ->
            val model = resolveModel(cur.slimDetected, override)
            if (model != cur.model) _current.value = cur.copy(model = model)
        }
    }

    fun resolveModel(detectedClassic: Boolean, override: String): SkinModel = when (override) {
        "classic" -> SkinModel.CLASSIC
        "slim" -> SkinModel.SLIM
        else -> if (detectedClassic) SkinModel.CLASSIC else SkinModel.SLIM
    }

    private fun reloadLibrary() {
        val list = ArrayList<SkinEntry>()
        for ((key, name, path) in BUILTINS) {
            val bmp = loadAssetSkin(path) ?: continue
            list.add(SkinEntry(key, name, bmp, true))
        }
        val customKeys = prefs.getStringSet("custom_keys", emptySet())?.sorted().orEmpty()
        for (key in customKeys) {
            val file = File(dir, key)
            if (!file.exists()) continue
            val bmp = decodeAndValidate(file.readBytes())?.first ?: continue
            val name = prefs.getString("name_$key", key) ?: key
            list.add(SkinEntry(key, name, bmp, false))
        }
        _library.value = list
    }

    private fun findEntry(key: String): SkinEntry? {
        _library.value.firstOrNull { it.key == key }?.let { return it }
        if (_library.value.isEmpty()) reloadLibrary()
        return _library.value.firstOrNull { it.key == key }
    }

    private fun loadAssetSkin(path: String): Bitmap? {
        return try {
            val bytes = context.assets.open(path).use { it.readBytes() }
            decodeAndValidate(bytes)?.first
        } catch (t: Throwable) {
            null
        }
    }

    fun select(key: String) {
        val entry = findEntry(key) ?: return
        val detectedClassic = if (entry.builtin) {
            key != "default_alex"
        } else {
            !SkinLayout.detectSlim { x, y -> Color.alpha(entry.bitmap.getPixel(x, y)) }
        }
        val format = if (entry.builtin && key == "legacy_classic") SkinFormat.LEGACY_64x32 else SkinFormat.MODERN_64x64
        val model = resolveModel(detectedClassic, override)
        _current.value = LoadedSkin(entry.key, entry.name, entry.bitmap, model, format, slimDetected = !detectedClassic)
        prefs.edit().putString("current_key", key).apply()
    }

    /** Imports a PNG picked from the gallery / file manager. The image is copied into app storage. */
    fun importFromUri(uri: Uri): ImportResult {
        return try {
            val resolver = context.contentResolver
            val bytes = resolver.openInputStream(uri)?.use { input ->
                // Read at most ~4 MB: a 64x64 skin is only a few KB.
                val buf = ByteArray(4 * 1024 * 1024)
                var total = 0
                while (total < buf.size) {
                    val n = input.read(buf, total, buf.size - total)
                    if (n <= 0) break
                    total += n
                }
                buf.copyOf(total)
            } ?: return ImportResult(false, "empty")
            val decoded = decodeAndValidate(bytes) ?: return ImportResult(false, "invalid")
            val key = "skin_${System.currentTimeMillis()}.png"
            val outFile = File(dir, key)
            // Re-encode as PNG so the stored copy is always a clean 64x64 PNG (with overlays kept).
            FileOutputStream(outFile).use { decoded.first.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val displayName = queryDisplayName(uri) ?: "My Skin"
            val keys = prefs.getStringSet("custom_keys", emptySet())?.toMutableSet() ?: mutableSetOf()
            keys.add(key)
            prefs.edit().putStringSet("custom_keys", keys).putString("name_$key", displayName).apply()
            reloadLibrary()
            select(key)
            ImportResult(true, null, key)
        } catch (t: Throwable) {
            ImportResult(false, t.message ?: "error")
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (t: Throwable) {
            null
        }
    }

    /**
     * Validates PNG bytes and returns a 64x64 ARGB_8888 bitmap plus the original format, or null.
     * Legacy 64x32 skins are expanded to the 64x64 layout so the renderer only handles one layout.
     */
    fun decodeAndValidate(bytes: ByteArray): Pair<Bitmap, SkinFormat>? {
        val size = SkinLayout.readPngSize(bytes) ?: return null
        val format = SkinLayout.formatForSize(size.first, size.second) ?: return null
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inScaled = false
        }
        val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        if (raw.width != size.first || raw.height != size.second) return null
        val argb = if (raw.config == Bitmap.Config.ARGB_8888) raw else raw.copy(Bitmap.Config.ARGB_8888, false)
        return if (format == SkinFormat.LEGACY_64x32) {
            convertLegacy(argb) to format
        } else {
            argb to format
        }
    }

    /** Expands a 64x32 legacy skin into the standard 64x64 layout. */
    fun convertLegacy(src: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint().apply { isFilterBitmap = false; isAntiAlias = false }
        // head + hat overlay (top half, rows 0..32) are identical in both layouts
        canvas.drawBitmap(src, 0f, 0f, paint)
        // right arm (40,16,16x16) mirrored -> left arm base (32,48)
        pasteMirrored(canvas, src, 40, 16, 16, 16, 32, 48, 16, 16, paint)
        // right leg (0,16,16x16) mirrored -> left leg base (16,48)
        pasteMirrored(canvas, src, 0, 16, 16, 16, 16, 48, 16, 16, paint)
        return out
    }

    private fun pasteMirrored(canvas: Canvas, src: Bitmap, sx: Int, sy: Int, sw: Int, sh: Int,
                              dx: Int, dy: Int, dw: Int, dh: Int, paint: Paint) {
        if (sx + sw > src.width || sy + sh > src.height) return
        val matrix = Matrix()
        matrix.setScale(-1f, 1f)
        val region = Bitmap.createBitmap(src, sx, sy, sw, sh, matrix, false)
        val dest = android.graphics.RectF(dx.toFloat(), dy.toFloat(), (dx + dw).toFloat(), (dy + dh).toFloat())
        canvas.drawBitmap(region, null, dest, paint)
        region.recycle()
    }
}
