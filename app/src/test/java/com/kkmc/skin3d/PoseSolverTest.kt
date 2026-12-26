package com.kkmc.skin3d

import com.kkmc.skin3d.mocap.FaceFrame
import com.kkmc.skin3d.mocap.HandFrame
import com.kkmc.skin3d.mocap.Lm
import com.kkmc.skin3d.mocap.MotionSample
import com.kkmc.skin3d.mocap.OneEuroFilter
import com.kkmc.skin3d.mocap.PoseSolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Builds synthetic MediaPipe-style pose landmarks in model space for the solver tests. */
object FakePose {
    fun lm(x: Float, y: Float, z: Float = 0f, vis: Float = 1f) = Lm(x, y, z, vis)

    /** Standing person facing the camera. Arms hang down, model +X = screen right. */
    fun standing(
        leftArmRaised: Boolean = false,
        rightArmRaised: Boolean = false,
        headTurn: Float = 0f,
        legsVisible: Boolean = true,
    ): List<Lm> {
        val m = Array(33) { lm(0.5f, 0.5f, 0f, 0f) }
        // torso: shoulders at y=0.30, hips at y=0.60
        m[11] = lm(0.40f, 0.30f, 0f) // person's left shoulder (screen left)
        m[12] = lm(0.60f, 0.30f, 0f)
        m[23] = lm(0.43f, 0.60f, 0f)
        m[24] = lm(0.57f, 0.60f, 0f)
        // arms hang straight down
        m[13] = lm(0.40f, 0.42f, 0f); m[15] = lm(0.40f, 0.54f, 0f)
        m[14] = lm(0.60f, 0.42f, 0f); m[16] = lm(0.60f, 0.54f, 0f)
        // legs straight down
        m[25] = lm(0.43f, 0.75f, 0f); m[27] = lm(0.43f, 0.90f, 0f)
        m[26] = lm(0.57f, 0.75f, 0f); m[28] = lm(0.57f, 0.90f, 0f)
        // head
        m[0] = lm(0.50f + headTurn, 0.25f, 0.05f)
        m[2] = lm(0.47f + headTurn * 0.5f, 0.23f, 0.02f)
        m[5] = lm(0.53f + headTurn * 0.5f, 0.23f, 0.02f)
        m[7] = lm(0.44f, 0.24f, 0f)
        m[8] = lm(0.56f, 0.24f, 0f)
        if (leftArmRaised) { // model +X arm (screen right, person's right side in mirror space) raised sideways
            m[12] = lm(0.60f, 0.30f)
            m[14] = lm(0.72f, 0.24f)
            m[16] = lm(0.84f, 0.18f)
        }
        if (rightArmRaised) { // model -X arm raised sideways
            m[13] = lm(0.28f, 0.24f)
            m[15] = lm(0.16f, 0.18f)
        }
        if (!legsVisible) {
            for (i in listOf(25, 26, 27, 28)) m[i] = lm(0.5f, 0.9f, 0f, 0f)
        }
        return m.toList()
    }
}

class PoseSolverTest {

    @Test
    fun standingPoseGivesRestAngles() {
        val solver = PoseSolver()
        var out = solver.update(MotionSample(0, FakePose.standing()))
        repeat(20) { i -> out = solver.update(MotionSample((i + 1) * 33L, FakePose.standing())) }
        assertTrue(solver.torsoVisible)
        assertTrue(solver.leftArmVisible && solver.rightArmVisible)
        assertTrue(abs(out.rootYaw) < 0.05f)
        assertTrue(abs(out.rootPitch) < 0.05f)
        assertTrue(abs(out.lShoulderPitch) < 0.1f)
        assertTrue(abs(out.rShoulderPitch) < 0.1f)
        assertTrue(abs(out.lShoulderRoll) < 0.1f)
        assertTrue(abs(out.rShoulderRoll) < 0.1f)
        assertTrue(abs(out.lElbowPitch) < 0.1f)
        assertTrue(abs(out.lHipPitch) < 0.1f)
        assertTrue(abs(out.lKneePitch) < 0.1f)
        assertTrue(abs(out.headYaw) < 0.1f)
        assertTrue(abs(out.rootOffsetY) < 0.8f)
    }

    @Test
    fun raisedArmProducesLargeShoulderAngle() {
        val solver = PoseSolver()
        val pose = FakePose.standing(leftArmRaised = true)
        repeat(30) { i -> solver.update(MotionSample(i * 33L, pose)) }
        val out = solver.output
        // arm pointing to screen right / slightly up -> roll near +90 degrees (model +X side = "l" arm)
        assertTrue("expected raised left arm, roll=${out.lShoulderRoll}", out.lShoulderRoll > 0.7f)
        assertTrue("other arm should stay down, roll=${out.rShoulderRoll}", abs(out.rShoulderRoll) < 0.2f)
    }

