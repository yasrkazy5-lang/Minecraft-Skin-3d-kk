package com.kkmc.skin3d.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import com.kkmc.skin3d.mocap.AvatarPose
import com.kkmc.skin3d.skin.BodyPart
import com.kkmc.skin3d.skin.BoxGeometry
import com.kkmc.skin3d.skin.Face
import com.kkmc.skin3d.skin.SkinLayout
import com.kkmc.skin3d.skin.SkinModel
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * OpenGL ES 2.0 renderer for the blocky Minecraft avatar.
 *
 * - Skin boxes are built from [SkinLayout] with nearest-neighbour filtering (crisp pixel art).
 * - Outer layers (hat, jacket, sleeves, pants) are drawn as inflated alpha-blended boxes.
 * - Arms and legs are split into two segments so elbows and knees can bend.
 * - Lighting is computed per pixel from the face normal; a light "flat" mode exists for weak devices.
 * - The eyes are separate quads on the face so they can look around and blink. The mouth is texture only.
 * - Backgrounds: camera (OES texture), chroma green, transparent, gallery image, solid colour.
 * - Small finger boxes (coloured from the hand pixels of the skin) follow the finger curls.
 */
class AvatarRenderer {
    private var avatarProg = 0
    private var texProg = 0
    private var oesProg = 0

    // avatar program
    private var aMvp = 0; private var aModel = 0; private var aTex = 0; private var aNormalMat = 0
    private var aLightDir = 0; private var aAmbient = 0; private var aDiffuse = 0; private var aUseLight = 0
    // texture program
    private var tMvp = 0; private var tUvScale = 0; private var tUvOffset = 0; private var tTex = 0; private var tColor = 0
    // oes program
    private var oMvp = 0; private var oTexMatrix = 0; private var oUvScale = 0; private var oUvOffset = 0; private var oTex = 0; private var oMirror = 0

    private class Mesh(val vbo: Int, val count: Int, val part: BodyPart, val overlay: Boolean)

    private val meshes = ArrayList<Mesh>()
    private var builtModel: SkinModel? = null
    private var skinTex = 0
    private var bgTex = 0
    private var shadowTex = 0
    private var handTex = 0
    private var whiteTex = 0
    private var checkerTex = 0
    private var oesTex = 0
    var surfaceTexture: SurfaceTexture? = null
        private set
    @Volatile var cameraFrameNew = false
    private var hasCameraFrame = false
    private var ownsCameraTexture = true
    private val texMatrix = FloatArray(16)
    private var bgAspect = 1f

    private val quadBuf: FloatBuffer = ByteBuffer.allocateDirect(6 * 5 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val scratchPose = AvatarPose()
    private val identity = Mat4.identity()

    private val handColor = floatArrayOf(0.8f, 0.66f, 0.52f, 1f)
    private val eyePadColor = floatArrayOf(0.8f, 0.6f, 0.48f, 1f)
    private val eyeLidColor = floatArrayOf(0.3f, 0.22f, 0.16f, 1f)

    fun init() {
        avatarProg = buildProgram(AVATAR_VS, AVATAR_FS, hasNormal = true)
        aMvp = GLES20.glGetUniformLocation(avatarProg, "uMvp")
        aModel = GLES20.glGetUniformLocation(avatarProg, "uModel")
        aNormalMat = GLES20.glGetUniformLocation(avatarProg, "uNormalMat")
        aTex = GLES20.glGetUniformLocation(avatarProg, "uTex")
        aLightDir = GLES20.glGetUniformLocation(avatarProg, "uLightDir")
        aAmbient = GLES20.glGetUniformLocation(avatarProg, "uAmbient")
        aDiffuse = GLES20.glGetUniformLocation(avatarProg, "uDiffuse")
        aUseLight = GLES20.glGetUniformLocation(avatarProg, "uUseLight")

        texProg = buildProgram(TEX_VS, TEX_FS, hasNormal = false)
        tMvp = GLES20.glGetUniformLocation(texProg, "uMvp")
        tUvScale = GLES20.glGetUniformLocation(texProg, "uUvScale")
        tUvOffset = GLES20.glGetUniformLocation(texProg, "uUvOffset")
        tTex = GLES20.glGetUniformLocation(texProg, "uTex")
        tColor = GLES20.glGetUniformLocation(texProg, "uColor")

        oesProg = buildProgram(OES_VS, OES_FS, hasNormal = false)
        oMvp = GLES20.glGetUniformLocation(oesProg, "uMvp")
        oTexMatrix = GLES20.glGetUniformLocation(oesProg, "uTexMatrix")
        oUvScale = GLES20.glGetUniformLocation(oesProg, "uUvScale")
        oUvOffset = GLES20.glGetUniformLocation(oesProg, "uUvOffset")
        oTex = GLES20.glGetUniformLocation(oesProg, "uTex")
        oMirror = GLES20.glGetUniformLocation(oesProg, "uMirror")

        shadowTex = createShadowTexture()
        whiteTex = createSolidTexture(255, 255, 255, 255)
        checkerTex = createCheckerTexture()
        buildMeshes(SkinModel.CLASSIC)
    }

    // ------------------------------------------------------------------ skin / textures

    fun setSkin(bitmap: Bitmap, model: SkinModel) {
        val bmp = if (bitmap.config == Bitmap.Config.ARGB_8888) bitmap else bitmap.copy(Bitmap.Config.ARGB_8888, false)
        if (skinTex == 0) skinTex = createEmptyTexture()
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, skinTex)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
        if (builtModel != model) buildMeshes(model)
        sampleSkinColors(bmp)
        if (handTex == 0) handTex = createSolidTexture(
            (handColor[0] * 255).toInt(), (handColor[1] * 255).toInt(), (handColor[2] * 255).toInt(), 255)
        else updateSolidTexture(handTex, handColor)
        if (bmp !== bitmap) bmp.recycle()
    }

