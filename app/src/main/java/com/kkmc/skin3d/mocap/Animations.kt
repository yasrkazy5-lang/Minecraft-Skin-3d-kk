package com.kkmc.skin3d.mocap

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Procedural animations for the Animations screen and the Avatar Studio preview.
 * Every animation simply fills an [AvatarPose] as a function of time (seconds), so the
 * same renderer path as live motion capture is used.
 */
object Animations {
    data class AnimInfo(val id: String, val nameEn: String, val nameAr: String)

    val all = listOf(
        AnimInfo("idle", "Idle", "وقوف"),
        AnimInfo("wave", "Wave", "تلويح"),
        AnimInfo("walk", "Walk", "مشي"),
        AnimInfo("run", "Run", "جري"),
        AnimInfo("jump", "Jump", "قفز"),
        AnimInfo("bow", "Bow / Crouch", "انحناء"),
        AnimInfo("look", "Look Around", "نظرة حول"),
        AnimInfo("dance", "Dance", "رقص"),
        AnimInfo("tpose", "T-Pose", "وضع T"),
    )

    fun apply(id: String, pose: AvatarPose, t: Float) {
        pose.reset()
        when (id) {
            "wave" -> {
                val w = sin(t * 7f)
                pose.rShoulderPitch = -0.25f; pose.rShoulderRoll = -2.25f; pose.rElbowPitch = -0.25f
                pose.rShoulderYaw = 0f
                pose.rShoulderRoll += w * 0.32f
                pose.rElbowPitch = (-0.5f + w * 0.45f)
                pose.headRoll = 0.08f * w
                pose.headYaw = -0.15f
                pose.lShoulderRoll = 0.12f
            }
            "walk" -> {
                val p = t * 6.5f
                val s = sin(p)
                pose.lHipPitch = -0.55f * s
                pose.rHipPitch = 0.55f * s
                pose.lKneePitch = maxOf(0f, 0.75f * sin(p + 0.9f) + 0.15f)
                pose.rKneePitch = maxOf(0f, 0.75f * sin(p + PI.toFloat() + 0.9f) + 0.15f)
                pose.lShoulderPitch = 0.45f * s
                pose.rShoulderPitch = -0.45f * s
                pose.lShoulderRoll = 0.1f; pose.rShoulderRoll = -0.1f
                pose.lElbowPitch = -0.25f - 0.2f * maxOf(0f, s)
                pose.rElbowPitch = -0.25f - 0.2f * maxOf(0f, -s)
                pose.rootPitch = 0.08f
                pose.rootOffsetY = 0.5f * abs(cos(p))
                pose.activity = 0.45f
                pose.headPitch = -0.05f
            }
            "run" -> {
                val p = t * 10f
                val s = sin(p)
                pose.lHipPitch = -0.95f * s
                pose.rHipPitch = 0.95f * s
                pose.lKneePitch = maxOf(0f, 1.3f * sin(p + 1.0f) + 0.25f)
                pose.rKneePitch = maxOf(0f, 1.3f * sin(p + PI.toFloat() + 1.0f) + 0.25f)
                pose.lShoulderPitch = 0.85f * s
                pose.rShoulderPitch = -0.85f * s
                pose.lShoulderRoll = 0.15f; pose.rShoulderRoll = -0.15f
                pose.lElbowPitch = -1.25f
                pose.rElbowPitch = -1.25f
                pose.rootPitch = 0.24f
                pose.rootOffsetY = 1.4f * abs(cos(p))
                pose.activity = 1f
                pose.headPitch = -0.2f
            }
            "jump" -> {
                val cycle = 1.6f
                val ph = (t % cycle) / cycle
                when {
                    ph < 0.25f -> { // crouch
                        val k = ph / 0.25f
                        pose.lKneePitch = 1.1f * k; pose.rKneePitch = 1.1f * k
                        pose.lHipPitch = -0.6f * k; pose.rHipPitch = -0.6f * k
                        pose.rootPitch = 0.3f * k
                        pose.rootOffsetY = -1.5f * k
                        pose.lShoulderPitch = 0.7f * k; pose.rShoulderPitch = 0.7f * k
                    }
                    ph < 0.75f -> { // airborne
                        val k = (ph - 0.25f) / 0.5f
                        val up = sin(k * PI.toFloat())
                        pose.rootOffsetY = 11f * up
                        pose.lShoulderRoll = 2.4f * up; pose.rShoulderRoll = -2.4f * up
                        pose.lShoulderPitch = -0.2f; pose.rShoulderPitch = -0.2f
                        pose.lKneePitch = 0.7f * up; pose.rKneePitch = 0.4f * up
                        pose.lHipPitch = -0.35f * up; pose.rHipPitch = 0.25f * up
                        pose.headPitch = -0.25f * up
                    }
                    else -> { // landing
                        val k = 1f - (ph - 0.75f) / 0.25f
                        pose.lKneePitch = 0.9f * k; pose.rKneePitch = 0.9f * k
                        pose.lHipPitch = -0.5f * k; pose.rHipPitch = -0.5f * k
                        pose.rootOffsetY = -1.2f * k
                        pose.rootPitch = 0.2f * k
                    }
                }
                pose.activity = 0.8f
            }
            "bow" -> {
                val k = (0.5f - 0.5f * cos(t * 2.2f)).coerceIn(0f, 1f)
                pose.rootPitch = 0.85f * k
                pose.lKneePitch = 0.5f * k; pose.rKneePitch = 0.5f * k
                pose.rootOffsetY = -1.2f * k
                pose.headPitch = -0.35f * k
                pose.lShoulderPitch = -0.35f * k; pose.rShoulderPitch = -0.35f * k
                pose.crouch = k
            }
            "look" -> {
                pose.headYaw = 0.65f * sin(t * 1.3f)
                pose.headPitch = 0.25f * sin(t * 2.1f)
                pose.headRoll = 0.12f * sin(t * 1.7f)
                pose.lookX = sin(t * 1.3f + 0.5f)
                pose.lookY = 0.6f * sin(t * 2.1f)
                val blinkPhase = (t % 3.4f)
                val b = if (blinkPhase < 0.16f) sin(blinkPhase / 0.16f * PI.toFloat()) else 0f
                pose.blinkL = b; pose.blinkR = b
                pose.rootYaw = 0.25f * sin(t * 0.55f)
            }
            "dance" -> {
                val p = t * 5.5f
                pose.rootYaw = 0.5f * sin(p * 0.5f)
                pose.rootRoll = 0.12f * sin(p)
                pose.rootOffsetY = 1.5f * abs(sin(p))
                pose.lShoulderPitch = -1.9f * (0.5f + 0.5f * sin(p))
                pose.rShoulderPitch = -1.9f * (0.5f + 0.5f * sin(p + PI.toFloat()))
                pose.lShoulderRoll = 0.6f + 0.4f * sin(p * 2f)
                pose.rShoulderRoll = -0.6f - 0.4f * sin(p * 2f)
                pose.lElbowPitch = -1.2f * (0.5f + 0.5f * cos(p))
                pose.rElbowPitch = -1.2f * (0.5f + 0.5f * cos(p + PI.toFloat()))
                pose.lKneePitch = 0.45f * (0.5f + 0.5f * sin(p))
                pose.rKneePitch = 0.45f * (0.5f + 0.5f * sin(p + PI.toFloat()))
                pose.headRoll = 0.2f * sin(p)
                pose.headYaw = 0.3f * sin(p * 0.5f)
                for (i in 0 until 15) { pose.leftHand.fingers[i] = 0.25f + 0.2f * sin(p); pose.rightHand.fingers[i] = 0.25f + 0.2f * sin(p) }
            }
            "tpose" -> {
                pose.lShoulderRoll = 1.5708f
                pose.rShoulderRoll = -1.5708f
                pose.lShoulderPitch = 0f; pose.rShoulderPitch = 0f
            }
            else -> { // idle breathing
                val b = sin(t * 1.6f)
                pose.headPitch = 0.03f * b
                pose.lShoulderRoll = 0.07f + 0.02f * b
                pose.rShoulderRoll = -0.07f - 0.02f * b
                pose.rootOffsetY = 0.15f * b
                pose.lookX = 0.35f * sin(t * 0.6f)
                pose.lookY = 0.15f * sin(t * 0.9f)
                val blinkPhase = (t % 3.1f)
                val bl = if (blinkPhase < 0.15f) sin(blinkPhase / 0.15f * PI.toFloat()) else 0f
                pose.blinkL = bl; pose.blinkR = bl
            }
        }
    }
}