    @Test
    fun elbowOnlyBendsForward() {
        val solver = PoseSolver()
        val m = FakePose.standing().toMutableList()
        // model +X arm: shoulder (0.60,0.30), elbow (0.60,0.42), wrist bends forward (towards camera, z+)
        m[14] = Lm(0.60f, 0.42f, 0f, 1f)
        m[16] = Lm(0.60f, 0.48f, 0.11f, 1f)
        val pose = m.toList()
        repeat(30) { i -> solver.update(MotionSample(i * 33L, pose)) }
        val out = solver.output
        assertTrue("elbow should bend forward when wrist comes toward the camera: ${out.lElbowPitch}", out.lElbowPitch < -0.4f)
        assertTrue(out.lElbowPitch >= -2.71f)
    }

    @Test
    fun headTurnIsMappedTowardsScreenSide() {
        val solver = PoseSolver()
        // nose shifted to screen right (+X model) relative to the ears
        val pose = FakePose.standing(headTurn = 0.08f)
        repeat(40) { i -> solver.update(MotionSample(i * 33L, pose)) }
        val out = solver.output
        assertTrue("expected positive head yaw, got ${out.headYaw}", out.headYaw > 0.3f)
        assertTrue(out.headPitch < 0.2f)
    }

    @Test
    fun bodyYawFollowsShoulderLineDepth() {
        val solver = PoseSolver()
        val list = FakePose.standing().toMutableList()
        // Rotate torso ~45 degrees: left shoulder (model -X) moves towards the camera (+z), right goes back
        list[11] = Lm(0.43f, 0.30f, 0.12f, 1f)
        list[12] = Lm(0.57f, 0.30f, -0.12f, 1f)
        list[23] = Lm(0.45f, 0.60f, 0.12f, 1f)
        list[24] = Lm(0.56f, 0.60f, -0.12f, 1f)
        repeat(40) { i -> solver.update(MotionSample(i * 33L, list.toList())) }
        val out = solver.output
        // xAxis (model +X) points away from camera (z negative) -> yaw = atan2(-z, x) > 0
        assertTrue("expected yaw around +0.6..1.0 rad, got ${out.rootYaw}", out.rootYaw > 0.5f && out.rootYaw < 1.2f)
    }

    @Test
    fun missingLimbsHoldThenRelax() {
        val solver = PoseSolver(holdMs = 300)
        // raise left arm first
        repeat(20) { i -> solver.update(MotionSample(i * 33L, FakePose.standing(leftArmRaised = true))) }
        val raised = solver.output.lShoulderRoll
        assertTrue(raised > 0.7f)

        // left arm occluded (visibility 0), t = 1s: still held
        val hidden = FakePose.standing().toMutableList()
        for (i in listOf(12, 14, 16)) hidden[i] = Lm(hidden[i].x, hidden[i].y, 0f, 0f)
        solver.update(MotionSample(700, hidden.toList()))
        solver.update(MotionSample(800, hidden.toList()))
        assertFalse(solver.leftArmVisible)
        assertTrue(solver.anyEstimated)
        // hold window: value still near the raised pose
        assertTrue("arm should be held while hidden: ${solver.output.lShoulderRoll}", solver.output.lShoulderRoll > 0.6f)

        // after the hold window it relaxes smoothly towards rest
        var t = 900L
        repeat(90) {
            solver.update(MotionSample(t, hidden.toList()))
            t += 33
        }
        val relaxed = solver.output.lShoulderRoll
        assertTrue("arm should relax after occlusion: $relaxed", relaxed < 0.5f)
        // other arm still tracked
        assertTrue(solver.rightArmVisible)
        assertTrue(abs(solver.output.rShoulderRoll) < 0.15f)
    }

    @Test
    fun lostTorsoKeepsLastFacingDirection() {
        val solver = PoseSolver(holdMs = 200)
        val turned = FakePose.standing().toMutableList()
        turned[11] = Lm(0.43f, 0.30f, 0.12f, 1f)
        turned[12] = Lm(0.57f, 0.30f, -0.12f, 1f)
        repeat(40) { i -> solver.update(MotionSample(i * 33L, turned.toList())) }
        val yaw = solver.output.rootYaw
        assertTrue(abs(yaw) > 0.4f)

        val none = List(33) { Lm(0.5f, 0.5f, 0f, 0f) }
        var t = 2000L
        repeat(60) {
            solver.update(MotionSample(t, none))
            t += 33
        }
        assertFalse(solver.torsoVisible)
        assertEquals("yaw should be remembered while the body is not visible", yaw, solver.output.rootYaw, 0.05f)
    }