    /** Uploads a background image (already scaled). Keeps its aspect for cover-cropping. */
    fun setBackgroundImage(bitmap: Bitmap?) {
        if (bitmap == null) return
        if (bgTex == 0) bgTex = createEmptyTexture()
        val bmp = if (bitmap.config == Bitmap.Config.ARGB_8888) bitmap else bitmap.copy(Bitmap.Config.ARGB_8888, false)
        bgAspect = bmp.width.toFloat() / bmp.height.coerceAtLeast(1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, bgTex)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
        if (bmp !== bitmap) bmp.recycle()
    }

    /** Creates the external OES texture used as camera background and the attached SurfaceTexture. */
    fun ensureCameraTexture(): SurfaceTexture {
        surfaceTexture?.let { return it }
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        oesTex = ids[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTex)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        val st = SurfaceTexture(oesTex)
        surfaceTexture = st
        return st
    }

    /** Call on the GL thread when a new camera frame arrived. Returns true when the camera image can be drawn. */
    fun updateCameraFrame(): Boolean {
        val st = surfaceTexture ?: return false
        if (cameraFrameNew) {
            cameraFrameNew = false
            try {
                st.updateTexImage()
                st.getTransformMatrix(texMatrix)
                hasCameraFrame = true
            } catch (e: Exception) {
                return hasCameraFrame
            }
        }
        return hasCameraFrame
    }

    /** GL texture id of the external OES camera texture (0 when no camera is attached). */
    val cameraTextureId: Int get() = oesTex

    /** Lets a second renderer (video recorder, shared EGL context) draw the same camera texture. */
    fun adoptCameraTexture(other: AvatarRenderer) {
        if (other.oesTex != 0) {
            oesTex = other.oesTex
            ownsCameraTexture = false
        }
    }

    /** Copies the newest camera transform matrix / frame flag from the preview renderer. */
    fun syncCameraState(other: AvatarRenderer) {
        if (other.hasCameraFrame) {
            hasCameraFrame = true
            System.arraycopy(other.texMatrix, 0, texMatrix, 0, 16)
        }
    }

    fun clearCameraState() {
        hasCameraFrame = false
        cameraFrameNew = false
    }

    private fun sampleSkinColors(bmp: Bitmap) {
        fun avg(x0: Int, y0: Int, x1: Int, y1: Int, out: FloatArray) {
            var r = 0f; var g = 0f; var b = 0f; var n = 0f
            for (y in y0..y1) for (x in x0..x1) {
                if (x !in 0 until bmp.width || y !in 0 until bmp.height) continue
                val c = bmp.getPixel(x, y)
                val al = (c ushr 24) and 0xFF
                if (al < 40) continue
                r += ((c shr 16) and 0xFF) / 255f; g += ((c shr 8) and 0xFF) / 255f; b += (c and 0xFF) / 255f; n += 1f
            }
            if (n > 0f) { out[0] = r / n; out[1] = g / n; out[2] = b / n }
        }
        avg(44, 29, 46, 31, handColor)
        avg(8, 10, 15, 11, eyePadColor)
        avg(8, 8, 15, 9, eyeLidColor)
    }

    // ------------------------------------------------------------------ meshes

