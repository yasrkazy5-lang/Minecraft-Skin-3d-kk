package com.kkmc.skin3d.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.SurfaceTexture
import android.opengl.EGLContext
import android.opengl.EGLSurface
import android.util.AttributeSet
import android.view.SurfaceHolder
import android.view.SurfaceView
import com.kkmc.skin3d.skin.SkinModel

/**
 * SurfaceView with its own EGL + render thread. It hosts one [AvatarRenderer] and exposes the
 * camera [SurfaceTexture] so CameraX can stream preview frames straight into the GL renderer.
 * The surface is translucent, so the transparent background mode shows the UI behind it.
 */
class AvatarSurfaceView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null,
) : SurfaceView(context, attrs), SurfaceHolder.Callback {

    val scene = SceneState()
    @Volatile var targetFps: Int = 30

    /** Called on the GL thread when the camera SurfaceTexture is ready. */
    var onCameraTextureReady: ((SurfaceTexture) -> Unit)? = null
    var onGlReady: (() -> Unit)? = null
    var onGlError: ((String) -> Unit)? = null

    @Volatile var eglContext: EGLContext? = null
        private set
    @Volatile var renderer: AvatarRenderer? = null
        private set
    /** Camera SurfaceTexture created by the GL renderer (null until the render thread is ready). */
    @Volatile var cameraSurfaceTexture: SurfaceTexture? = null
        private set

    private val lock = Object()
    private var pendingSkin: Pair<Bitmap, SkinModel>? = null
    @Volatile private var lastSkin: Pair<Bitmap, SkinModel>? = null
    private var pendingBgUri: String? = null
    private var pendingBgBitmap: Bitmap? = null
    private var bgDirty = false
    private var appliedBgUri: String? = null
    private var appliedBgBitmap: Bitmap? = null
    private var viewW = 0
    private var viewH = 0
    private var thread: RenderThread? = null
    @Volatile private var surfaceAlive = false
    private var firstFrameDrawn = false
    var continuousRendering: Boolean = true

    init {
        holder.addCallback(this)
        // Default Z order (behind the app window): the SurfaceView punches a hole in the window, so
        // the GL scene is visible while Compose controls drawn on top of it stay in front.
        holder.setFormat(PixelFormat.OPAQUE)
    }

    fun setSkin(bitmap: Bitmap, model: SkinModel) {
        synchronized(lock) {
            lastSkin = bitmap to model
            pendingSkin = bitmap to model
            lock.notifyAll()
        }
    }

    fun setBackgroundImage(uri: String?, bitmap: Bitmap?) {
        synchronized(lock) {
            pendingBgUri = uri
            pendingBgBitmap = bitmap
            appliedBgUri = uri
            appliedBgBitmap = bitmap
            bgDirty = true
            lock.notifyAll()
        }
    }

    fun requestRender() {
        synchronized(lock) { lock.notifyAll() }
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        surfaceAlive = true
        firstFrameDrawn = false
        startThread(holder)
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        synchronized(lock) {
            viewW = width
            viewH = height
            lock.notifyAll()
        }
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        stopThread()
    }

    private fun startThread(holder: SurfaceHolder) {
        stopThread()
        val surface = holder.surface
        if (!surface.isValid) return
        val t = RenderThread(surface)
        thread = t
        t.start()
    }

    private fun stopThread() {
        surfaceAlive = false
        val t = thread
        thread = null
        if (t != null) {
            t.alive = false
            synchronized(lock) { lock.notifyAll() }
            try {
                t.join(1500)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
    }

    override fun onDetachedFromWindow() {
        stopThread()
        super.onDetachedFromWindow()
    }

    private inner class RenderThread(private val surface: android.view.Surface) : Thread("AvatarGL") {
        @Volatile var alive = true

        override fun run() {
            var egl: EglCore? = null
            var eglSurface: EGLSurface? = null
            var r: AvatarRenderer? = null
            try {
                egl = EglCore()
                eglSurface = egl.createWindowSurface(surface)
                if (!egl.makeCurrent(eglSurface)) throw RuntimeException("eglMakeCurrent failed")
                eglContext = egl.context
                r = AvatarRenderer()
                r.init()
                // Re-apply the last known skin / background image (needed after a surface is recreated).
                lastSkin?.let { (bmp, model) -> r.setSkin(bmp, model) }
                synchronized(lock) { appliedBgBitmap }?.let { r.setBackgroundImage(it) }
                renderer = r
                val st = r.ensureCameraTexture()
                st.setOnFrameAvailableListener {
                    r.cameraFrameNew = true
                    requestRender()
                }
                cameraSurfaceTexture = st
                try {
                    onCameraTextureReady?.invoke(st)
                } catch (t: Throwable) {
                    // the camera session attaches later if the surface was recreated
                }
                onGlReady?.invoke()

                var autoYaw = scene.orbitYawDeg
                var lastFrameNs = 0L
                while (alive && surfaceAlive) {
                    val frameStart = System.nanoTime()
                    var skin: Pair<Bitmap, SkinModel>? = null
                    var w: Int; var h: Int
                    synchronized(lock) {
                        if (pendingSkin == null && !bgDirty && !continuousRendering) {
                            lock.wait(50)
                        }
                        skin = pendingSkin
                        pendingSkin = null
                        w = viewW
                        h = viewH
                        if (pendingSkin != null || bgDirty) {
                            // pick up any changes that arrived while we were drawing
                        }
                    }
                    if (!alive || !surfaceAlive) break

                    skin?.let { (bmp, model) -> r.setSkin(bmp, model) }

                    var bgBmp: Bitmap? = null
                    var bgUri: String? = null
                    val changed: Boolean
                    synchronized(lock) {
                        changed = bgDirty
                        if (bgDirty) {
                            bgUri = pendingBgUri
                            bgBmp = pendingBgBitmap
                            bgDirty = false
                        }
                    }
                    if (changed) {
                        appliedBgUri = bgUri
                        appliedBgBitmap = bgBmp
                        bgBmp?.let { r.setBackgroundImage(it) }
                    }

                    if (w <= 0 || h <= 0) {
                        Thread.sleep(10)
                        continue
                    }
                    val now = System.nanoTime()
                    if (scene.mode == SceneMode.STUDIO && scene.orbitAutoRotate) {
                        val dt = if (lastFrameNs == 0L) 0f else ((now - lastFrameNs) / 1e9f).coerceIn(0f, 0.1f)
                        autoYaw += dt * 22f
                        scene.orbitYawDeg = autoYaw
                    } else if (scene.mode == SceneMode.STUDIO) {
                        autoYaw = scene.orbitYawDeg
                    }
                    lastFrameNs = now

                    r.updateCameraFrame()
                    r.draw(w, h, scene, (now % 1_000_000_000_000L) / 1e9f)
                    egl.swapBuffers(eglSurface)
                    if (!firstFrameDrawn) {
                        firstFrameDrawn = true
                    }

                    val frameNs = 1_000_000_000L / targetFps.coerceIn(15, 60)
                    val elapsed = System.nanoTime() - frameStart
                    if (elapsed < frameNs) {
                        try {
                            Thread.sleep((frameNs - elapsed) / 1_000_000)
                        } catch (e: InterruptedException) {
                            break
                        }
                    }
                }
            } catch (t: Throwable) {
                if (alive) onGlError?.invoke(t.message ?: t.javaClass.simpleName)
            } finally {
                renderer = null
                cameraSurfaceTexture = null
                eglContext = null
                try {
                    r?.let {
                        egl?.makeCurrent(eglSurface ?: return@let)
                    }
                } catch (_: Throwable) {
                }
                try {
                    r?.release()
                } catch (_: Throwable) {
                }
                try {
                    eglSurface?.let { egl?.releaseSurface(it) }
                    egl?.release()
                } catch (_: Throwable) {
                }
            }
        }
    }
}
