package com.kkmc.skin3d

import com.kkmc.skin3d.data.AppSettings
import com.kkmc.skin3d.mocap.Animations
import com.kkmc.skin3d.mocap.AvatarPose
import com.kkmc.skin3d.perf.DeviceProfile
import com.kkmc.skin3d.perf.PerformanceManager
import com.kkmc.skin3d.perf.Tier
import com.kkmc.skin3d.render.BackgroundConfig
import com.kkmc.skin3d.render.BackgroundType
import com.kkmc.skin3d.render.Mat4
import com.kkmc.skin3d.render.SceneMode
import com.kkmc.skin3d.render.SceneState
import com.kkmc.skin3d.skin.Rig
import com.kkmc.skin3d.skin.SkinLayout
import com.kkmc.skin3d.skin.SkinModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Tests for the 3D maths, the rig proportions and the procedural animation library. */
class RenderingAndPerfTest {

    @Test
    fun yawRotationMatchesSolverConvention() {
        // solver: yaw = atan2(-xAxis.z, xAxis.x)  <=>  Ry(yaw)*(1,0,0) = (cos yaw, 0, -sin yaw)
        val yaw = 0.7f
        val m = Mat4.joint(0f, yaw, 0f)
        val v = Mat4.transformPoint(m, 1f, 0f, 0f)
        assertEquals(kotlin.math.cos(yaw), v[0], 1e-4f)
        assertEquals(0f, v[1], 1e-5f)
        assertEquals(-kotlin.math.sin(yaw), v[2], 1e-4f)
    }

    @Test
    fun pitchAndRollRotateRestArmLikeTheSolver() {
        // solver: rest arm vector (0,-1,0) -> Rx(pitch) * Rz(roll) * (0,-1,0) = (sin r, -cos r cos p, -cos r sin p)
        val p = 0.6f
        val r = -0.9f
        val m = Mat4.joint(p, 0f, r)
        val v = Mat4.transformPoint(m, 0f, -1f, 0f)
        assertEquals(kotlin.math.sin(r), v[0], 1e-4f)
        assertEquals(-kotlin.math.cos(r) * kotlin.math.cos(p), v[1], 1e-4f)
        assertEquals(-kotlin.math.cos(r) * kotlin.math.sin(p), v[2], 1e-4f)
    }

    @Test
    fun perspectiveAndLookAtKeepTheAvatarInFrontOfTheCamera() {
        val proj = Mat4.perspective(38f, 0.5625f, 1f, 400f)
        val view = Mat4.lookAt(floatArrayOf(0f, 17.5f, 62f), floatArrayOf(0f, 16.4f, 0f), floatArrayOf(0f, 1f, 0f))
        val vp = Mat4.multiply(proj, view)
        // feet centre, head top and both hands project to valid NDC coordinates in front of the camera
        for (pt in listOf(
            floatArrayOf(0f, 0f, 0f), floatArrayOf(0f, 32f, 0f), floatArrayOf(-6f, 24f, 0f), floatArrayOf(6f, 24f, 0f),
        )) {
            val ndc = Mat4.transformPoint(vp, pt[0], pt[1], pt[2])
            assertTrue("x=${ndc[0]}", abs(ndc[0]) <= 1f)
            assertTrue("y=${ndc[1]}", abs(ndc[1]) <= 1f)
            assertTrue("z=${ndc[2]}", ndc[2] in -1f..1f)
        }
    }

    @Test
    fun modelKeepsMinecraftProportions() {
        assertEquals(32f, Rig.MODEL_HEIGHT, 0f)
        val boxes = SkinLayout.boxes(SkinModel.CLASSIC)
        val head = boxes.first { it.id == "head" }
        assertEquals(8f, head.w, 0f); assertEquals(8f, head.h, 0f); assertEquals(8f, head.d, 0f)
        val body = boxes.first { it.id == "body" }
        assertEquals(8f, body.w, 0f); assertEquals(12f, body.h, 0f); assertEquals(4f, body.d, 0f)
        // head sits on the shoulders: pivot 24 + box height 8 = 32 model units tall
        assertEquals(32f, Rig.HEAD_PIVOT_Y + head.h, 0f)
        // legs hang from the hips down to the ground: hip pivot 12 - 6 - 6 = 0
        assertEquals(0f, Rig.HIP_Y - SkinLayout.LIMB_SEGMENT - SkinLayout.LIMB_SEGMENT, 0f)
        // classic arms touch the body (4 px wide body -> arm pivot 6 px from centre, 4 px wide arm)
        assertEquals(4f, Rig.leftArmPivot(4f)[0] - 2f, 0f)
        // every part is placed symmetrically left/right except the head and body
        assertEquals(-SkinLayout.pivot(com.kkmc.skin3d.skin.BodyPart.LEFT_ARM_UPPER, SkinModel.CLASSIC)[0],
            SkinLayout.pivot(com.kkmc.skin3d.skin.BodyPart.RIGHT_ARM_UPPER, SkinModel.CLASSIC)[0], 0f)
    }

