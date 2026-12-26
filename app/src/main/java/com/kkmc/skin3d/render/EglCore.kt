package com.kkmc.skin3d.render

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.view.Surface

/**
 * Small EGL14 helper (OpenGL ES 2.0). Owns one display + context and creates window / pbuffer surfaces.
 * Used by the preview surface, the photo exporter (offscreen FBO) and the video encoder (input surface).
 */
class EglCore(sharedContext: EGLContext? = null, private val needPbuffer: Boolean = false) {
    val display: EGLDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    val config: EGLConfig
    val context: EGLContext

    init {
        val ver = IntArray(2)
        if (!EGL14.eglInitialize(display, ver, 0, ver, 1)) {
            throw RuntimeException("eglInitialize failed")
        }
        config = chooseConfig()
        val attrs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
        val ctx = EGL14.eglCreateContext(display, config, sharedContext ?: EGL14.EGL_NO_CONTEXT, attrs, 0)
        if (ctx == null || ctx == EGL14.EGL_NO_CONTEXT) {
            throw RuntimeException("eglCreateContext failed: 0x" + Integer.toHexString(EGL14.eglGetError()))
        }
        context = ctx
    }

    private fun chooseConfig(): EGLConfig {
        // Try the preferred config first, then relax constraints for devices/drivers that lack
        // some combinations (e.g. alpha + depth + pbuffer together).
        val surfaceTypes = if (needPbuffer) {
            intArrayOf(
                EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_PBUFFER_BIT or EGL14.EGL_WINDOW_BIT,
            )
        } else {
            intArrayOf(EGL14.EGL_WINDOW_BIT, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT)
        }
        val configs = arrayOfNulls<EGLConfig>(64)
        val n = IntArray(1)
        for (st in surfaceTypes) {
            for (alpha in intArrayOf(8, 0)) {
                for (depth in intArrayOf(16, 0)) {
                    val attrs = intArrayOf(
                        EGL14.EGL_RED_SIZE, 8,
                        EGL14.EGL_GREEN_SIZE, 8,
                        EGL14.EGL_BLUE_SIZE, 8,
                        EGL14.EGL_ALPHA_SIZE, alpha,
                        EGL14.EGL_DEPTH_SIZE, depth,
                        EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                        EGL14.EGL_SURFACE_TYPE, st,
                        EGL14.EGL_NONE,
                    )
                    if (EGL14.eglChooseConfig(display, attrs, 0, configs, 0, configs.size, n, 0) && n[0] > 0) {
                        return configs[0]!!
                    }
                }
            }
        }
        throw RuntimeException("eglChooseConfig failed: 0x" + Integer.toHexString(EGL14.eglGetError()))
    }

    fun createWindowSurface(surface: Surface): EGLSurface {
        val s = EGL14.eglCreateWindowSurface(display, config, surface, intArrayOf(EGL14.EGL_NONE), 0)
        if (s == null || s == EGL14.EGL_NO_SURFACE) {
            throw RuntimeException("eglCreateWindowSurface failed: 0x" + Integer.toHexString(EGL14.eglGetError()))
        }
        return s
    }

    fun createPbufferSurface(width: Int = 1, height: Int = 1): EGLSurface {
        val attrs = intArrayOf(EGL14.EGL_WIDTH, width, EGL14.EGL_HEIGHT, height, EGL14.EGL_NONE)
        val s = EGL14.eglCreatePbufferSurface(display, config, attrs, 0)
        if (s == null || s == EGL14.EGL_NO_SURFACE) {
            throw RuntimeException("eglCreatePbufferSurface failed: 0x" + Integer.toHexString(EGL14.eglGetError()))
        }
        return s
    }

    fun makeCurrent(surface: EGLSurface): Boolean = EGL14.eglMakeCurrent(display, surface, surface, context)

    fun makeNothingCurrent() {
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
    }

    fun swapBuffers(surface: EGLSurface): Boolean = EGL14.eglSwapBuffers(display, surface)

    fun setPresentationTime(surface: EGLSurface, nanoseconds: Long) {
        EGLExt.eglPresentationTimeANDROID(display, surface, nanoseconds)
    }

    fun releaseSurface(surface: EGLSurface) {
        EGL14.eglDestroySurface(display, surface)
    }

    fun release() {
        makeNothingCurrent()
        EGL14.eglDestroyContext(display, context)
        EGL14.eglReleaseThread()
        EGL14.eglTerminate(display)
    }
}
