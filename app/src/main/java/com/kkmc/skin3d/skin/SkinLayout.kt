package com.kkmc.skin3d.skin

/**
 * Pure description of the Minecraft skin texture layout (standard 64x64 layout).
 * No Android types are used here so the layout can be unit tested on the JVM.
 */
enum class SkinModel { CLASSIC, SLIM }

enum class SkinFormat { LEGACY_64x32, MODERN_64x64 }

enum class Face { FRONT, BACK, RIGHT, LEFT, TOP, BOTTOM }

/** Rigid segments of the avatar. Arms split at the elbow, legs split at the knee. */
enum class BodyPart {
    HEAD, BODY,
    LEFT_ARM_UPPER, LEFT_ARM_LOWER, RIGHT_ARM_UPPER, RIGHT_ARM_LOWER,
    LEFT_LEG_UPPER, LEFT_LEG_LOWER, RIGHT_LEG_UPPER, RIGHT_LEG_LOWER,
}

/** UV rectangle in skin pixels (top-left origin, v grows down). */
data class UvRect(val u0: Float, val v0: Float, val u1: Float, val v1: Float) {
    val width: Float get() = u1 - u0
    val height: Float get() = v1 - v0
}

/**
 * A cuboid of the avatar. Sizes are Minecraft pixels (1 px = 1 model unit).
 * [ox],[oy],[oz] is the minimum corner relative to the segment pivot (Y up, +Z = character front).
 * [fullH] and [rowStart] describe which rows of a taller texture box this segment uses (limb splits).
 */
data class BoxGeometry(
    val id: String,
    val part: BodyPart,
    val ox: Float,
    val oy: Float,
    val oz: Float,
    val w: Float,
    val h: Float,
    val d: Float,
    val inflate: Float,
    val overlay: Boolean,
    val textureU: Int,
    val textureV: Int,
    val fullH: Int = h.toInt(),
    val rowStart: Int = 0,
)

/** Pivot of each segment in model space, relative to the feet centre (Y up). */
object Rig {
    const val MODEL_HEIGHT = 32f
    const val HEAD_PIVOT_Y = 24f
    const val BODY_PIVOT_Y = 12f
    const val SHOULDER_Y = 24f
    const val HIP_Y = 12f
    const val ELBOW_DROP = 6f
    const val KNEE_DROP = 6f

    fun armWidth(model: SkinModel): Float = if (model == SkinModel.SLIM) 3f else 4f
    fun headPivot() = floatArrayOf(0f, HEAD_PIVOT_Y, 0f)
    fun bodyPivot() = floatArrayOf(0f, BODY_PIVOT_Y, 0f)
    fun leftArmPivot(armWidth: Float) = floatArrayOf(4f + armWidth / 2f, SHOULDER_Y, 0f)
    fun rightArmPivot(armWidth: Float) = floatArrayOf(-(4f + armWidth / 2f), SHOULDER_Y, 0f)
    fun leftLegPivot() = floatArrayOf(2f, HIP_Y, 0f)
    fun rightLegPivot() = floatArrayOf(-2f, HIP_Y, 0f)
}

object SkinLayout {
    const val TEXTURE_SIZE = 64
    const val LEGACY_TEXTURE_HEIGHT = 32
    /** Height of arm / leg segments (upper and lower halves). */
    const val LIMB_SEGMENT = 6

    /** Returns the UV rectangle of one face of a box that starts at (originU, originV) on the skin sheet. */
    fun faceUv(originU: Int, originV: Int, w: Int, h: Int, d: Int, face: Face): UvRect {
        val u = originU.toFloat()
        val v = originV.toFloat()
        val wf = w.toFloat()
        val hf = h.toFloat()
        val df = d.toFloat()
        return when (face) {
            Face.RIGHT -> UvRect(u, v + df, u + df, v + df + hf)
            Face.FRONT -> UvRect(u + df, v + df, u + df + wf, v + df + hf)
            Face.LEFT -> UvRect(u + df + wf, v + df, u + 2 * df + wf, v + df + hf)
            Face.BACK -> UvRect(u + 2 * df + wf, v + df, u + 2 * df + 2 * wf, v + df + hf)
            Face.TOP -> UvRect(u + df, v, u + df + wf, v + df)
            Face.BOTTOM -> UvRect(u + df + wf, v, u + 2 * df + wf, v + df)
        }
    }

    /**
     * UV rectangle for a vertical slice [rowStart, rowStart+rows) of a taller box (w x fullH x d).
     * Top face exists only for the first slice, bottom face only for the last slice; other faces return null.
     */
    fun faceUvSlice(
        originU: Int, originV: Int, w: Int, fullH: Int, d: Int, face: Face, rowStart: Int, rows: Int,
    ): UvRect? {
        val full = faceUv(originU, originV, w, fullH, d, face)
        return when (face) {
            Face.RIGHT, Face.FRONT, Face.LEFT, Face.BACK ->
                if (face == Face.RIGHT || face == Face.LEFT) {
                    UvRect(full.u0, full.v0 + rowStart, full.u1, full.v0 + rowStart + rows)
                } else {
                    UvRect(full.u0, full.v0 + rowStart, full.u1, full.v0 + rowStart + rows)
                }
            Face.TOP -> if (rowStart == 0) full else null
            Face.BOTTOM -> if (rowStart + rows == fullH) full else null
        }
    }

