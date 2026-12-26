package com.kkmc.skin3d.mocap

/**
 * One tracked landmark in "model space":
 * x: 0..1 left→right of the (mirrored) preview, y: 0..1 top→bottom, z: positive = towards the camera.
 */
data class Lm(val x: Float, val y: Float, val z: Float, val vis: Float = 1f)

/** One detected hand (21 MediaPipe landmarks, model space). */
class HandFrame(val landmarks: List<Lm>)

/** Face observation: blendshape scores (eyeLook*, eyeBlink*) and 468 landmarks when available. */
class FaceFrame(
    val blendshapes: Map<String, Float>,
    val landmarks: List<Lm> = emptyList(),
)

/** Raw output of the tracking pipeline for a single camera frame. */
class MotionSample(
    val timestampMs: Long,
    val pose: List<Lm>?,
    val hands: List<HandFrame> = emptyList(),
    val face: FaceFrame? = null,
)

/**
 * Pose of the avatar that the renderer consumes. Angles are radians and follow the
 * renderer convention: joint matrix = Rx(pitch) * Rz(roll) * Ry(yaw).
 * Rest pose: character stands upright facing +Z, arms hanging down.
 */
class HandPose(
    /** 5 fingers (thumb, index, middle, ring, pinky) x 3 joints, each 0 (straight) .. 1 (fully curled). */
    var fingers: FloatArray = FloatArray(15),
    var spread: Float = 0f,
) {
    fun copyFrom(o: HandPose) {
        System.arraycopy(o.fingers, 0, fingers, 0, 15)
        spread = o.spread
    }

    fun snapshot(): HandPose = HandPose(fingers.copyOf(), spread)
    fun reset() {
        fingers.fill(0.08f)
        spread = 0f
    }
}

class AvatarPose {
    // Whole body (driven by the torso orientation and hip position)
    var rootYaw = 0f
    var rootPitch = 0f
    var rootRoll = 0f
    var rootOffsetX = 0f
    var rootOffsetY = 0f
    var rootOffsetZ = 0f

    // Head (relative to root)
    var headYaw = 0f
    var headPitch = 0f
    var headRoll = 0f

    // Left arm (model +X side = screen right)
    var lShoulderPitch = 0f
    var lShoulderRoll = 0f
    var lShoulderYaw = 0f
    var lElbowPitch = 0f
    var lWristPitch = 0f
    var lWristYaw = 0f

    // Right arm (model -X side = screen left)
    var rShoulderPitch = 0f
    var rShoulderRoll = 0f
    var rShoulderYaw = 0f
    var rElbowPitch = 0f
    var rWristPitch = 0f
    var rWristYaw = 0f

    // Legs
    var lHipPitch = 0f
    var lHipRoll = 0f
    var lHipYaw = 0f
    var lKneePitch = 0f
    var lAnklePitch = 0f
    var rHipPitch = 0f
    var rHipRoll = 0f
    var rHipYaw = 0f
    var rKneePitch = 0f
    var rAnklePitch = 0f

    // Face
    var lookX = 0f   // -1 (screen left) .. 1 (screen right)
    var lookY = 0f   // -1 (down) .. 1 (up)
    var blinkL = 0f  // 0 open .. 1 closed
    var blinkR = 0f

    // Extras
    var crouch = 0f
    var activity = 0f // 0 standing .. 1 running (used by the HUD and the gait animation)
    var leftHand = HandPose()
    var rightHand = HandPose()

    fun copyFrom(o: AvatarPose) {
        rootYaw = o.rootYaw; rootPitch = o.rootPitch; rootRoll = o.rootRoll
        rootOffsetX = o.rootOffsetX; rootOffsetY = o.rootOffsetY; rootOffsetZ = o.rootOffsetZ
        headYaw = o.headYaw; headPitch = o.headPitch; headRoll = o.headRoll
        lShoulderPitch = o.lShoulderPitch; lShoulderRoll = o.lShoulderRoll; lShoulderYaw = o.lShoulderYaw
        lElbowPitch = o.lElbowPitch; lWristPitch = o.lWristPitch; lWristYaw = o.lWristYaw
        rShoulderPitch = o.rShoulderPitch; rShoulderRoll = o.rShoulderRoll; rShoulderYaw = o.rShoulderYaw
        rElbowPitch = o.rElbowPitch; rWristPitch = o.rWristPitch; rWristYaw = o.rWristYaw
        lHipPitch = o.lHipPitch; lHipRoll = o.lHipRoll; lHipYaw = o.lHipYaw
        lKneePitch = o.lKneePitch; lAnklePitch = o.lAnklePitch
        rHipPitch = o.rHipPitch; rHipRoll = o.rHipRoll; rHipYaw = o.rHipYaw
        rKneePitch = o.rKneePitch; rAnklePitch = o.rAnklePitch
        lookX = o.lookX; lookY = o.lookY; blinkL = o.blinkL; blinkR = o.blinkR
        crouch = o.crouch; activity = o.activity
        leftHand.copyFrom(o.leftHand); rightHand.copyFrom(o.rightHand)
    }

    fun snapshot(): AvatarPose = AvatarPose().also { it.copyFrom(this) }

    fun reset() {
        rootYaw = 0f; rootPitch = 0f; rootRoll = 0f
        rootOffsetX = 0f; rootOffsetY = 0f; rootOffsetZ = 0f
        headYaw = 0f; headPitch = 0f; headRoll = 0f
        lShoulderPitch = 0f; lShoulderRoll = 0.06f; lShoulderYaw = 0f; lElbowPitch = -0.06f; lWristPitch = 0f; lWristYaw = 0f
        rShoulderPitch = 0f; rShoulderRoll = -0.06f; rShoulderYaw = 0f; rElbowPitch = -0.06f; rWristPitch = 0f; rWristYaw = 0f
        lHipPitch = 0f; lHipRoll = 0f; lHipYaw = 0f; lKneePitch = 0f; lAnklePitch = 0f
        rHipPitch = 0f; rHipRoll = 0f; rHipYaw = 0f; rKneePitch = 0f; rAnklePitch = 0f
        lookX = 0f; lookY = 0f; blinkL = 0f; blinkR = 0f
        crouch = 0f; activity = 0f
        leftHand.reset(); rightHand.reset()
    }
}

/** Visibility / quality report used by the HUD. */
data class TrackingStatus(
    val poseVisible: Boolean = false,
    val faceVisible: Boolean = false,
    val leftHandVisible: Boolean = false,
    val rightHandVisible: Boolean = false,
    val fingersVisible: Boolean = false,
    val estimated: Boolean = false,
    val fps: Float = 0f,
    val latencyMs: Float = 0f,
    val status: String = "idle",
) {
    companion object {
        const val IDLE = "idle"
        const val TRACKING = "tracking"
        const val PARTIAL = "partial"
        const val LOST = "lost"
        const val CAMERA_ERROR = "camera_error"
    }
}
