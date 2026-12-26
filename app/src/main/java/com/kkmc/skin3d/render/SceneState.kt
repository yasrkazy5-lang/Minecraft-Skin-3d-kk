package com.kkmc.skin3d.render

import com.kkmc.skin3d.mocap.AvatarPose
import com.kkmc.skin3d.skin.SkinModel

enum class BackgroundType { CAMERA, GREEN, TRANSPARENT, IMAGE, COLOR }

/** Background chosen for preview and export. */
data class BackgroundConfig(
    val type: BackgroundType = BackgroundType.CAMERA,
    /** Chroma key green (ARGB). */
    val greenColor: Int = 0xFF00B140.toInt(),
    /** Solid colour used by [BackgroundType.COLOR] and as fallback. */
    val solidColor: Int = 0xFF162833.toInt(),
    /** Content URI of the gallery image for [BackgroundType.IMAGE]. */
    val imageUri: String? = null,
)

enum class SceneMode { STUDIO, LIVE, EXPORT }

/**
 * Shared state between the UI / tracking thread and the GL render thread.
 * Poses are copied under [lock] so the renderer always gets a consistent snapshot.
 */
class SceneState {
    private val lock = Any()

    @Volatile var background = BackgroundConfig()
    @Volatile var mode = SceneMode.STUDIO
    @Volatile var skinModel = SkinModel.CLASSIC
    @Volatile var highQuality = true
    @Volatile var showGroundShadow = true
    @Volatile var eyeAnimation = true
    @Volatile var fingersEnabled = true
    @Volatile var shadowsOnAvatar = true
    @Volatile var lightIntensity = 1f
    @Volatile var orbitYawDeg = 28f
    @Volatile var orbitPitchDeg = -4f
    @Volatile var orbitAutoRotate = true
    @Volatile var zoom = 1f
    @Volatile var useLivePose = true
    /** Aspect of the upright camera image, used to crop the camera background correctly. */
    @Volatile var cameraAspect = 0.75f

    private val livePose = AvatarPose().also { it.reset() }
    private val manualPose = AvatarPose().also { it.reset() }

    fun setLivePose(pose: AvatarPose) = synchronized(lock) { livePose.copyFrom(pose) }

    fun setManualPose(pose: AvatarPose) = synchronized(lock) { manualPose.copyFrom(pose) }

    fun snapshotPose(out: AvatarPose) = synchronized(lock) {
        out.copyFrom(if (useLivePose) livePose else manualPose)
    }

    /** Copies the render-relevant settings (not the pose) into [other], used to configure an export renderer. */
    fun copySettingsTo(other: SceneState) {
        other.background = background
        other.mode = SceneMode.EXPORT
        other.skinModel = skinModel
        other.highQuality = highQuality
        other.showGroundShadow = showGroundShadow
        other.eyeAnimation = eyeAnimation
        other.fingersEnabled = fingersEnabled
        other.shadowsOnAvatar = shadowsOnAvatar
        other.lightIntensity = lightIntensity
        other.cameraAspect = cameraAspect
        other.useLivePose = useLivePose
    }
}