    /** All boxes (base layers and outer layers) of the avatar for the given model. */
    fun boxes(model: SkinModel): List<BoxGeometry> {
        val aw = Rig.armWidth(model)
        val hat = 0.5f
        val layer = 0.25f
        val halfAw = aw / 2f
        val seg = LIMB_SEGMENT
        val out = ArrayList<BoxGeometry>()
        // Head (pivot at neck, box occupies y 0..8 above the pivot)
        out += BoxGeometry("head", BodyPart.HEAD, -4f, 0f, -4f, 8f, 8f, 8f, 0f, false, 0, 0)
        out += BoxGeometry("hat", BodyPart.HEAD, -4f, 0f, -4f, 8f, 8f, 8f, hat, true, 32, 0)
        // Body (pivot at waist, box occupies y 0..12)
        out += BoxGeometry("body", BodyPart.BODY, -4f, 0f, -2f, 8f, 12f, 4f, 0f, false, 16, 16)
        out += BoxGeometry("jacket", BodyPart.BODY, -4f, 0f, -2f, 8f, 12f, 4f, layer, true, 16, 32)

        fun limbs(prefix: String, partUp: BodyPart, partLow: BodyPart, baseU: Int, baseV: Int, overU: Int, overV: Int, w: Float) {
            out += BoxGeometry("${prefix}Upper", partUp, -halfAw, -seg.toFloat(), -2f, w, seg.toFloat(), 4f, 0f, false, baseU, baseV, 12, 0)
            out += BoxGeometry("${prefix}Lower", partLow, -halfAw, -seg.toFloat(), -2f, w, seg.toFloat(), 4f, 0f, false, baseU, baseV, 12, seg)
            out += BoxGeometry("${prefix}UpperOver", partUp, -halfAw, -seg.toFloat(), -2f, w, seg.toFloat(), 4f, layer, true, overU, overV, 12, 0)
            out += BoxGeometry("${prefix}LowerOver", partLow, -halfAw, -seg.toFloat(), -2f, w, seg.toFloat(), 4f, layer, true, overU, overV, 12, seg)
        }
        // Arms: right arm (model -X) texture origins 40,16 / overlay 40,32; left arm 32,48 / 48,48
        limbs("rightArm", BodyPart.RIGHT_ARM_UPPER, BodyPart.RIGHT_ARM_LOWER, 40, 16, 40, 32, aw)
        limbs("leftArm", BodyPart.LEFT_ARM_UPPER, BodyPart.LEFT_ARM_LOWER, 32, 48, 48, 48, aw)
        // Legs: right leg 0,16 / overlay 0,32 ; left leg 16,48 / overlay 0,48
        limbs("rightLeg", BodyPart.RIGHT_LEG_UPPER, BodyPart.RIGHT_LEG_LOWER, 0, 16, 0, 32, 4f)
        limbs("leftLeg", BodyPart.LEFT_LEG_UPPER, BodyPart.LEFT_LEG_LOWER, 16, 48, 0, 48, 4f)
        return out
    }

    /** Pivot in model space for the root of each limb segment. Lower segments are children of the upper ones. */
    fun pivot(part: BodyPart, model: SkinModel): FloatArray {
        val aw = Rig.armWidth(model)
        return when (part) {
            BodyPart.HEAD -> Rig.headPivot()
            BodyPart.BODY -> Rig.bodyPivot()
            BodyPart.LEFT_ARM_UPPER, BodyPart.LEFT_ARM_LOWER -> Rig.leftArmPivot(aw)
            BodyPart.RIGHT_ARM_UPPER, BodyPart.RIGHT_ARM_LOWER -> Rig.rightArmPivot(aw)
            BodyPart.LEFT_LEG_UPPER, BodyPart.LEFT_LEG_LOWER -> Rig.leftLegPivot()
            BodyPart.RIGHT_LEG_UPPER, BodyPart.RIGHT_LEG_LOWER -> Rig.rightLegPivot()
        }
    }

    /**
     * Heuristic used to detect slim (Alex) skins in "auto" mode.
     * Slim arm textures leave the 4th pixel column of the arm strip empty.
     * [alphaAt] returns the alpha (0..255) of a skin pixel.
     */
    fun detectSlim(alphaAt: (Int, Int) -> Int): Boolean {
        val samples = listOf(54 to 20, 54 to 21, 54 to 25, 54 to 31, 55 to 20, 55 to 25)
        return samples.all { (x, y) -> alphaAt(x, y) == 0 }
    }

    /** Reads the PNG signature and IHDR to get width/height without decoding pixels. */
    fun readPngSize(bytes: ByteArray): Pair<Int, Int>? {
        if (bytes.size < 24) return null
        val sig = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        for (i in sig.indices) if (bytes[i] != sig[i]) return null
        if (bytes[12] != 'I'.code.toByte() || bytes[13] != 'H'.code.toByte() ||
            bytes[14] != 'D'.code.toByte() || bytes[15] != 'R'.code.toByte()
        ) return null
        fun i32(o: Int) = ((bytes[o].toInt() and 0xFF) shl 24) or ((bytes[o + 1].toInt() and 0xFF) shl 16) or
            ((bytes[o + 2].toInt() and 0xFF) shl 8) or (bytes[o + 3].toInt() and 0xFF)
        return i32(16) to i32(20)
    }

    /** Classifies a PNG skin by its dimensions. Returns null when the size is not a valid Minecraft skin. */
    fun formatForSize(w: Int, h: Int): SkinFormat? = when {
        w == 64 && h == 64 -> SkinFormat.MODERN_64x64
        w == 64 && h == 32 -> SkinFormat.LEGACY_64x32
        else -> null
    }
}
