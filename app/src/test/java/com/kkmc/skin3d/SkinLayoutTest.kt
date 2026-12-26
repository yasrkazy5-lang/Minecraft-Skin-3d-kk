package com.kkmc.skin3d

import com.kkmc.skin3d.skin.BodyPart
import com.kkmc.skin3d.skin.Face
import com.kkmc.skin3d.skin.SkinFormat
import com.kkmc.skin3d.skin.SkinLayout
import com.kkmc.skin3d.skin.SkinModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SkinLayoutTest {

    @Test
    fun modernSkinSizeIsAccepted() {
        assertEquals(SkinFormat.MODERN_64x64, SkinLayout.formatForSize(64, 64))
        assertEquals(SkinFormat.LEGACY_64x32, SkinLayout.formatForSize(64, 32))
        assertNull(SkinLayout.formatForSize(128, 128))
        assertNull(SkinLayout.formatForSize(64, 63))
        assertNull(SkinLayout.formatForSize(32, 64))
    }

    @Test
    fun pngSignatureAndSizeAreReadFromHeader() {
        val png = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0, 0, 0, 13, 'I'.code.toByte(), 'H'.code.toByte(), 'D'.code.toByte(), 'R'.code.toByte(),
            0, 0, 0, 64, 0, 0, 0, 64,
        )
        assertEquals(64 to 64, SkinLayout.readPngSize(png))
        val bad = png.copyOf().also { it[1] = 0x00 }
        assertNull(SkinLayout.readPngSize(bad))
        assertNull(SkinLayout.readPngSize(byteArrayOf(1, 2, 3)))
    }

    @Test
    fun headFaceUvMatchesMinecraftUnwrap() {
        // Head base at (0,0), 8x8x8
        val front = SkinLayout.faceUv(0, 0, 8, 8, 8, Face.FRONT)
        assertEquals(8f, front.u0, 0f); assertEquals(8f, front.v0, 0f)
        assertEquals(16f, front.u1, 0f); assertEquals(16f, front.v1, 0f)
        val right = SkinLayout.faceUv(0, 0, 8, 8, 8, Face.RIGHT)
        assertEquals(0f, right.u0, 0f); assertEquals(8f, right.v0, 0f)
        val left = SkinLayout.faceUv(0, 0, 8, 8, 8, Face.LEFT)
        assertEquals(16f, left.u0, 0f)
        val back = SkinLayout.faceUv(0, 0, 8, 8, 8, Face.BACK)
        assertEquals(24f, back.u0, 0f)
        val top = SkinLayout.faceUv(0, 0, 8, 8, 8, Face.TOP)
        assertEquals(8f, top.u0, 0f); assertEquals(0f, top.v0, 0f)
        val bottom = SkinLayout.faceUv(0, 0, 8, 8, 8, Face.BOTTOM)
        assertEquals(16f, bottom.u0, 0f)
    }

    @Test
    fun armAndLegUvRegionsMatchStandardSkinLayout() {
        // Right arm base at (40,16), 4x12x4
        val armFront = SkinLayout.faceUv(40, 16, 4, 12, 4, Face.FRONT)
        assertEquals(44f, armFront.u0, 0f); assertEquals(20f, armFront.v0, 0f)
        assertEquals(48f, armFront.u1, 0f); assertEquals(32f, armFront.v1, 0f)
        // Right leg base at (0,16), 4x12x4
        val legFront = SkinLayout.faceUv(0, 16, 4, 12, 4, Face.FRONT)
        assertEquals(4f, legFront.u0, 0f); assertEquals(20f, legFront.v0, 0f)
        // Left arm base at (32,48)
        val leftArmTop = SkinLayout.faceUv(32, 48, 4, 12, 4, Face.TOP)
        assertEquals(36f, leftArmTop.u0, 0f); assertEquals(48f, leftArmTop.v0, 0f)
    }

    @Test
    fun slimArmFacesUseThreePixelFront() {
        // Slim right arm: (40,16) 3 wide, 4 deep
        val front = SkinLayout.faceUv(40, 16, 3, 12, 4, Face.FRONT)
        assertEquals(44f, front.u0, 0f); assertEquals(47f, front.u1, 0f)
        val left = SkinLayout.faceUv(40, 16, 3, 12, 4, Face.LEFT)
        assertEquals(47f, left.u0, 0f); assertEquals(51f, left.u1, 0f)
        val back = SkinLayout.faceUv(40, 16, 3, 12, 4, Face.BACK)
        assertEquals(51f, back.u0, 0f); assertEquals(54f, back.u1, 0f)
    }

    @Test
    fun limbSlicesSplitTheArmTextureHorizontally() {
        val upper = SkinLayout.faceUvSlice(40, 16, 4, 12, 4, Face.FRONT, 0, 6)!!
        val lower = SkinLayout.faceUvSlice(40, 16, 4, 12, 4, Face.FRONT, 6, 6)!!
        assertEquals(20f, upper.v0, 0f); assertEquals(26f, upper.v1, 0f)
        assertEquals(26f, lower.v0, 0f); assertEquals(32f, lower.v1, 0f)
        // top face exists only on the upper slice, bottom only on the lower slice
        assertNotNull(SkinLayout.faceUvSlice(40, 16, 4, 12, 4, Face.TOP, 0, 6))
        assertNull(SkinLayout.faceUvSlice(40, 16, 4, 12, 4, Face.TOP, 6, 6))
        assertNull(SkinLayout.faceUvSlice(40, 16, 4, 12, 4, Face.BOTTOM, 0, 6))
        assertNotNull(SkinLayout.faceUvSlice(40, 16, 4, 12, 4, Face.BOTTOM, 6, 6))
    }

    @Test
    fun classicModelBuildsAllPartsWithBaseAndOverlayLayers() {
        val boxes = SkinLayout.boxes(SkinModel.CLASSIC)
        val parts = boxes.map { it.part }.toSet()
        assertEquals(BodyPart.values().toSet(), parts)
        // 2 head + 2 body + 4 boxes per limb (upper/lower x base/overlay) x 4 limbs
        assertEquals(2 + 2 + 16, boxes.size)
        assertTrue(boxes.any { it.id == "hat" && it.overlay && it.inflate > 0f })
        assertTrue(boxes.any { it.id == "jacket" && it.overlay })
        // every box has a non-empty UV on its front face
        for (b in boxes) {
            val uv = SkinLayout.faceUvSlice(b.textureU, b.textureV, b.w.toInt(), b.fullH, b.d.toInt(), Face.FRONT, b.rowStart, b.h.toInt())
            assertNotNull("missing front uv for ${b.id}", uv)
            assertTrue(uv!!.u0 >= 0f && uv.u1 <= 64f && uv.v0 >= 0f && uv.v1 <= 64f)
        }
    }

    @Test
    fun slimModelUsesNarrowArms() {
        val boxes = SkinLayout.boxes(SkinModel.SLIM)
        val upperArm = boxes.first { it.id == "leftArmUpper" }
        assertEquals(3f, upperArm.w, 0f)
        val classicArm = SkinLayout.boxes(SkinModel.CLASSIC).first { it.id == "leftArmUpper" }
        assertEquals(4f, classicArm.w, 0f)
        // pivot sits at half an arm width outside the 4 px wide body
        assertEquals(5.5f, SkinLayout.pivot(BodyPart.LEFT_ARM_UPPER, SkinModel.SLIM)[0], 0f)
        assertEquals(6f, SkinLayout.pivot(BodyPart.LEFT_ARM_UPPER, SkinModel.CLASSIC)[0], 0f)
    }

    @Test
    fun slimDetectionUsesEmptyFourthArmColumn() {
        val slim = SkinLayout.detectSlim { x, y -> if (x == 54 || x == 55) 0 else 255 }
        assertTrue(slim)
        val classic = SkinLayout.detectSlim { _, _ -> 255 }
        assertFalse(classic)
    }
}