    @Test
    fun fingersCurlFromHandLandmarks() {
        val solver = PoseSolver(fingersEnabled = true, holdMs = 500)
        // open hand for the model +X arm (wrist near pose wrist at x=0.60,y=0.54)
        fun hand(curled: Boolean): HandFrame {
            val pts = Array(21) { Lm(0.60f, 0.54f, 0f, 1f) }
            pts[0] = Lm(0.60f, 0.54f, 0f, 1f) // wrist
            val chains = listOf(intArrayOf(1, 2, 3, 4), intArrayOf(5, 6, 7, 8), intArrayOf(9, 10, 11, 12), intArrayOf(13, 14, 15, 16), intArrayOf(17, 18, 19, 20))
            for ((fi, ch) in chains.withIndex()) {
                val dx = (fi - 2) * 0.012f
                var y = 0.54f
                pts[ch[0]] = Lm(0.60f + dx, y, 0f, 1f)
                for (k in 1..3) {
                    if (!curled) {
                        y += 0.02f
                        pts[ch[k]] = Lm(0.60f + dx, y, 0f, 1f)
                    } else {
                        // segments fold back and forth: direction alternates -> large joint angles
                        val dir = if (k % 2 == 1) -0.018f else 0.016f
                        y += dir
                        pts[ch[k]] = Lm(0.60f + dx, y, 0f, 1f)
                    }
                }
            }
            return HandFrame(pts.toList())
        }
        repeat(15) { i -> solver.update(MotionSample(i * 33L, FakePose.standing(), listOf(hand(curled = false)), null)) }
        assertTrue(solver.leftHandDetected)
        val openSum = solver.output.leftHand.fingers.sum()
        repeat(25) { i -> solver.update(MotionSample(1000 + i * 33L, FakePose.standing(), listOf(hand(curled = true)), null)) }
        val closedSum = solver.output.leftHand.fingers.sum()
        assertTrue("curled fingers should have larger joint angles (open=$openSum closed=$closedSum)", closedSum > openSum + 2.0f)
        assertTrue(closedSum > 3f)
    }

    @Test
    fun eyesFollowBlendshapesMouthIsNeverAnimated() {
        val solver = PoseSolver()
        val face = FaceFrame(
            mapOf(
                "eyeLookOutRight" to 0.8f, "eyeLookInLeft" to 0.7f, "eyeLookOutLeft" to 0.1f, "eyeLookInRight" to 0.1f,
                "eyeLookUpLeft" to 0.6f, "eyeLookUpRight" to 0.6f,
                "eyeBlinkLeft" to 0.9f, "eyeBlinkRight" to 0.05f,
                "jawOpen" to 0.9f, "mouthSmileLeft" to 0.8f,
            ),
        )
        repeat(30) { i -> solver.update(MotionSample(i * 33L, FakePose.standing(), emptyList(), face)) }
        val out = solver.output
        assertTrue("expected look to screen right (+X): ${out.lookX}", out.lookX > 0.5f)
        assertTrue("expected look up: ${out.lookY}", out.lookY > 0.4f)
        // person's left blink -> character's right eye (model -X eye), person's right blink -> character's left eye
        assertTrue("expected right eye blinking: ${out.blinkR}", out.blinkR > 0.6f)
        assertTrue("expected left eye open: ${out.blinkL}", out.blinkL < 0.25f)
        // AvatarPose has no mouth / jaw channel at all: jawOpen cannot affect the pose.
        val fields = AvatarPoseFields.names
        assertFalse(fields.any { it.contains("jaw", true) || it.contains("mouth", true) })
    }

    @Test
    fun filterReducesJitterAndFollowsRapidMotion() {
        val f = OneEuroFilter(minCutoff = 1.6f, beta = 0.03f)
        f.reset(0f)
        // small alternating noise around 0.5 -> strongly smoothed
        var out = 0f
        for (i in 0 until 60) {
            val v = 0.5f + if (i % 2 == 0) 0.02f else -0.02f
            out = f.filter(v, 1f / 30f)
        }
        assertTrue(abs(out - 0.5f) < 0.008f)
        // jump to 1.0 should be followed quickly (low latency)
        for (i in 0 until 6) out = f.filter(1f, 1f / 30f)
        assertTrue("filter too slow: $out", out > 0.85f)
    }

    @Test
    fun jumpRaisesRootOffset() {
        val solver = PoseSolver()
        repeat(30) { i -> solver.update(MotionSample(i * 33L, FakePose.standing())) }
        val baseline = solver.output.rootOffsetY
        val jump = FakePose.standing().toMutableList()
        // shift whole body up by 0.08 (image y decreases)
        for (i in jump.indices) {
            val p = jump[i]
            if (p.vis > 0f) jump[i] = Lm(p.x, p.y - 0.08f, p.z, p.vis)
        }
        var t = 1000L
        repeat(12) { solver.update(MotionSample(t, jump.toList())); t += 33 }
        val up = solver.output.rootOffsetY
        assertTrue("expected upward offset during jump: base=$baseline up=$up", up > baseline + 1.0f)
    }
}

/** Reflection helper: lists the animatable properties of AvatarPose (to assert there is no mouth channel). */
object AvatarPoseFields {
    val names: List<String> = com.kkmc.skin3d.mocap.AvatarPose::class.java.declaredFields.map { it.name }
}
