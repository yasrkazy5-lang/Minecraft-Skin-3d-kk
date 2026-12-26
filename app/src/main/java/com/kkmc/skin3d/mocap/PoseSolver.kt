package com.kkmc.skin3d.mocap

import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sqrt

/** Small 3D vector helper (model space: X right, Y up, Z towards the camera). */
data class V3(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: V3) = V3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: V3) = V3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Float) = V3(x * s, y * s, z * s)
    fun dot(o: V3) = x * o.x + y * o.y + z * o.z
    fun len() = sqrt(x * x + y * y + z * z)
    fun norm(): V3 {
        val l = len()
        return if (l < 1e-6f) V3(0f, -1f, 0f) else V3(x / l, y / l, z / l)
    }
}

/**
 * Converts MediaPipe landmarks into an [AvatarPose].
 *
 * The solver is independent of Android so it can be unit tested on the JVM.
 * It handles:
 *  - full body pose (torso frame, arms, legs, head) with smooth 3D joint angles,
 *  - occlusion: hidden limbs keep their last confident value, then gently relax to rest,
 *  - fingers from hand landmarks,
 *  - eyes (look direction + blink) from face blendshapes. The mouth is never animated.
 */
class PoseSolver(
    /** Camera image aspect ratio (width / height). Phone portrait streams are ~0.75. */
    var aspect: Float = 0.75f,
    var fingersEnabled: Boolean = true,
    var lookSensitivity: Float = 1f,
    var holdMs: Long = 700,
) {
    private val filters = PoseFilters()
    private val lastSeen = HashMap<String, Long>()
    private var lastTs = -1L
    private var baselineHipY: Float? = null
    private var confidence = 0f

    val output = AvatarPose().also { it.reset() }

    /** Visibility of each limb in the last frame (for the HUD). */
    var leftArmVisible = false; private set
    var rightArmVisible = false; private set
    var torsoVisible = false; private set
    var headVisible = false; private set
    var leftLegVisible = false; private set
    var rightLegVisible = false; private set
    var faceVisible = false; private set
    var leftHandDetected = false; private set
    var rightHandDetected = false; private set
    var anyEstimated = false; private set

    fun reset() {
        filters.reset()
        lastSeen.clear()
        lastTs = -1L
        baselineHipY = null
        confidence = 0f
        output.reset()
        leftArmVisible = false; rightArmVisible = false; torsoVisible = false; headVisible = false
        leftLegVisible = false; rightLegVisible = false; faceVisible = false
        leftHandDetected = false; rightHandDetected = false; anyEstimated = false
    }

    /** Solves one frame. Returns the internal output pose (call [AvatarPose.snapshot] to keep a copy). */
    fun update(sample: MotionSample): AvatarPose {
        val now = sample.timestampMs
        val dt = if (lastTs < 0) 1f / 30f else ((now - lastTs).coerceIn(1L, 120L) / 1000f)
        lastTs = now

        val pose = sample.pose
        val valid = pose != null && pose.size >= 29
        var bodySolved = false

        if (valid && pose != null) {
            bodySolved = solveBody(pose, now, dt)
        }

        if (!bodySolved) {
            // No usable skeleton: hold then relax to rest
            torsoVisible = false; headVisible = false
            relaxAll(dt, now, listOf("torso", "head", "lArm", "rArm", "lLeg", "rLeg"))
        }

        solveFace(sample.face, now, dt)
        solveHands(sample, now, dt)

        val groups = listOf("torso", "head", "lArm", "rArm", "lLeg", "rLeg")
        val visibleCount = groups.count { isFresh(it, now) }
        val targetConf = visibleCount / 6f
        confidence = OneEuroFilter.ema(confidence, targetConf, 6f, dt)
        anyEstimated = visibleCount < 6 || !faceVisible || !(leftHandDetected && rightHandDetected)
        return output
    }

    fun confidence(): Float = confidence

    // ------------------------------------------------------------------ body

    private fun solveBody(pose: List<Lm>, now: Long, dt: Float): Boolean {
        val a = aspect
        fun vec(i: Int): V3 {
            val p = pose[i]
            return V3((p.x - 0.5f) * a, 0.5f - p.y, p.z * a)
        }
        fun vis(i: Int) = pose[i].vis

        // Assign sides by screen position (independent of MediaPipe handedness, which flips with mirroring).
        val leftShoulderIdx = if (pose[11].x >= pose[12].x) 11 else 12
        val rightShoulderIdx = if (leftShoulderIdx == 11) 12 else 11
        val leftHipIdx = if (pose[23].x >= pose[24].x) 23 else 24
        val rightHipIdx = if (leftHipIdx == 23) 24 else 23

        val visTorso = (vis(11) + vis(12) + vis(23) + vis(24)) / 4f
        val ls = vec(leftShoulderIdx); val rs = vec(rightShoulderIdx)
        val lh = vec(leftHipIdx); val rh = vec(rightHipIdx)
        val shoulderWidth = (ls - rs).len()
        val torsoHeight = ((ls + rs) * 0.5f - (lh + rh) * 0.5f).len()
        val torsoOk = visTorso > 0.5f && shoulderWidth > 0.02f && torsoHeight > 0.03f

        if (!torsoOk) {
            torsoVisible = false
            relaxGroup("torso", dt, now)
            // Limbs cannot be solved reliably without the torso frame.
            relaxGroup("lArm", dt, now); relaxGroup("rArm", dt, now)
            relaxGroup("lLeg", dt, now); relaxGroup("rLeg", dt, now)
            relaxGroup("head", dt, now)
            return false
        }

        torsoVisible = true
        markSeen("torso", now)

        // ---- torso orientation
        val xAxis = (ls - rs).norm()
        val up = ((ls + rs) * 0.5f - (lh + rh) * 0.5f).norm()
        val rawPitch = atan2(up.z, up.y).coerceIn(-1.1f, 1.1f)
        val rawRoll = asin((-up.x).coerceIn(-1f, 1f)).coerceIn(-1.0f, 1.0f)
        val rawYaw = atan2(-xAxis.z, xAxis.x)
        // Resolve the ±180° wrap so turning around is continuous
        val prevYaw = filters.value("rootYaw") ?: rawYaw
        var yaw = rawYaw
        while (yaw - prevYaw > Math.PI) yaw -= (2 * Math.PI).toFloat()
        while (yaw - prevYaw < -Math.PI) yaw += (2 * Math.PI).toFloat()
        if (abs(yaw - prevYaw) > 2.9f && filters.value("rootYaw") == null) yaw = rawYaw
        output.rootPitch = filters.filter("rootPitch", rawPitch, dt)
        output.rootRoll = filters.filter("rootRoll", rawRoll, dt)
        output.rootYaw = filters.filter("rootYaw", yaw, dt)

        // Inverse torso rotation: transforms model-space vectors into torso-local space.
        val t = rotMatrix(output.rootPitch, output.rootYaw, output.rootRoll)
        val tt = transpose(t)
        fun local(v: V3) = mul(tt, v)

        // ---- head (relative to torso frame)
        val visHead = (vis(0) + vis(7) + vis(8)) / 3f
        val visEyes = (vis(2) + vis(5)) / 2f
        if (visHead > 0.45f) {
            headVisible = true
            markSeen("head", now)
            val earMid = (vec(7) + vec(8)) * 0.5f
            val noseDir = local(vec(0) - earMid)
            if (noseDir.len() > 1e-4f) {
                val n = noseDir.norm()
                val yawH = atan2(n.x, n.z).coerceIn(-0.75f, 0.75f)
                val pitchH = (-atan2(n.y, hypot(n.x, n.z))).coerceIn(-0.6f, 0.6f)
                var rollH = 0f
                if (visEyes > 0.4f) {
                    val e = local(vec(5) - vec(2)) // points to model +X in the torso frame
                    // remove head yaw/pitch from the eye line before measuring roll
                    val e1 = mul(rotY(-yawH), e)
                    val e2 = mul(rotX(-pitchH), e1)
                    rollH = atan2(e2.y, e2.x).coerceIn(-0.6f, 0.6f)
                }
                output.headYaw = filters.filter("headYaw", yawH, dt)
                output.headPitch = filters.filter("headPitch", pitchH, dt)
                output.headRoll = filters.filter("headRoll", rollH, dt)
            }
        } else {
            headVisible = false
            relaxGroup("head", dt, now)
        }

        // ---- arms
        val lArmVis = (vis(leftShoulderIdx) + vis(leftShoulderIdx + 2) + vis(leftShoulderIdx + 4)) / 3f
        val rArmVis = (vis(rightShoulderIdx) + vis(rightShoulderIdx + 2) + vis(rightShoulderIdx + 4)) / 3f
        if (lArmVis > 0.5f) {
            leftArmVisible = true
            markSeen("lArm", now)
            solveArm(
                local(vec(leftShoulderIdx)), local(vec(leftShoulderIdx + 2)), local(vec(leftShoulderIdx + 4)),
                prefix = "l", left = true, dt = dt,
            )
        } else {
            leftArmVisible = false
            relaxGroup("lArm", dt, now)
        }
        if (rArmVis > 0.5f) {
            rightArmVisible = true
            markSeen("rArm", now)
            solveArm(
                local(vec(rightShoulderIdx)), local(vec(rightShoulderIdx + 2)), local(vec(rightShoulderIdx + 4)),
                prefix = "r", left = false, dt = dt,
            )
        } else {
            rightArmVisible = false
            relaxGroup("rArm", dt, now)
        }

        // ---- legs
        val lLegVis = (vis(leftHipIdx) + vis(leftHipIdx + 2) + vis(leftHipIdx + 4)) / 3f
        val rLegVis = (vis(rightHipIdx) + vis(rightHipIdx + 2) + vis(rightHipIdx + 4)) / 3f
        if (lLegVis > 0.5f) {
            leftLegVisible = true
            markSeen("lLeg", now)
            solveLeg(local(vec(leftHipIdx)), local(vec(leftHipIdx + 2)), local(vec(leftHipIdx + 4)), prefix = "l", dt = dt)
        } else {
            leftLegVisible = false
            relaxGroup("lLeg", dt, now)
        }
        if (rLegVis > 0.5f) {
            rightLegVisible = true
            markSeen("rLeg", now)
            solveLeg(local(vec(rightHipIdx)), local(vec(rightHipIdx + 2)), local(vec(rightHipIdx + 4)), prefix = "r", dt = dt)
        } else {
            rightLegVisible = false
            relaxGroup("rLeg", dt, now)
        }

        // ---- root offsets: jump / crouch / side step
        val midHip = (lh + rh) * 0.5f
        val midSh = (ls + rs) * 0.5f
        val hipY = midHip.y
        val base = baselineHipY
        if (base == null) {
            baselineHipY = hipY
        } else {
            val delta = hipY - base
            // Baseline follows slowly so walking and turning are ignored, while jumps are tracked.
            baselineHipY = base + delta * (1f - exp(-0.45f * dt))
            val jumpPx = (delta / torsoHeight * 16f).coerceIn(-4f, 9f)
            output.rootOffsetY = filters.filter("rootY", jumpPx, dt)
        }
        val lateral = (midHip.x - midSh.x) / torsoHeight
        output.rootOffsetX = filters.filter("rootX", (lateral * 6f).coerceIn(-6f, 6f), dt)

        val kneeAvg = (abs(output.lKneePitch) + abs(output.rKneePitch)) * 0.5f
        output.crouch = filters.filter("crouch", ((kneeAvg - 0.55f) / 1.1f).coerceIn(0f, 1f), dt)
        val gait = (abs(output.lHipPitch) + abs(output.rHipPitch)) * 0.9f + kneeAvg * 0.25f
        output.activity = filters.filter("activity", gait.coerceIn(0f, 1f), dt)
        return true
    }

    private fun solveArm(s: V3, e: V3, w: V3, prefix: String, left: Boolean, dt: Float) {
        val upper = (e - s).norm()
        val lower = (w - e).norm()
        val pitch = atan2(-upper.z, -upper.y).coerceIn(-2.9f, 2.9f)
        val roll = asin(upper.x.coerceIn(-1f, 1f)).coerceIn(-2.6f, 2.6f)
        // Forearm direction in the upper-arm frame
        val armRot = mul(rotX(pitch), rotZ(roll))
        val f = mul(transpose(armRot), lower)
        var elbow = atan2(-f.z, -f.y)
        if (elbow > 0.05f) elbow = 0f // elbows only bend forward
        elbow = elbow.coerceIn(-2.7f, 0f)

        val sp = filters.filter("${prefix}ShoulderPitch", pitch, dt)
        val sr = filters.filter("${prefix}ShoulderRoll", roll, dt)
        val se = filters.filter("${prefix}ElbowPitch", elbow, dt)
        if (left) {
            output.lShoulderPitch = sp; output.lShoulderRoll = sr; output.lElbowPitch = se
        } else {
            output.rShoulderPitch = sp; output.rShoulderRoll = sr; output.rElbowPitch = se
        }
    }

    private fun solveLeg(h: V3, k: V3, an: V3, prefix: String, dt: Float) {
        val thigh = (k - h).norm()
        val shin = (an - k).norm()
        val hipPitch = atan2(-thigh.z, -thigh.y).coerceIn(-2.2f, 2.2f)
        val hipRoll = asin(thigh.x.coerceIn(-1f, 1f)).coerceIn(-1.2f, 1.2f)
        val hipRot = mul(rotX(hipPitch), rotZ(hipRoll))
        val f = mul(transpose(hipRot), shin)
        val knee = atan2(-f.z, -f.y).coerceIn(0f, 2.7f)

        val hp = filters.filter("${prefix}HipPitch", hipPitch, dt)
        val hr = filters.filter("${prefix}HipRoll", hipRoll, dt)
        val kn = filters.filter("${prefix}KneePitch", knee, dt)
        if (prefix == "l") {
            output.lHipPitch = hp; output.lHipRoll = hr; output.lKneePitch = kn
        } else {
            output.rHipPitch = hp; output.rHipRoll = hr; output.rKneePitch = kn
        }
    }

    // ------------------------------------------------------------------ face

    private fun solveFace(face: FaceFrame?, now: Long, dt: Float) {
        val bs = face?.blendshapes
        if (bs != null && bs.isNotEmpty()) {
            fun g(name: String) = bs[name] ?: 0f
            // Person's right side is the model +X side (mirror preview).
            val rawX = (g("eyeLookOutRight") + g("eyeLookInLeft")) - (g("eyeLookOutLeft") + g("eyeLookInRight"))
            val rawY = (g("eyeLookUpLeft") + g("eyeLookUpRight")) - (g("eyeLookDownLeft") + g("eyeLookDownRight"))
            faceVisible = true
            markSeen("face", now)
            output.lookX = filters.filter("lookX", (rawX * 1.6f * lookSensitivity).coerceIn(-1f, 1f), dt)
            output.lookY = filters.filter("lookY", (rawY * 1.6f * lookSensitivity).coerceIn(-1f, 1f), dt)
            // Character's left eye (+X) = person's right eye.
            output.blinkL = filters.filter("blinkL", g("eyeBlinkRight").coerceIn(0f, 1f), dt)
            output.blinkR = filters.filter("blinkR", g("eyeBlinkLeft").coerceIn(0f, 1f), dt)
        } else {
            faceVisible = false
            if (now - (lastSeen["face"] ?: Long.MIN_VALUE / 4) > holdMs) {
                output.lookX = filters.relax("lookX", 0f, 3f, dt)
                output.lookY = filters.relax("lookY", 0f, 3f, dt)
                output.blinkL = filters.relax("blinkL", 0f, 4f, dt)
                output.blinkR = filters.relax("blinkR", 0f, 4f, dt)
            }
        }
    }

    // ------------------------------------------------------------------ hands / fingers

    private val fingerChains = arrayOf(
        intArrayOf(1, 2, 3, 4),     // thumb
        intArrayOf(5, 6, 7, 8),     // index
        intArrayOf(9, 10, 11, 12),  // middle
        intArrayOf(13, 14, 15, 16), // ring
        intArrayOf(17, 18, 19, 20), // pinky
    )

    private fun solveHands(sample: MotionSample, now: Long, dt: Float) {
        leftHandDetected = false
        rightHandDetected = false
        if (!fingersEnabled) {
            return
        }
        val pose = sample.pose
        val centerX = if (pose != null && pose.size >= 25) {
            val ls = if (pose[11].x >= pose[12].x) 11 else 12
            val rs = if (ls == 11) 12 else 11
            (pose[ls].x + pose[rs].x) * 0.5f
        } else 0.5f

        for (hand in sample.hands) {
            val lm = hand.landmarks
            if (lm.size < 21) continue
            // Assign by wrist position relative to the body centre (model +X = screen right = "left" hand of the avatar)
            val wrist = lm[0]
            val isModelLeft = if (pose != null && pose.size >= 17) {
                val ls = if (pose[11].x >= pose[12].x) 11 else 12
                val lw = pose[ls + 4]
                val rw = pose[(if (ls == 11) 12 else 11) + 4]
                val dl = hypot(wrist.x - lw.x, wrist.y - lw.y)
                val dr = hypot(wrist.x - rw.x, wrist.y - rw.y)
                dl <= dr
            } else wrist.x >= centerX

            val target = if (isModelLeft) output.leftHand else output.rightHand
            val prefix = if (isModelLeft) "lh" else "rh"
            for (fi in 0..4) {
                val ch = fingerChains[fi]
                // 4 landmarks per finger give 2 measurable joints; the distal joint is estimated from the middle one.
                val c0 = jointCurl(lm, ch[0], ch[1], ch[2])
                val c1 = jointCurl(lm, ch[1], ch[2], ch[3])
                val c2 = (c1 * 1.15f).coerceAtMost(1f)
                val base = fi * 3
                target.fingers[base] = filters.filter("$prefix${base}", c0, dt)
                target.fingers[base + 1] = filters.filter("$prefix${base + 1}", c1, dt)
                target.fingers[base + 2] = filters.filter("$prefix${base + 2}", c2, dt)
            }
            if (isModelLeft) {
                leftHandDetected = true
                markSeen("lHand", now)
            } else {
                rightHandDetected = true
                markSeen("rHand", now)
            }
        }

        // Hands that are not detected: hold, then slowly relax towards a loose open hand.
        if (!leftHandDetected) relaxHand(output.leftHand, "lh", now, dt)
        if (!rightHandDetected) relaxHand(output.rightHand, "rh", now, dt)
    }

    /** Curl (0 straight .. 1 folded) of the joint between points a-b and b-c of a finger chain. */
    private fun jointCurl(lm: List<Lm>, a: Int, b: Int, c: Int): Float {
        val p0 = toVec(lm[a])
        val p1 = toVec(lm[b])
        val p2 = toVec(lm[c])
        val v1 = p1 - p0
        val v2 = p2 - p1
        val denom = v1.len() * v2.len()
        val cosA = if (denom > 1e-7f) (v1.dot(v2) / denom).coerceIn(-1f, 1f) else 0f
        val angle = kotlin.math.acos(cosA)
        // Straight finger -> angle ~0; folded joint -> angle grows towards PI.
        return (angle / (Math.PI.toFloat() * 0.72f)).coerceIn(0f, 1f)
    }

    private fun relaxHand(hand: HandPose, prefix: String, now: Long, dt: Float) {
        val seen = lastSeen["${if (prefix == "lh") "lHand" else "rHand"}"] ?: Long.MIN_VALUE / 4
        if (now - seen <= holdMs) return
        for (i in 0 until 15) {
            hand.fingers[i] = filters.relax("$prefix$i", 0.12f, 1.5f, dt)
        }
    }

    private fun toVec(p: Lm) = V3((p.x - 0.5f) * aspect, 0.5f - p.y, p.z * aspect)

    // ------------------------------------------------------------------ occlusion helpers

    private fun markSeen(group: String, now: Long) {
        lastSeen[group] = now
    }

    private fun isFresh(group: String, now: Long): Boolean {
        val t = lastSeen[group] ?: return false
        return now - t <= holdMs
    }

    private fun relaxGroup(group: String, dt: Float, now: Long) {
        val seen = lastSeen[group] ?: Long.MIN_VALUE / 4
        if (now - seen <= holdMs) return // hold the last confident pose
        when (group) {
            "torso" -> {
                output.rootPitch = filters.relax("rootPitch", 0f, 1.2f, dt)
                output.rootRoll = filters.relax("rootRoll", 0f, 1.2f, dt)
                // yaw is kept: the last known facing direction is the best estimate
                output.rootOffsetY = filters.relax("rootY", 0f, 2f, dt)
                output.rootOffsetX = filters.relax("rootX", 0f, 2f, dt)
                output.activity = filters.relax("activity", 0f, 2f, dt)
                output.crouch = filters.relax("crouch", 0f, 2f, dt)
            }
            "head" -> {
                output.headYaw = filters.relax("headYaw", 0f, 1.5f, dt)
                output.headPitch = filters.relax("headPitch", 0f, 1.5f, dt)
                output.headRoll = filters.relax("headRoll", 0f, 1.5f, dt)
            }
            "lArm" -> relaxArm("l", true, dt)
            "rArm" -> relaxArm("r", false, dt)
            "lLeg" -> relaxLeg("l", true, dt)
            "rLeg" -> relaxLeg("r", false, dt)
        }
    }

    private fun relaxArm(prefix: String, left: Boolean, dt: Float) {
        val p = filters.relax("${prefix}ShoulderPitch", 0f, 1.5f, dt)
        val r = filters.relax("${prefix}ShoulderRoll", if (left) 0.06f else -0.06f, 1.5f, dt)
        val e = filters.relax("${prefix}ElbowPitch", -0.06f, 1.5f, dt)
        if (left) {
            output.lShoulderPitch = p; output.lShoulderRoll = r; output.lElbowPitch = e
        } else {
            output.rShoulderPitch = p; output.rShoulderRoll = r; output.rElbowPitch = e
        }
    }

    private fun relaxLeg(prefix: String, left: Boolean, dt: Float) {
        val hp = filters.relax("${prefix}HipPitch", 0f, 1.8f, dt)
        val hr = filters.relax("${prefix}HipRoll", 0f, 1.8f, dt)
        val kn = filters.relax("${prefix}KneePitch", 0f, 1.8f, dt)
        if (left) {
            output.lHipPitch = hp; output.lHipRoll = hr; output.lKneePitch = kn
        } else {
            output.rHipPitch = hp; output.rHipRoll = hr; output.rKneePitch = kn
        }
    }

    private fun relaxAll(dt: Float, now: Long, groups: List<String>) {
        for (g in groups) relaxGroup(g, dt, now)
    }

    // ------------------------------------------------------------------ 3x3 rotation helpers

    private fun rotX(a: Float): FloatArray {
        val c = kotlin.math.cos(a); val s = kotlin.math.sin(a)
        return floatArrayOf(1f, 0f, 0f, 0f, c, -s, 0f, s, c)
    }

    private fun rotY(a: Float): FloatArray {
        val c = kotlin.math.cos(a); val s = kotlin.math.sin(a)
        return floatArrayOf(c, 0f, s, 0f, 1f, 0f, -s, 0f, c)
    }

    private fun rotZ(a: Float): FloatArray {
        val c = kotlin.math.cos(a); val s = kotlin.math.sin(a)
        return floatArrayOf(c, -s, 0f, s, c, 0f, 0f, 0f, 1f)
    }

    /** M = Rx(pitch) * Rz(roll) * Ry(yaw) (row-major 3x3). */
    private fun rotMatrix(pitch: Float, yaw: Float, roll: Float): FloatArray =
        mul(mul(rotX(pitch), rotZ(roll)), rotY(yaw))

    private fun mul(a: FloatArray, b: FloatArray): FloatArray {
        val r = FloatArray(9)
        for (i in 0..2) for (j in 0..2) {
            var s = 0f
            for (k in 0..2) s += a[i * 3 + k] * b[k * 3 + j]
            r[i * 3 + j] = s
        }
        return r
    }

    private fun transpose(m: FloatArray): FloatArray =
        floatArrayOf(m[0], m[3], m[6], m[1], m[4], m[7], m[2], m[5], m[8])

    private fun mul(m: FloatArray, v: V3): V3 = V3(
        m[0] * v.x + m[1] * v.y + m[2] * v.z,
        m[3] * v.x + m[4] * v.y + m[5] * v.z,
        m[6] * v.x + m[7] * v.y + m[8] * v.z,
    )
}
