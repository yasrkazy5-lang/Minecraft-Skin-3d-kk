package com.kkmc.skin3d.data

import android.content.Context
import android.content.SharedPreferences
import com.kkmc.skin3d.render.BackgroundConfig
import com.kkmc.skin3d.render.BackgroundType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** All user settings (language, background, camera, export quality, performance). */
data class AppSettings(
    val language: String = "ar",
    val skinModelOverride: String = "auto", // auto | classic | slim
    val background: BackgroundConfig = BackgroundConfig(),
    val perfMode: String = "auto",          // auto | low | medium | high
    val previewFps: Int = 30,
    val videoResolution: String = "portrait_720p", // portrait_720p | portrait_1080p | square_720 | landscape_720p
    val videoFps: Int = 30,
    val videoBitrateMbps: Int = 0,          // 0 = automatic
    val photoWidth: Int = 1080,
    val photoHeight: Int = 1920,
    val fingers: Boolean = true,
    val eyeAnimation: Boolean = true,
    val groundShadow: Boolean = true,
    val avatarShadows: Boolean = true,
    val useFrontCamera: Boolean = true,
    val mirrorCamera: Boolean = true,
    val greenColor: Int = 0xFF00B140.toInt(),
    val solidColor: Int = 0xFF162833.toInt(),
    val bgImageUri: String? = null,
    val cameraId: String? = null,
    val animationsEnabled: Boolean = true,
)

class SettingsRepository(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings

    private fun load(): AppSettings {
        val d = AppSettings()
        val bgType = prefs.getString("bg_type", d.background.type.name) ?: d.background.type.name
        val bg = BackgroundConfig(
            type = runCatching { BackgroundType.valueOf(bgType) }.getOrDefault(BackgroundType.CAMERA),
            greenColor = prefs.getInt("green_color", d.greenColor),
            solidColor = prefs.getInt("solid_color", d.solidColor),
            imageUri = prefs.getString("bg_image_uri", null),
        )
        return AppSettings(
            language = prefs.getString("language", d.language) ?: d.language,
            skinModelOverride = prefs.getString("skin_model", d.skinModelOverride) ?: d.skinModelOverride,
            background = bg,
            perfMode = prefs.getString("perf_mode", d.perfMode) ?: d.perfMode,
            previewFps = prefs.getInt("preview_fps", d.previewFps),
            videoResolution = prefs.getString("video_res", d.videoResolution) ?: d.videoResolution,
            videoFps = prefs.getInt("video_fps", d.videoFps),
            videoBitrateMbps = prefs.getInt("video_bitrate", d.videoBitrateMbps),
            photoWidth = prefs.getInt("photo_w", d.photoWidth),
            photoHeight = prefs.getInt("photo_h", d.photoHeight),
            fingers = prefs.getBoolean("fingers", d.fingers),
            eyeAnimation = prefs.getBoolean("eye_anim", d.eyeAnimation),
            groundShadow = prefs.getBoolean("ground_shadow", d.groundShadow),
            avatarShadows = prefs.getBoolean("avatar_shadows", d.avatarShadows),
            useFrontCamera = prefs.getBoolean("front_camera", d.useFrontCamera),
            mirrorCamera = prefs.getBoolean("mirror_camera", d.mirrorCamera),
            greenColor = bg.greenColor,
            solidColor = bg.solidColor,
            bgImageUri = bg.imageUri,
            cameraId = prefs.getString("camera_id", null),
            animationsEnabled = prefs.getBoolean("animations", d.animationsEnabled),
        )
    }

    fun update(transform: (AppSettings) -> AppSettings) {
        val s = transform(_settings.value)
        _settings.value = s
        prefs.edit()
            .putString("language", s.language)
            .putString("skin_model", s.skinModelOverride)
            .putString("bg_type", s.background.type.name)
            .putInt("green_color", s.background.greenColor)
            .putInt("solid_color", s.background.solidColor)
            .putString("bg_image_uri", s.background.imageUri)
            .putString("perf_mode", s.perfMode)
            .putInt("preview_fps", s.previewFps)
            .putString("video_res", s.videoResolution)
            .putInt("video_fps", s.videoFps)
            .putInt("video_bitrate", s.videoBitrateMbps)
            .putInt("photo_w", s.photoWidth)
            .putInt("photo_h", s.photoHeight)
            .putBoolean("fingers", s.fingers)
            .putBoolean("eye_anim", s.eyeAnimation)
            .putBoolean("ground_shadow", s.groundShadow)
            .putBoolean("avatar_shadows", s.avatarShadows)
            .putBoolean("front_camera", s.useFrontCamera)
            .putBoolean("mirror_camera", s.mirrorCamera)
            .putString("camera_id", s.cameraId)
            .putBoolean("animations", s.animationsEnabled)
            .apply()
    }

    fun setBackground(bg: BackgroundConfig) = update { it.copy(background = bg, greenColor = bg.greenColor, solidColor = bg.solidColor, bgImageUri = bg.imageUri) }
    fun setLanguage(lang: String) = update { it.copy(language = lang) }
    fun setPerfMode(mode: String) = update { it.copy(perfMode = mode) }
    fun setVideoResolution(res: String) = update { it.copy(videoResolution = res) }
    fun setVideoFps(fps: Int) = update { it.copy(videoFps = fps) }
    fun setPreviewFps(fps: Int) = update { it.copy(previewFps = fps) }
    fun setSkinModelOverride(v: String) = update { it.copy(skinModelOverride = v) }
}