    private fun buildMeshes(model: SkinModel) {
        for (m in meshes) GLES20.glDeleteBuffers(1, intArrayOf(m.vbo), 0)
        meshes.clear()
        for (box in SkinLayout.boxes(model)) {
            val data = buildBoxVertices(box)
            if (data.isEmpty()) continue
            val buf = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            buf.put(data).position(0)
            val ids = IntArray(1)
            GLES20.glGenBuffers(1, ids, 0)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, ids[0])
            GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, data.size * 4, buf, GLES20.GL_STATIC_DRAW)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
            meshes.add(Mesh(ids[0], data.size / 8, box.part, box.overlay))
        }
        builtModel = model
    }

    /** Builds interleaved [px,py,pz, nx,ny,nz, u,v] triangles for all faces of a box. */
    private fun buildBoxVertices(box: BoxGeometry): FloatArray {
        val inf = box.inflate
        val x0 = box.ox - inf; val x1 = box.ox + box.w + inf
        val y0 = box.oy - inf; val y1 = box.oy + box.h + inf
        val z0 = box.oz - inf; val z1 = box.oz + box.d + inf
        val w = box.w.toInt(); val d = box.d.toInt()
        val rows = box.h.toInt()
        val out = ArrayList<Float>(6 * 6 * 8)
        val s = SkinLayout.TEXTURE_SIZE.toFloat()

        fun slice(face: Face) = SkinLayout.faceUvSlice(box.textureU, box.textureV, w, box.fullH, d, face, box.rowStart, rows)

        fun quad(nx: Float, ny: Float, nz: Float, uv: com.kkmc.skin3d.skin.UvRect?, c: FloatArray) {
            if (uv == null) return
            val u0 = uv.u0 / s; val v0 = uv.v0 / s; val u1 = uv.u1 / s; val v1 = uv.v1 / s
            // c = TL, BL, BR, TR  (x,y,z each)
            val uvData = floatArrayOf(u0, v0, u0, v1, u1, v1, u1, v0)
            for (i in intArrayOf(0, 1, 2, 0, 2, 3)) {
                out.add(c[i * 3]); out.add(c[i * 3 + 1]); out.add(c[i * 3 + 2])
                out.add(nx); out.add(ny); out.add(nz)
                out.add(uvData[i * 2]); out.add(uvData[i * 2 + 1])
            }
        }

        // FRONT (+Z)
        quad(0f, 0f, 1f, slice(Face.FRONT), floatArrayOf(
            x0, y1, z1, x0, y0, z1, x1, y0, z1, x1, y1, z1))
        // BACK (-Z)
        quad(0f, 0f, -1f, slice(Face.BACK), floatArrayOf(
            x1, y1, z0, x1, y0, z0, x0, y0, z0, x0, y1, z0))
        // RIGHT (+X)
        quad(1f, 0f, 0f, slice(Face.RIGHT), floatArrayOf(
            x1, y1, z1, x1, y0, z1, x1, y0, z0, x1, y1, z0))
        // LEFT (-X)
        quad(-1f, 0f, 0f, slice(Face.LEFT), floatArrayOf(
            x0, y1, z0, x0, y0, z0, x0, y0, z1, x0, y1, z1))
        // TOP (+Y)
        quad(0f, 1f, 0f, slice(Face.TOP), floatArrayOf(
            x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0))
        // BOTTOM (-Y)
        quad(0f, -1f, 0f, slice(Face.BOTTOM), floatArrayOf(
            x0, y0, z1, x0, y0, z0, x1, y0, z0, x1, y0, z1))
        return out.toFloatArray()
    }

    // ------------------------------------------------------------------ drawing

    /** Renders one frame. [width]/[height] are the viewport size in pixels. */
    fun draw(width: Int, height: Int, scene: SceneState, timeSec: Float) {
        if (width <= 0 || height <= 0) return
        scene.snapshotPose(scratchPose)
        val pose = scratchPose
        val bg = scene.background
        val aspect = width.toFloat() / height.toFloat()

        GLES20.glViewport(0, 0, width, height)
        drawBackground(bg, width, height, scene, aspect)

        // ---------- avatar
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthFunc(GLES20.GL_LEQUAL)
        GLES20.glDepthMask(true)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glDisable(GLES20.GL_CULL_FACE)
        GLES20.glClear(GLES20.GL_DEPTH_BUFFER_BIT)

        val proj = Mat4.perspective(38f, aspect, 1f, 400f)
        val view: FloatArray
        if (scene.mode == SceneMode.STUDIO) {
            val yaw = Math.toRadians(scene.orbitYawDeg.toDouble()).toFloat()
            val pitch = Math.toRadians(scene.orbitPitchDeg.toDouble()).toFloat()
            val dist = 68f / max(0.3f, scene.zoom)
            val target = floatArrayOf(0f, 16.5f, 0f)
            val eye = floatArrayOf(
                target[0] + dist * cos(pitch) * sin(yaw),
                target[1] - dist * sin(pitch),
                target[2] + dist * cos(pitch) * cos(yaw),
            )
            view = Mat4.lookAt(eye, target, floatArrayOf(0f, 1f, 0f))
        } else {
            val dist = 62f * max(1f, aspect) / max(0.3f, scene.zoom)
            view = Mat4.lookAt(floatArrayOf(0f, 17.5f, dist), floatArrayOf(0f, 16.4f, 0f), floatArrayOf(0f, 1f, 0f))
        }
        val vp = Mat4.multiply(proj, view)

        // root / torso transforms
        val aw = if (scene.skinModel == SkinModel.SLIM) 3f else 4f
        val root = Mat4.multiply(
            Mat4.translation(pose.rootOffsetX, pose.rootOffsetY, pose.rootOffsetZ),
            Mat4.joint(pose.rootPitch * 0.55f, pose.rootYaw, pose.rootRoll * 0.55f),
        )
        val torso = Mat4.multiply(
            Mat4.multiply(root, Mat4.translation(0f, 12f, 0f)),
            Mat4.joint(pose.rootPitch * 0.45f, 0f, pose.rootRoll * 0.45f),
        )
        val headM = Mat4.multiply(
            Mat4.multiply(torso, Mat4.translation(0f, 12f, 0f)),
            Mat4.joint(pose.headPitch, pose.headYaw, pose.headRoll),
        )

        fun armUpper(left: Boolean, pitch: Float, yaw: Float, roll: Float): FloatArray {
            val x = if (left) 4f + aw / 2f else -(4f + aw / 2f)
            return Mat4.multiply(
                Mat4.multiply(torso, Mat4.translation(x, 12f, 0f)),
                Mat4.joint(pitch, yaw, roll),
            )
        }
        fun lower(parent: FloatArray, pitch: Float): FloatArray =
            Mat4.multiply(Mat4.multiply(parent, Mat4.translation(0f, -6f, 0f)), Mat4.joint(pitch, 0f, 0f))

        val lArmUp = armUpper(true, pose.lShoulderPitch, pose.lShoulderYaw, pose.lShoulderRoll)
        val lArmLow = lower(lArmUp, pose.lElbowPitch)
        val rArmUp = armUpper(false, pose.rShoulderPitch, pose.rShoulderYaw, pose.rShoulderRoll)
        val rArmLow = lower(rArmUp, pose.rElbowPitch)
        val lLegUp = Mat4.multiply(Mat4.multiply(root, Mat4.translation(2f, 12f, 0f)), Mat4.joint(pose.lHipPitch, pose.lHipYaw, pose.lHipRoll))
        val lLegLow = lower(lLegUp, pose.lKneePitch)
        val rLegUp = Mat4.multiply(Mat4.multiply(root, Mat4.translation(-2f, 12f, 0f)), Mat4.joint(pose.rHipPitch, pose.rHipYaw, pose.rHipRoll))
        val rLegLow = lower(rLegUp, pose.rKneePitch)
        val lWrist = Mat4.multiply(lArmLow, Mat4.translation(0f, -6f, 0f))
        val rWrist = Mat4.multiply(rArmLow, Mat4.translation(0f, -6f, 0f))

        fun partMatrix(part: BodyPart): FloatArray = when (part) {
            BodyPart.HEAD -> headM
            BodyPart.BODY -> torso
            BodyPart.LEFT_ARM_UPPER -> lArmUp
            BodyPart.LEFT_ARM_LOWER -> lArmLow
            BodyPart.RIGHT_ARM_UPPER -> rArmUp
            BodyPart.RIGHT_ARM_LOWER -> rArmLow
            BodyPart.LEFT_LEG_UPPER -> lLegUp
            BodyPart.LEFT_LEG_LOWER -> lLegLow
            BodyPart.RIGHT_LEG_UPPER -> rLegUp
            BodyPart.RIGHT_LEG_LOWER -> rLegLow
        }

        // ---------- ground shadow blob (before the avatar, blended, no depth write)
        if (scene.showGroundShadow) {
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            GLES20.glDepthMask(false)
            val shadowModel = Mat4.multiply(Mat4.translation(pose.rootOffsetX * 0.5f, 0.03f, 0f), Mat4.scaling(1f, 1f, 1f))
            drawQuad(vp, shadowModel, -15f, -11f, 15f, 11f, 0f, shadowTex, 0f, 0f, 1f, 1f, floatArrayOf(0f, 0f, 0f, 0.5f), rotationX90 = true)
            GLES20.glDepthMask(true)
            GLES20.glDisable(GLES20.GL_BLEND)
        }

        // ---------- avatar body (base layers, then overlays)
        if (skinTex != 0) {
            GLES20.glUseProgram(avatarProg)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, skinTex)
            GLES20.glUniform1i(aTex, 0)
            GLES20.glUniform3f(aLightDir, -0.35f, 0.8f, 0.55f)
            GLES20.glUniform1f(aAmbient, 0.66f * scene.lightIntensity)
            GLES20.glUniform1f(aDiffuse, 0.40f * if (scene.shadowsOnAvatar) 1f else 0.6f)
            GLES20.glUniform1f(aUseLight, if (scene.highQuality) 1f else 0f)
            for (pass in 0..1) {
                if (pass == 1) {
                    GLES20.glEnable(GLES20.GL_BLEND)
                    GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
                    GLES20.glDepthMask(true)
                }
                for (m in meshes) {
                    if ((pass == 1) != m.overlay) continue
                    val partM = partMatrix(m.part)
                    val mvp = Mat4.multiply(vp, partM)
                    drawMesh(m, mvp, partM)
                }
            }
            GLES20.glDisable(GLES20.GL_BLEND)

            // ---------- fingers
            if (scene.fingersEnabled) {
                GLES20.glUseProgram(texProg)
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, if (handTex != 0) handTex else whiteTex)
                GLES20.glUniform1i(tTex, 0)
                GLES20.glUniform2f(tUvScale, 1f, 1f)
                GLES20.glUniform2f(tUvOffset, 0f, 0f)
                GLES20.glUniform4f(tColor, 1f, 1f, 1f, 1f)
                GLES20.glEnable(GLES20.GL_BLEND)
                GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
                drawHand(vp, lWrist, pose.leftHand.fingers, left = true, aw = aw)
                drawHand(vp, rWrist, pose.rightHand.fingers, left = false, aw = aw)
                GLES20.glDisable(GLES20.GL_BLEND)
            }

            // ---------- animated eyes (mouth stays untouched in the face texture)
            if (scene.eyeAnimation) {
                drawEyes(vp, headM, pose)
            }
        }

        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDisable(GLES20.GL_BLEND)
    }

    private fun drawMesh(mesh: Mesh, mvp: FloatArray, modelM: FloatArray) {
        GLES20.glUniformMatrix4fv(aMvp, 1, false, mvp, 0)
        GLES20.glUniformMatrix4fv(aModel, 1, false, modelM, 0)
        GLES20.glUniformMatrix3fv(aNormalMat, 1, false, mat3Of(modelM), 0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, mesh.vbo)
        val stride = 8 * 4
        GLES20.glEnableVertexAttribArray(0)
        GLES20.glVertexAttribPointer(0, 3, GLES20.GL_FLOAT, false, stride, 0)
        GLES20.glEnableVertexAttribArray(1)
        GLES20.glVertexAttribPointer(1, 3, GLES20.GL_FLOAT, false, stride, 3 * 4)
        GLES20.glEnableVertexAttribArray(2)
        GLES20.glVertexAttribPointer(2, 2, GLES20.GL_FLOAT, false, stride, 6 * 4)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, mesh.count)
        GLES20.glDisableVertexAttribArray(0)
        GLES20.glDisableVertexAttribArray(1)
        GLES20.glDisableVertexAttribArray(2)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
    }

    // ------------------------------------------------------------------ fingers

    private fun drawHand(vp: FloatArray, wristM: FloatArray, fingers: FloatArray, left: Boolean, aw: Float) {
        val spacing = aw / 5f
        val sign = if (left) -1f else 1f // thumb is on the inner side (towards the body)
        val base = Mat4.multiply(vp, wristM)
        for (i in 0..4) {
            val fx = sign * (2f - i) * spacing
            var m = Mat4.multiply(base, Mat4.translation(fx, 0.15f, 0.2f))
            var parent = mat3Of(m)
            for (seg in 0..2) {
                val curl = fingers[i * 3 + seg].coerceIn(0f, 1f)
                val angle = -curl * 1.35f
                if (seg > 0) {
                    m = Mat4.multiply(m, Mat4.multiply(Mat4.translation(0f, -segLen(seg - 1), 0f), Mat4.joint(angle, 0f, 0f)))
                } else {
                    m = Mat4.multiply(m, Mat4.joint(angle, 0f, 0f))
                }
                parent = mat3Of(m)
                // finger box: x,z in [-t/2, t/2], y from 0 down to -len
                val t = (spacing * 0.82f).coerceAtLeast(0.45f)
                val len = segLen(seg)
                drawBox(m, t, len, t * 1.05f)
            }
        }
    }

    private fun segLen(seg: Int): Float = when (seg) {
        0 -> 0.85f
        1 -> 0.7f
        else -> 0.62f
    }

    /** 3x3 rotation of a 4x4 model matrix (row-major array of 9). */
    private fun mat3Of(m: FloatArray): FloatArray =
        floatArrayOf(m[0], m[1], m[2], m[4], m[5], m[6], m[8], m[9], m[10])

    private fun drawBox(modelM: FloatArray, w: Float, h: Float, d: Float) {
        // uses texProg; vertices in model space, 6 faces
        val x0 = -w / 2f; val x1 = w / 2f; val y1 = 0f; val y0 = -h; val z0 = -d / 2f; val z1 = d / 2f
        drawQuadMat(modelM, x0, y1, z1, x1, y0, z1, 0f, 0f, 1f, 1f, rotation = 0)
        drawQuadMat(modelM, x1, y1, z0, x0, y0, z0, 0f, 0f, 1f, 1f, rotation = 0)
        drawQuadMat(modelM, x1, y1, z1, x1, y0, z0, 0f, 0f, 1f, 1f, rotation = 0)
        drawQuadMat(modelM, x0, y1, z0, x0, y0, z1, 0f, 0f, 1f, 1f, rotation = 0)
        drawQuadMat(modelM, x0, y1, z0, x1, y1, z1, 0f, 0f, 1f, 1f, rotation = 0)
        drawQuadMat(modelM, x0, y0, z1, x1, y0, z0, 0f, 0f, 1f, 1f, rotation = 0)
    }

    /** Draws an axis-aligned (in local space) quad given two opposite corners: (x0,y1,z0)-(x1,y0,z1). */
    private fun drawQuadMat(modelM: FloatArray, xa: Float, ya: Float, za: Float, xb: Float, yb: Float, zb: Float,
                            u0: Float, v0: Float, u1: Float, v1: Float, rotation: Int) {
        // fills quadBuf with TL,BL,BR,TR triangles in local coordinates
        val xlo = minOf(xa, xb); val xhi = maxOf(xa, xb)
        val ylo = minOf(ya, yb); val yhi = maxOf(ya, yb)
        val zlo = minOf(za, zb); val zhi = maxOf(za, zb)
        quadBuf.clear()
        // choose plane with zero thickness
        val pts = if (zlo == zhi) {
            // XY plane
            floatArrayOf(xlo, yhi, zlo, u0, v0, xlo, ylo, zlo, u0, v1, xhi, ylo, zlo, u1, v1, xhi, yhi, zlo, u1, v0)
        } else if (xlo == xhi) {
            floatArrayOf(xlo, yhi, zhi, u0, v0, xlo, ylo, zhi, u0, v1, xlo, ylo, zlo, u1, v1, xlo, yhi, zlo, u1, v0)
        } else {
            // XZ plane (horizontal): TL=(xlo,zlo) BL=(xlo,zhi) BR=(xhi,zhi) TR=(xhi,zlo)
            floatArrayOf(xlo, ylo, zlo, u0, v0, xlo, ylo, zhi, u0, v1, xhi, ylo, zhi, u1, v1, xhi, ylo, zlo, u1, v0)
        }
        for (i in intArrayOf(0, 1, 2, 0, 2, 3)) {
            quadBuf.put(pts[i * 5]); quadBuf.put(pts[i * 5 + 1]); quadBuf.put(pts[i * 5 + 2])
            quadBuf.put(pts[i * 5 + 3]); quadBuf.put(pts[i * 5 + 4])
        }
        quadBuf.position(0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glUniformMatrix4fv(tMvp, 1, false, Mat4.multiply(modelM, identity), 0)
        GLES20.glEnableVertexAttribArray(0)
        GLES20.glVertexAttribPointer(0, 3, GLES20.GL_FLOAT, false, 5 * 4, quadBuf)
        GLES20.glEnableVertexAttribArray(1)
        GLES20.glVertexAttribPointer(1, 2, GLES20.GL_FLOAT, false, 5 * 4, quadBuf.position(3))
        quadBuf.position(0)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 6)
        GLES20.glDisableVertexAttribArray(0)
        GLES20.glDisableVertexAttribArray(1)
    }

    // ------------------------------------------------------------------ eyes

    /**
     * Draws the two 2x2 pixel eye windows on top of the face with look offset and blink lids.
     * Eye windows are the standard skin pixels: (9..11, 12..14) and (13..15, 12..14).
     */
    private fun drawEyes(vp: FloatArray, headM: FloatArray, pose: AvatarPose) {
        GLES20.glUseProgram(texProg)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, skinTex)
        GLES20.glUniform1i(tTex, 0)
        GLES20.glUniform2f(tUvScale, 1f, 1f)
        GLES20.glUniform2f(tUvOffset, 0f, 0f)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glDepthMask(false)
        val mvp = Mat4.multiply(vp, headM)
        val s = SkinLayout.TEXTURE_SIZE.toFloat()
        val zFace = 4.02f
        val dx = pose.lookX.coerceIn(-1f, 1f) * 0.42f
        val dy = pose.lookY.coerceIn(-1f, 1f) * 0.42f

        // Left & right eye of the character. (x0..x1, y0..y1 of the socket on the face, texture u0, blink)
        drawEye(mvp, -3f, -1f, 2f, 4f, 9f, 12f, zFace, dx, dy, pose.blinkL.coerceIn(0f, 1f), s, useHandTex = false)
        drawEye(mvp, 1f, 3f, 2f, 4f, 13f, 12f, zFace, dx, dy, pose.blinkR.coerceIn(0f, 1f), s, useHandTex = false)
        GLES20.glDepthMask(true)
        GLES20.glDisable(GLES20.GL_BLEND)
    }

    private fun drawEye(mvp: FloatArray, x0: Float, x1: Float, y0: Float, y1: Float, texU: Float, texV: Float,
                        zFace: Float, dx: Float, dy: Float, blink: Float, texSize: Float, useHandTex: Boolean) {
        // Note: y parameter order (y0,y1) is fixed below to the actual socket.
        val sy0 = minOf(y0, y1); val sy1 = maxOf(y0, y1)
        // 1) socket = skin coloured cover hiding the static eyes painted in the texture
        drawSolidQuad(mvp, x0 - 0.02f, sy0 - 0.02f, x1 + 0.02f, sy1 + 0.02f, zFace, eyePadColor)
        // 2) moving eye texture clipped to the socket
        val ex0 = x0 + dx; val ex1 = x1 + dx; val ey0 = sy0 + dy; val ey1 = sy1 + dy
        val cx0 = maxOf(ex0, x0); val cx1 = minOf(ex1, x1)
        val cy0 = maxOf(ey0, sy0); val cy1 = minOf(ey1, sy1)
        if (cx1 > cx0 && cy1 > cy0) {
            val u0 = (texU + (cx0 - ex0) / (ex1 - ex0) * 2f) / texSize
            val u1 = (texU + (cx1 - ex0) / (ex1 - ex0) * 2f) / texSize
            val v0 = (texV + (1f - (cy1 - ey0) / (ey1 - ey0)) * 2f) / texSize
            val v1 = (texV + (1f - (cy0 - ey0) / (ey1 - ey0)) * 2f) / texSize
            drawTexQuad(mvp, cx0, cy0, cx1, cy1, zFace + 0.01f, u0, v0, u1, v1, whiteTexColor)
        }
        // 3) eyelid: covers the socket from the top as the blink value grows
        if (blink > 0.08f) {
            val lidH = (blink.coerceAtMost(1f)) * (sy1 - sy0 + 0.04f)
            val ly1 = sy1 + 0.02f
            val ly0 = ly1 - lidH
            if (ly0 < ly1) drawSolidQuad(mvp, x0 - 0.02f, ly0, x1 + 0.02f, ly1, zFace + 0.02f, eyeLidColor)
        }
    }

    private val whiteTexColor = floatArrayOf(1f, 1f, 1f, 1f)
    private val padColor4 = floatArrayOf(1f, 1f, 1f, 1f)

    private fun drawSolidQuad(mvp: FloatArray, x0: Float, y0: Float, x1: Float, y1: Float, z: Float, color: FloatArray) {
        // sample a white texture and tint with uColor
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, whiteTex)
        GLES20.glUniform4f(tColor, color[0], color[1], color[2], color[3])
        quadBuf.clear()
        val pts = floatArrayOf(
            x0, y1, z, 0f, 0f, x0, y0, z, 0f, 1f, x1, y0, z, 1f, 1f, x1, y1, z, 1f, 0f,
        )
        putQuad(pts)
        submitQuad(mvp)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, skinTex)
        GLES20.glUniform4f(tColor, 1f, 1f, 1f, 1f)
    }

    private fun drawTexQuad(mvp: FloatArray, x0: Float, y0: Float, x1: Float, y1: Float, z: Float,
                            u0: Float, v0: Float, u1: Float, v1: Float, color: FloatArray) {
        GLES20.glUniform4f(tColor, color[0], color[1], color[2], color[3])
        quadBuf.clear()
        val pts = floatArrayOf(
            x0, y1, z, u0, v0, x0, y0, z, u0, v1, x1, y0, z, u1, v1, x1, y1, z, u1, v0,
        )
        putQuad(pts)
        submitQuad(mvp)
        GLES20.glUniform4f(tColor, 1f, 1f, 1f, 1f)
    }

    private fun putQuad(pts: FloatArray) {
        for (i in intArrayOf(0, 1, 2, 0, 2, 3)) {
            quadBuf.put(pts[i * 5]); quadBuf.put(pts[i * 5 + 1]); quadBuf.put(pts[i * 5 + 2])
            quadBuf.put(pts[i * 5 + 3]); quadBuf.put(pts[i * 5 + 4])
        }
        quadBuf.position(0)
    }

    private fun submitQuad(mvp: FloatArray) {
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glUniformMatrix4fv(tMvp, 1, false, mvp, 0)
        GLES20.glEnableVertexAttribArray(0)
        GLES20.glVertexAttribPointer(0, 3, GLES20.GL_FLOAT, false, 5 * 4, quadBuf)
        GLES20.glEnableVertexAttribArray(1)
        GLES20.glVertexAttribPointer(1, 2, GLES20.GL_FLOAT, false, 5 * 4, quadBuf.position(3))
        quadBuf.position(0)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 6)
        GLES20.glDisableVertexAttribArray(0)
        GLES20.glDisableVertexAttribArray(1)
    }

    // ------------------------------------------------------------------ background

    private fun drawBackground(bg: BackgroundConfig, width: Int, height: Int, scene: SceneState, aspect: Float) {
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthMask(false)
        GLES20.glDisable(GLES20.GL_BLEND)
        when (bg.type) {
            BackgroundType.GREEN -> {
                clearColor(bg.greenColor, 1f)
            }
            BackgroundType.COLOR -> {
                clearColor(bg.solidColor, 1f)
            }
            BackgroundType.TRANSPARENT -> {
                if (scene.mode == SceneMode.EXPORT) {
                    // Real transparency: every pixel not covered by the avatar keeps alpha = 0.
                    GLES20.glClearColor(0f, 0f, 0f, 0f)
                    GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
                } else {
                    // Preview only: draw a checkerboard so the user can see which pixels are transparent.
                    GLES20.glClearColor(0.07f, 0.11f, 0.14f, 1f)
                    GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
                    if (checkerTex != 0) {
                        val cellPx = 22f * (height / 640f).coerceAtLeast(1f)
                        GLES20.glUseProgram(texProg)
                        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, checkerTex)
                        GLES20.glUniform1i(tTex, 0)
                        GLES20.glUniform2f(tUvScale, width / (2f * cellPx), height / (2f * cellPx))
                        GLES20.glUniform2f(tUvOffset, 0f, 0f)
                        GLES20.glUniform4f(tColor, 1f, 1f, 1f, 1f)
                        quadBuf.clear()
                        val pts = floatArrayOf(
                            -1f, 1f, 0f, 0f, 0f, -1f, -1f, 0f, 0f, 1f, 1f, -1f, 0f, 1f, 1f, 1f, 1f, 0f, 1f, 0f,
                        )
                        putQuad(pts)
                        submitQuad(identity)
                    }
                }
            }
            BackgroundType.IMAGE -> {
                GLES20.glClearColor(0.06f, 0.09f, 0.12f, 1f)
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
                if (bgTex != 0) {
                    val (su, sv, ou, ov) = coverCrop(bgAspect, aspect)
                    GLES20.glUseProgram(texProg)
                    GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, bgTex)
                    GLES20.glUniform1i(tTex, 0)
                    GLES20.glUniform2f(tUvScale, su, sv)
                    GLES20.glUniform2f(tUvOffset, ou, ov)
                    GLES20.glUniform4f(tColor, 1f, 1f, 1f, 1f)
                    quadBuf.clear()
                    // NDC quad, flip v so image top maps to uv v=0
                    val pts = floatArrayOf(
                        -1f, 1f, 0f, 0f, 0f, -1f, -1f, 0f, 0f, 1f, 1f, -1f, 0f, 1f, 1f, 1f, 1f, 0f, 1f, 0f,
                    )
                    putQuad(pts)
                    submitQuad(identity)
                }
            }
            BackgroundType.CAMERA -> {
                GLES20.glClearColor(0.07f, 0.11f, 0.14f, 1f)
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
                val st = surfaceTexture
                if (oesTex != 0 && st != null && hasCameraFrame) {
                    val (su, sv, ou, ov) = coverCrop(scene.cameraAspect, aspect)
                    GLES20.glUseProgram(oesProg)
                    GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                    GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTex)
                    GLES20.glUniform1i(oTex, 0)
                    GLES20.glUniformMatrix4fv(oTexMatrix, 1, false, texMatrix, 0)
                    GLES20.glUniform2f(oUvScale, su, sv)
                    GLES20.glUniform2f(oUvOffset, ou, ov)
                    GLES20.glUniformMatrix4fv(oMvp, 1, false, identity, 0)
                    // front camera preview is mirrored like a selfie camera
                    GLES20.glUniform1f(oMirror, if (scene.mode == SceneMode.LIVE) -1f else -1f)
                    val pts = floatArrayOf(
                        -1f, 1f, 0f, 0f, 0f, -1f, -1f, 0f, 0f, 1f, 1f, -1f, 0f, 1f, 1f, 1f, 1f, 0f, 1f, 0f,
                    )
                    putQuad(pts)
                    submitQuad(identity)
                }
            }
        }
        GLES20.glDepthMask(true)
    }

    /** Returns (scaleU, scaleV, offsetU, offsetV) to centre-crop an image of [imgAspect] into a view of [viewAspect]. */
    private fun coverCrop(imgAspect: Float, viewAspect: Float): FloatArray {
        if (imgAspect <= 0f || viewAspect <= 0f) return floatArrayOf(1f, 1f, 0f, 0f)
        return if (imgAspect > viewAspect) {
            val s = viewAspect / imgAspect
            floatArrayOf(s, 1f, (1f - s) / 2f, 0f)
        } else {
            val s = imgAspect / viewAspect
            floatArrayOf(1f, s, 0f, (1f - s) / 2f)
        }
    }

    private fun clearColor(color: Int, alpha: Float) {
        val r = ((color shr 16) and 0xFF) / 255f
        val g = ((color shr 8) and 0xFF) / 255f
        val b = (color and 0xFF) / 255f
        GLES20.glClearColor(r, g, b, alpha)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
    }

    /** Draws a quad with the texture program using world-space corners (used for the shadow blob). */
    private fun drawQuad(vp: FloatArray, modelM: FloatArray, x0: Float, z0: Float, x1: Float, z1: Float, y: Float,
                        tex: Int, u0: Float, v0: Float, u1: Float, v1: Float, color: FloatArray, rotationX90: Boolean) {
        GLES20.glUseProgram(texProg)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
        GLES20.glUniform1i(tTex, 0)
        GLES20.glUniform2f(tUvScale, 1f, 1f)
        GLES20.glUniform2f(tUvOffset, 0f, 0f)
        GLES20.glUniform4f(tColor, color[0], color[1], color[2], color[3])
        quadBuf.clear()
        val xa = x0; val xb = x1; val za = z0; val zb = z1
        val pts = floatArrayOf(
            xa, y, za, u0, v0,
            xa, y, zb, u0, v1,
            xb, y, zb, u1, v1,
            xb, y, za, u1, v0,
        )
        putQuad(pts)
        submitQuad(Mat4.multiply(vp, modelM))
        GLES20.glUniform4f(tColor, 1f, 1f, 1f, 1f)
    }

    // ------------------------------------------------------------------ GL helpers

    private fun buildProgram(vs: String, fs: String, hasNormal: Boolean): Int {
        val v = compile(GLES20.GL_VERTEX_SHADER, vs)
        val f = compile(GLES20.GL_FRAGMENT_SHADER, fs)
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, v)
        GLES20.glAttachShader(p, f)
        GLES20.glBindAttribLocation(p, 0, "aPos")
        // Attribute locations must match the vertex layout used by each draw call:
        //  - avatar program: aPos=0, aNormal=1, aUv=2 (interleaved 8 floats in VBOs)
        //  - quad programs : aPos=0, aUv=1            (interleaved 5 floats in quadBuf)
        if (hasNormal) {
            GLES20.glBindAttribLocation(p, 1, "aNormal")
            GLES20.glBindAttribLocation(p, 2, "aUv")
        } else {
            GLES20.glBindAttribLocation(p, 1, "aUv")
        }
        GLES20.glLinkProgram(p)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) {
            val log = GLES20.glGetProgramInfoLog(p)
            GLES20.glDeleteProgram(p)
            throw RuntimeException("Shader link failed: $log")
        }
        GLES20.glDeleteShader(v)
        GLES20.glDeleteShader(f)
        return p
    }

    private fun compile(type: Int, src: String): Int {
        val s = GLES20.glCreateShader(type)
        GLES20.glShaderSource(s, src)
        GLES20.glCompileShader(s)
        val ok = IntArray(1)
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0)
        if (ok[0] == 0) {
            val log = GLES20.glGetShaderInfoLog(s)
            GLES20.glDeleteShader(s)
            throw RuntimeException("Shader compile failed: $log")
        }
        return s
    }

    private fun createEmptyTexture(): Int {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        return ids[0]
    }

    private fun createSolidTexture(r: Int, g: Int, b: Int, a: Int): Int {
        val id = createEmptyTexture()
        val buf = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder())
        buf.put(r.toByte()); buf.put(g.toByte()); buf.put(b.toByte()); buf.put(a.toByte()); buf.position(0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, 1, 1, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buf)
        return id
    }

    private fun updateSolidTexture(id: Int, color: FloatArray) {
        val buf = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder())
        buf.put((color[0] * 255).toInt().toByte()); buf.put((color[1] * 255).toInt().toByte())
        buf.put((color[2] * 255).toInt().toByte()); buf.put(255.toByte()); buf.position(0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id)
        GLES20.glTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, 1, 1, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buf)
    }

    /** 2x2 checker texture tiled with GL_REPEAT (preview of transparent background). */
    private fun createCheckerTexture(): Int {
        val id = createEmptyTexture()
        val light = byteArrayOf(0x52, 0x74, 0x88.toByte(), 0xFF.toByte())
        val dark = byteArrayOf(0x34, 0x54, 0x66, 0xFF.toByte())
        val buf = ByteBuffer.allocateDirect(16).order(ByteOrder.nativeOrder())
        buf.put(light); buf.put(dark)
        buf.put(dark); buf.put(light)
        buf.position(0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_REPEAT)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_REPEAT)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, 2, 2, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buf)
        return id
    }

    private fun createShadowTexture(): Int {
        val size = 64
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = RadialGradient(size / 2f, size / 2f, size / 2f, intArrayOf(0xCC000000.toInt(), 0x77000000, 0x00000000), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(size / 2f, size / 2f, size / 2f, paint)
        val id = createEmptyTexture()
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
        bmp.recycle()
        return id
    }

    fun release() {
        for (m in meshes) GLES20.glDeleteBuffers(1, intArrayOf(m.vbo), 0)
        meshes.clear()
        for (t in intArrayOf(skinTex, bgTex, shadowTex, handTex, whiteTex, checkerTex)) if (t != 0) GLES20.glDeleteTextures(1, intArrayOf(t), 0)
        if (oesTex != 0 && ownsCameraTexture) GLES20.glDeleteTextures(1, intArrayOf(oesTex), 0)
        skinTex = 0; bgTex = 0; shadowTex = 0; handTex = 0; whiteTex = 0; checkerTex = 0; oesTex = 0
        surfaceTexture?.release()
        surfaceTexture = null
        for (p in intArrayOf(avatarProg, texProg, oesProg)) if (p != 0) GLES20.glDeleteProgram(p)
        avatarProg = 0; texProg = 0; oesProg = 0
    }

    companion object {
        private const val AVATAR_VS = """
            uniform mat4 uMvp;
            uniform mat3 uNormalMat;
            attribute vec3 aPos;
            attribute vec3 aNormal;
            attribute vec2 aUv;
            varying vec3 vNormal;
            varying vec2 vUv;
            void main() {
                gl_Position = uMvp * vec4(aPos, 1.0);
                vNormal = uNormalMat * aNormal;
                vUv = aUv;
            }
        """

        private const val AVATAR_FS = """
            precision mediump float;
            uniform sampler2D uTex;
            uniform vec3 uLightDir;
            uniform float uAmbient;
            uniform float uDiffuse;
            uniform float uUseLight;
            varying vec3 vNormal;
            varying vec2 vUv;
            void main() {
                vec4 c = texture2D(uTex, vUv);
                if (c.a < 0.05) discard;
                vec3 n = normalize(vNormal);
                float ndl = max(dot(n, normalize(uLightDir)), 0.0);
                float lit = uAmbient + uDiffuse * ndl;
                float flatShade = 0.86;
                float shade = mix(flatShade, lit, uUseLight);
                gl_FragColor = vec4(c.rgb * shade, c.a);
            }
        """

        private const val TEX_VS = """
            uniform mat4 uMvp;
            attribute vec3 aPos;
            attribute vec2 aUv;
            varying vec2 vUv;
            void main() {
                gl_Position = uMvp * vec4(aPos, 1.0);
                vUv = aUv;
            }
        """

        private const val TEX_FS = """
            precision mediump float;
            uniform sampler2D uTex;
            uniform vec2 uUvScale;
            uniform vec2 uUvOffset;
            uniform vec4 uColor;
            varying vec2 vUv;
            void main() {
                vec4 c = texture2D(uTex, vUv * uUvScale + uUvOffset);
                gl_FragColor = vec4(c.rgb * uColor.rgb, c.a * uColor.a);
            }
        """

        private const val OES_VS = """
            uniform mat4 uMvp;
            uniform mat4 uTexMatrix;
            uniform vec2 uUvScale;
            uniform vec2 uUvOffset;
            uniform float uMirror;
            attribute vec3 aPos;
            attribute vec2 aUv;
            varying vec2 vUv;
            void main() {
                gl_Position = uMvp * vec4(aPos.x * uMirror, aPos.y, 0.0, 1.0);
                vUv = (uTexMatrix * vec4(aUv * uUvScale + uUvOffset, 0.0, 1.0)).xy;
            }
        """

        // NOTE: the #extension directive must be the very first line of the shader source.
        private const val OES_FS: String =
            "#extension GL_OES_EGL_image_external : require\n" +
            "precision mediump float;\n" +
            "uniform samplerExternalOES uTex;\n" +
            "varying vec2 vUv;\n" +
            "void main() {\n" +
            "    gl_FragColor = texture2D(uTex, vUv);\n" +
            "}\n"
    }
}
