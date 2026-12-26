package com.kkmc.skin3d.mocap

import android.content.Context
import android.graphics.Bitmap
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import com.kkmc.skin3d.perf.EffectiveProfile

/**
 * MediaPipe Tasks wrapper: pose (33 landmarks), hands (21 landmarks each, up to 2) and
 * face blendshapes for eye look / blink. Runs in VIDEO mode on upright frames.
 * Output landmarks are converted to model space (mirrored preview coordinates when [mirrored]).
 */
class MotionTracker(
    context: Context,
    profile: EffectiveProfile,
    private val mirrored: Boolean,
) {
    private var poseLandmarker: PoseLandmarker? = null
    private var handLandmarker: HandLandmarker? = null
    private var faceLandmarker: FaceLandmarker? = null
    private var lastPoseTs = 0L
    private var lastHandTs = 0L
    private var lastFaceTs = 0L
    var poseLoaded = false; private set
    var handsLoaded = false; private set
    var faceLoaded = false; private set
    var initError: String? = null; private set

    init {
        try {
            poseLandmarker = createPose(context, profile.poseModelAsset)
            poseLoaded = poseLandmarker != null
        } catch (t: Throwable) {
            initError = "pose: ${t.message}"
        }
        if (profile.handsEnabled) {
            try {
                handLandmarker = createHands(context)
                handsLoaded = handLandmarker != null
            } catch (t: Throwable) {
                initError = (initError ?: "") + " hands: ${t.message}"
            }
        }
        if (profile.faceEnabled) {
            try {
                faceLandmarker = createFace(context)
                faceLoaded = faceLandmarker != null
            } catch (t: Throwable) {
                initError = (initError ?: "") + " face: ${t.message}"
            }
        }
    }

    private fun base(asset: String): BaseOptions =
        BaseOptions.builder().setModelAssetPath(asset).setDelegate(Delegate.CPU).build()

    private fun createPose(context: Context, asset: String): PoseLandmarker? {
        val opts = PoseLandmarker.PoseLandmarkerOptions.builder()
            .setBaseOptions(base(asset))
            .setRunningMode(RunningMode.VIDEO)
            .setNumPoses(1)
            .setMinPoseDetectionConfidence(0.5f)
            .setMinPosePresenceConfidence(0.5f)
            .setMinTrackingConfidence(0.5f)
            .setOutputSegmentationMasks(false)
            .build()
        return try {
            PoseLandmarker.createFromOptions(context, opts)
        } catch (t: Throwable) {
            // Fallback to the lite model if the bundled asset cannot be loaded for some reason
            if (asset.endsWith("_full.task")) {
                val fallback = PoseLandmarker.PoseLandmarkerOptions.builder()
                    .setBaseOptions(base("models/pose_landmarker_lite.task"))
                    .setRunningMode(RunningMode.VIDEO)
                    .setNumPoses(1)
                    .build()
                PoseLandmarker.createFromOptions(context, fallback)
            } else throw t
        }
    }

    private fun createHands(context: Context): HandLandmarker {
        val opts = HandLandmarker.HandLandmarkerOptions.builder()
            .setBaseOptions(base("models/hand_landmarker.task"))
            .setRunningMode(RunningMode.VIDEO)
            .setNumHands(2)
            .setMinHandDetectionConfidence(0.5f)
            .setMinHandPresenceConfidence(0.5f)
            .setMinTrackingConfidence(0.5f)
            .build()
        return HandLandmarker.createFromOptions(context, opts)
    }

    private fun createFace(context: Context): FaceLandmarker {
        val opts = FaceLandmarker.FaceLandmarkerOptions.builder()
            .setBaseOptions(base("models/face_landmarker.task"))
            .setRunningMode(RunningMode.VIDEO)
            .setNumFaces(1)
            .setMinFaceDetectionConfidence(0.5f)
            .setMinFacePresenceConfidence(0.5f)
            .setMinTrackingConfidence(0.5f)
            .setOutputFaceBlendshapes(true)
            .setOutputFacialTransformationMatrixes(false)
            .build()
        return FaceLandmarker.createFromOptions(context, opts)
    }

    private fun mx(x: Float) = if (mirrored) 1f - x else x

    /** Runs all landmarkers on an upright RGBA frame. */
    fun process(bitmap: Bitmap, timestampMs: Long): MotionSample {
        val mpImage = BitmapImageBuilder(bitmap).build()
        var pose: List<Lm>? = null
        var hands: List<HandFrame> = emptyList()
        var face: FaceFrame? = null
        try {
            poseLandmarker?.let { pl ->
                val ts = nextTs(timestampMs, lastPoseTs); lastPoseTs = ts
                val result = pl.detectForVideo(mpImage, ts)
                val lms = result.landmarks()
                if (lms.isNotEmpty() && lms[0].size >= 29) {
                    pose = lms[0].map { l ->
                        val vis = l.visibility().orElse(1f)
                        Lm(mx(l.x()), l.y(), -l.z(), vis)
                    }
                }
            }
            handLandmarker?.let { hl ->
                val ts = nextTs(timestampMs, lastHandTs); lastHandTs = ts
                val result = hl.detectForVideo(mpImage, ts)
                val list = ArrayList<HandFrame>()
                for (hand in result.landmarks()) {
                    if (hand.size < 21) continue
                    list.add(HandFrame(hand.map { l -> Lm(mx(l.x()), l.y(), -l.z(), 1f) }))
                }
                hands = list
            }
            faceLandmarker?.let { fl ->
                val ts = nextTs(timestampMs, lastFaceTs); lastFaceTs = ts
                val result = fl.detectForVideo(mpImage, ts)
                val shapes = result.faceBlendshapes().orElse(null)
                if (shapes != null && shapes.isNotEmpty()) {
                    val map = HashMap<String, Float>()
                    for (c in shapes[0]) {
                        map[c.categoryName()] = c.score()
                    }
                    face = FaceFrame(map)
                } else if (result.faceLandmarks().isNotEmpty()) {
                    face = FaceFrame(emptyMap())
                }
            }
        } finally {
            try {
                mpImage.close()
            } catch (_: Throwable) {
            }
        }
        return MotionSample(timestampMs, pose, hands, face)
    }

    private fun nextTs(ts: Long, last: Long): Long = if (ts > last) ts else last + 1

    fun close() {
        try {
            poseLandmarker?.close()
        } catch (_: Throwable) {
        }
        try {
            handLandmarker?.close()
        } catch (_: Throwable) {
        }
        try {
            faceLandmarker?.close()
        } catch (_: Throwable) {
        }
        poseLandmarker = null
        handLandmarker = null
        faceLandmarker = null
    }
}