    @Test
    fun allProceduralAnimationsProduceFiniteBoundedPoses() {
        val pose = AvatarPose()
        for (anim in Animations.all) {
            for (t in floatArrayOf(0f, 0.13f, 0.5f, 1.7f, 4.2f)) {
                Animations.apply(anim.id, pose, t)
                val angles = listOf(
                    pose.rootYaw, pose.rootPitch, pose.rootRoll, pose.headYaw, pose.headPitch, pose.headRoll,
                    pose.lShoulderPitch, pose.lShoulderRoll, pose.lElbowPitch, pose.rShoulderPitch, pose.rShoulderRoll, pose.rElbowPitch,
                    pose.lHipPitch, pose.lKneePitch, pose.rHipPitch, pose.rKneePitch, pose.lookX, pose.lookY,
                    pose.blinkL, pose.blinkR, pose.activity,
                )
                for (a in angles) {
                    assertFalse("${anim.id}@$t produced NaN", a.isNaN())
                    assertTrue("${anim.id}@$t out of range: $a", abs(a) < 6.5f)
                }
                assertTrue("${anim.id}@$t root offset out of range: ${pose.rootOffsetY}", pose.rootOffsetY in -3f..12f)
                assertTrue(pose.lookX in -1f..1f && pose.lookY in -1f..1f)
                assertTrue(pose.blinkL in 0f..1f && pose.blinkR in 0f..1f)
                for (f in pose.leftHand.fingers + pose.rightHand.fingers) assertTrue(f in 0f..1f)
            }
        }
    }

    @Test
    fun jumpAnimationLeavesTheGroundAndLandsAgain() {
        val pose = AvatarPose()
        var maxY = 0f
        for (i in 0..80) {
            Animations.apply("jump", pose, i * 0.02f)
            if (pose.rootOffsetY > maxY) maxY = pose.rootOffsetY
        }
        assertTrue("jump should lift the root: $maxY", maxY > 5f)
        Animations.apply("jump", pose, 0.0f)
        assertTrue(pose.rootOffsetY <= 0.01f)
    }

    @Test
    fun sceneStateCopiesAreIsolated() {
        val state = SceneState()
        val pose = AvatarPose()
        pose.headYaw = 0.5f
        state.setLivePose(pose)
        pose.headYaw = -1f // mutating the source must not change the stored snapshot
        val out = AvatarPose()
        state.snapshotPose(out)
        assertEquals(0.5f, out.headYaw, 1e-6f)

        state.background = BackgroundConfig(type = BackgroundType.GREEN, greenColor = 0xFF00FF00.toInt())
        state.mode = SceneMode.LIVE
        state.useLivePose = true
        val export = SceneState()
        state.copySettingsTo(export)
        assertEquals(SceneMode.EXPORT, export.mode)
        assertEquals(BackgroundType.GREEN, export.background.type)
        export.setManualPose(pose)
        export.useLivePose = false
        state.snapshotPose(out)
        assertEquals(0.5f, out.headYaw, 1e-6f) // live pose is untouched by the export copy
    }

    @Test
    fun adaptivePerformancePicksSmallerWorkForWeakDevices() {
        val low = DeviceProfile(Tier.LOW, cores = 4, ramMb = 2000, memoryClassMb = 128, glEsVersion = "2.0", lowRamDevice = true)
        val high = DeviceProfile(Tier.HIGH, cores = 8, ramMb = 8000, memoryClassMb = 512, glEsVersion = "3.2", lowRamDevice = false)
        val settings = AppSettings(previewFps = 60, fingers = true)

        val lowP = PerformanceManager.effective(low, settings)
        val highP = PerformanceManager.effective(high, settings)
        assertEquals(Tier.LOW, lowP.tier)
        assertEquals(Tier.HIGH, highP.tier)
        assertTrue(lowP.analysisWidth < highP.analysisWidth)
        assertTrue(lowP.previewFps < highP.previewFps)
        assertFalse(lowP.highQuality)
        assertFalse(lowP.fingers)
        assertTrue(lowP.poseModelAsset.contains("lite"))
        assertTrue(highP.poseModelAsset.contains("full"))
        assertEquals(60, highP.previewFps)
        // manual override wins over the detected tier
        val forcedHigh = PerformanceManager.effective(low, settings.copy(perfMode = "high"))
        assertEquals(Tier.HIGH, forcedHigh.tier)
        assertTrue(forcedHigh.analysisWidth >= 480)
        val forcedLow = PerformanceManager.effective(high, settings.copy(perfMode = "low"))
        assertEquals(Tier.LOW, forcedLow.tier)
        assertTrue(forcedLow.analysisWidth <= 320)
        // analysis resolution is valid for CameraX
        assertTrue(highP.analysisWidth >= 256 && highP.analysisHeight >= 192)
        assertTrue(lowP.analysisWidth >= 256 && lowP.analysisHeight >= 192)
    }

    @Test
    fun backgroundConfigKeepsUserChoice() {
        val bg = BackgroundConfig(type = BackgroundType.IMAGE, imageUri = "/data/bg.png", solidColor = 0xFF112233.toInt())
        val copy = bg.copy(type = BackgroundType.TRANSPARENT)
        assertEquals(BackgroundType.TRANSPARENT, copy.type)
        assertEquals("/data/bg.png", copy.imageUri)
        assertEquals(0xFF112233.toInt(), copy.solidColor)
    }
}
