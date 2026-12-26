package com.kkmc.skin3d.perf

import android.app.ActivityManager
import android.content.Context
import com.kkmc.skin3d.data.AppSettings

enum class Tier { LOW, MEDIUM, HIGH }

data class DeviceProfile(
    val tier: Tier,
    val cores: Int,
    val ramMb: Int,
    val memoryClassMb: Int,
    val glEsVersion: String,
    val lowRamDevice: Boolean,
)

/** Resolved runtime configuration derived from the device tier and the user's performance mode. */
data class EffectiveProfile(
    val tier: Tier,
    val analysisWidth: Int,
    val analysisHeight: Int,
    val previewFps: Int,
    val highQuality: Boolean,
    val fingers: Boolean,
    val handsEnabled: Boolean,
    val faceEnabled: Boolean,
    val poseModelAsset: String,
    val shadows: Boolean,
) {
    val tierLabel: String get() = tier.name.lowercase()
}

/**
 * Adaptive performance: detects the device capabilities once and derives camera analysis size,
 * landmarker complexity, renderer quality and frame rates. Users can override the tier.
 */
object PerformanceManager {

    fun detect(context: Context): DeviceProfile {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val cores = Runtime.getRuntime().availableProcessors()
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        val ramMb = (mi.totalMem / (1024 * 1024)).toInt()
        val lowRam = am.isLowRamDevice
        val gl = try {
            am.deviceConfigurationInfo.glEsVersion ?: "2.0"
        } catch (t: Throwable) {
            "2.0"
        }
        val glMajor = gl.substringBefore('.').toIntOrNull() ?: 2
        var score = 0
        if (cores >= 8) score += 2 else if (cores >= 6) score += 1
        if (ramMb >= 6000) score += 2 else if (ramMb >= 3500) score += 1
        if (glMajor >= 3) score += 1
        if (lowRam) score -= 2
        val tier = when {
            score >= 5 -> Tier.HIGH
            score >= 2 -> Tier.MEDIUM
            else -> Tier.LOW
        }
        return DeviceProfile(tier, cores, ramMb, am.memoryClass, gl, lowRam)
    }

    fun effective(device: DeviceProfile, settings: AppSettings): EffectiveProfile {
        val tier = when (settings.perfMode) {
            "low" -> Tier.LOW
            "medium" -> Tier.MEDIUM
            "high" -> Tier.HIGH
            else -> device.tier
        }
        return when (tier) {
            Tier.LOW -> EffectiveProfile(
                tier = tier,
                analysisWidth = 256, analysisHeight = 192,
                previewFps = minOf(settings.previewFps, 24),
                highQuality = false,
                fingers = false, handsEnabled = false, faceEnabled = true,
                poseModelAsset = "models/pose_landmarker_lite.task",
                shadows = false,
            )
            Tier.MEDIUM -> EffectiveProfile(
                tier = tier,
                analysisWidth = 384, analysisHeight = 288,
                previewFps = minOf(settings.previewFps, 30),
                highQuality = true,
                fingers = settings.fingers, handsEnabled = settings.fingers, faceEnabled = true,
                poseModelAsset = "models/pose_landmarker_full.task",
                shadows = settings.avatarShadows,
            )
            Tier.HIGH -> EffectiveProfile(
                tier = tier,
                analysisWidth = 480, analysisHeight = 360,
                previewFps = settings.previewFps,
                highQuality = true,
                fingers = settings.fingers, handsEnabled = settings.fingers, faceEnabled = true,
                poseModelAsset = "models/pose_landmarker_full.task",
                shadows = settings.avatarShadows,
            )
        }
    }

    /** Camera analysis size, respecting the analysis stride used by CameraX (width >= height in sensor orientation). */
    fun analysisResolution(p: EffectiveProfile): android.util.Size =
        android.util.Size(p.analysisWidth.coerceAtLeast(256), p.analysisHeight.coerceAtLeast(192))
}
