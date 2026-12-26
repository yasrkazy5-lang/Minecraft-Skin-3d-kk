package com.kkmc.skin3d.capture

import android.graphics.Bitmap
import android.opengl.EGLContext
import android.opengl.EGLSurface
import android.opengl.GLES20
import com.kkmc.skin3d.mocap.AvatarPose
import com.kkmc.skin3d.render.AvatarRenderer
import com.kkmc.skin3d.render.BackgroundType
import com.kkmc.skin3d.render.EglCore
import com.kkmc.skin3d.render.SceneMode
import com.kkmc.skin3d.render.SceneState
import com.kkmc.skin3d.skin.SkinModel
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Renders one frame into an offscreen RGBA framebuffer and reads it back into a Bitmap.
 * Transparent backgrounds keep a real alpha channel (0) which is preserved when saved as PNG.
 */
object PhotoExporter {
    fun render(
        sharedContext: EGLContext?,
        scene: SceneState,
        skin: Bitmap,
        model: SkinModel,
        bgBitmap: Bitmap?,
        previewRenderer: AvatarRenderer?,
        pose: AvatarPose,
        width: Int,
        height: Int,
    ): Bitmap {
        var egl: EglCore? = null
        var pbuf: EGLSurface? = null
        var renderer: AvatarRenderer? = null
        var fbo = 0
        var tex = 0
        try {
            egl = EglCore(sharedContext, needPbuffer = true)
            pbuf = egl.createPbufferSurface(1, 1)
            if (!egl.makeCurrent(pbuf)) throw RuntimeException("Could not make EGL context current")
            renderer = AvatarRenderer()
            renderer.init()
            renderer.setSkin(skin, model)
            bgBitmap?.let { renderer.setBackgroundImage(it) }

            val exportScene = SceneState()
            scene.copySettingsTo(exportScene)
            exportScene.mode = SceneMode.EXPORT
            exportScene.useLivePose = false
            exportScene.setManualPose(pose)
            val bg = exportScene.background
            if (bg.type == BackgroundType.CAMERA) {
                if (previewRenderer != null && previewRenderer.cameraTextureId != 0) {
                    renderer.adoptCameraTexture(previewRenderer)
                    renderer.syncCameraState(previewRenderer)
                } else {
                    // No live camera available: fall back to chroma green instead of a blank frame.
                    exportScene.background = bg.copy(type = BackgroundType.GREEN)
                }
            }

            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            tex = ids[0]
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, width, height, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glGenFramebuffers(1, ids, 0)
            fbo = ids[0]
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, tex, 0)
            if (GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) != GLES20.GL_FRAMEBUFFER_COMPLETE) {
                throw RuntimeException("Framebuffer incomplete")
            }
            GLES20.glViewport(0, 0, width, height)
            GLES20.glClearColor(0f, 0f, 0f, 0f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            renderer.draw(width, height, exportScene, System.currentTimeMillis() / 1000f)

            val buf = ByteBuffer.allocateDirect(width * height * 4).order(ByteOrder.nativeOrder())
            GLES20.glReadPixels(0, 0, width, height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buf)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)

            // glReadPixels returns bottom-up rows; flip into a top-down Bitmap.
            buf.position(0)
            val stride = width * 4
            val pixels = IntArray(width * height)
            val row = ByteArray(stride)
            for (y in 0 until height) {
                val srcRow = height - 1 - y
                buf.position(srcRow * stride)
                buf.get(row)
                var o = y * width
                for (x in 0 until width) {
                    val i = x * 4
                    val rr = row[i].toInt() and 0xFF
                    val gg = row[i + 1].toInt() and 0xFF
                    val bb = row[i + 2].toInt() and 0xFF
                    val aa = row[i + 3].toInt() and 0xFF
                    pixels[o + x] = (aa shl 24) or (rr shl 16) or (gg shl 8) or bb
                }
            }
            return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        } finally {
            try {
                if (fbo != 0) GLES20.glDeleteFramebuffers(1, intArrayOf(fbo), 0)
                if (tex != 0) GLES20.glDeleteTextures(1, intArrayOf(tex), 0)
            } catch (_: Throwable) {
            }
            try {
                renderer?.release()
            } catch (_: Throwable) {
            }
            try {
                pbuf?.let { egl?.releaseSurface(it) }
                egl?.release()
            } catch (_: Throwable) {
            }
        }
    }
}
