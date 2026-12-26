package com.kkmc.skin3d.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.kkmc.skin3d.Skin3dApp
import com.kkmc.skin3d.data.AppSettings
import com.kkmc.skin3d.perf.EffectiveProfile
import com.kkmc.skin3d.render.AvatarSurfaceView
import com.kkmc.skin3d.render.BackgroundConfig
import com.kkmc.skin3d.render.BackgroundType
import com.kkmc.skin3d.render.SceneMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/** Helpers shared by the screens that host a 3D preview. */
object SceneBinding {

    fun decodeScaledFile(path: String, maxDim: Int): Bitmap? {
        return try {
            val file = File(path)
            if (!file.exists()) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= maxDim || bounds.outHeight / (sample * 2) >= maxDim) sample *= 2
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeFile(path, opts)
        } catch (t: Throwable) {
            null
        }
    }

    /** Copies a picked gallery image into app storage (scaled to at most 1920 px) and returns the file path. */
    fun importBackgroundImage(context: Context, uri: Uri): String? {
        return try {
            val resolver = context.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= 1920 || bounds.outHeight / (sample * 2) >= 1920) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 }
            val bmp = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
            val dir = File(context.filesDir, "backgrounds").apply { mkdirs() }
            val file = File(dir, "bg_${System.currentTimeMillis()}.png")
            FileOutputStream(file).use { out -> bmp.compress(Bitmap.CompressFormat.PNG, 92, out) }
            bmp.recycle()
            // remove older background copies to save space
            dir.listFiles()?.forEach { if (it.name != file.name) it.delete() }
            file.absolutePath
        } catch (t: Throwable) {
            null
        }
    }

    fun videoSize(res: String, settings: AppSettings): Pair<Int, Int> = when (res) {
        "portrait_1080p" -> 1080 to 1920
        "square_720" -> 720 to 720
        "landscape_720p" -> 1280 to 720
        "portrait_720p" -> 720 to 1280
        else -> 720 to 1280
    }

    fun photoSize(settings: AppSettings): Pair<Int, Int> = settings.photoWidth to settings.photoHeight
}

/** Loads the selected gallery background as a Bitmap (null when not an image background). */
@Composable
fun rememberBackgroundBitmap(path: String?): Bitmap? {
    var bmp by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(path) {
        bmp = if (path.isNullOrEmpty()) null else withContext(Dispatchers.IO) { SceneBinding.decodeScaledFile(path, 1600) }
    }
    return bmp
}

/**
 * Wires app settings, the current skin and the background into an [AvatarSurfaceView] scene.
 * Call from every screen that shows the 3D avatar.
 */
@Composable
fun BindScene(
    view: AvatarSurfaceView,
    app: Skin3dApp,
    settings: AppSettings,
    profile: EffectiveProfile,
    mode: SceneMode,
    bgBitmap: Bitmap?,
) {
    val skin by app.skins.current.collectAsStateSafe()
    val bg = settings.background

    LaunchedEffect(skin?.key, skin?.model) {
        val s = skin ?: return@LaunchedEffect
        view.scene.skinModel = s.model
        if (mode != SceneMode.LIVE) {
            view.targetFps = settings.previewFps.coerceIn(15, 60)
        }
        view.setSkin(s.bitmap, s.model)
    }
    LaunchedEffect(mode) {
        view.scene.mode = mode
        view.scene.useLivePose = mode == SceneMode.LIVE
    }
    LaunchedEffect(bg) {
        view.scene.background = bg
    }
    LaunchedEffect(bg.type, bg.imageUri, bgBitmap) {
        if (bg.type == BackgroundType.IMAGE && bgBitmap != null) view.setBackgroundImage(bg.imageUri, bgBitmap)
        else view.setBackgroundImage(null, null)
    }
    LaunchedEffect(settings.fingers, settings.eyeAnimation, settings.groundShadow, settings.avatarShadows, profile) {
        view.scene.fingersEnabled = profile.fingers && settings.fingers
        view.scene.eyeAnimation = settings.eyeAnimation
        view.scene.showGroundShadow = profile.shadows && settings.groundShadow
        view.scene.shadowsOnAvatar = profile.shadows && settings.avatarShadows
        view.scene.highQuality = profile.highQuality
        if (mode != SceneMode.LIVE) {
            view.targetFps = profile.previewFps.coerceIn(15, 60)
        }
    }
}

/** Small helper so screens do not need to import collectAsState everywhere. */
@Composable
fun <T> kotlinx.coroutines.flow.StateFlow<T>.collectAsStateSafe(): androidx.compose.runtime.State<T> =
    this.collectAsState()
