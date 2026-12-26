package com.kkmc.skin3d.mocap

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.PixelFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Size
import android.view.Surface
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.kkmc.skin3d.data.AppSettings
import com.kkmc.skin3d.perf.EffectiveProfile
import com.kkmc.skin3d.perf.PerformanceManager
import com.kkmc.skin3d.render.AvatarRenderer
import com.kkmc.skin3d.render.AvatarSurfaceView
import java.nio.ByteBuffer
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Owns the CameraX pipeline for Live Motion:
 *  - Preview frames go straight into the renderer's OES texture (custom SurfaceProvider),
 *  - ImageAnalysis frames (RGBA) are rotated upright and fed to [MotionTracker] and [PoseSolver],
 *  - the solved pose is published to the render scene on every analysed frame.
 * Tracking runs on its own single thread; rendering never blocks it (KEEP_ONLY_LATEST drops stale frames).
 */
class CameraMocapSession(
    private val context: Context,
    private val lifecycleOwner: LifecycleOwner,
    private val view: AvatarSurfaceView,
    private val profile: EffectiveProfile,
    private val settings: AppSettings,
    private val listener: Listener,
) {
    interface Listener {
        fun onTrackingStatus(status: TrackingStatus)
        fun onCameraError(message: String)
        fun onCameraStarted(usingFrontCamera: Boolean)
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val analysisExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val solver = PoseSolver()
    private var tracker: MotionTracker? = null
    private var provider: ProcessCameraProvider? = null
    private var camera: androidx.camera.core.Camera? = null
    private var preview: Preview? = null
    private var analysis: ImageAnalysis? = null
    private var cameraSurface: Surface? = null
    private val started = AtomicBoolean(false)
    @Volatile private var usingFront = true
    @Volatile private var bound = false

    // frame metrics
    private var fpsWindowStart = 0L
    private var fpsFrames = 0
    private var fps = 0f
    private var latencyMs = 0f
    private var lastStatusSent = 0L
    private var firstFrame = true

    fun start() {
        if (!started.compareAndSet(false, true)) return
        // Thread-safe handoff: runs at once when the GL texture already exists, otherwise when it is created.
        view.whenCameraTextureReady { texture -> mainHandler.post { if (started.get()) handleTexture(texture) } }
        // If the GL renderer or the camera does not become ready in time, show an error instead of hanging.
        mainHandler.postDelayed(watchdog, 9000)
    }

    @Volatile private var ready = false
    @Volatile private var boundTexture: SurfaceTexture? = null

    private val watchdog = Runnable {
        if (started.get() && !ready) {
            listener.onCameraError("Camera did not start in time. The 3D renderer may be unavailable on this device.")
        }
    }

    private fun reportError(message: String) {
        mainHandler.removeCallbacks(watchdog)
        mainHandler.post { if (started.get()) listener.onCameraError(message) }
    }

    private fun handleTexture(texture: SurfaceTexture) {
        if (!started.get()) return
        if (bound && boundTexture !== texture) {
            // The GL surface was recreated: attach the camera to the new SurfaceTexture.
            val p = provider ?: return
            try {
                val facing = if (usingFront) CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
                bindUseCases(p, facing, texture)
                boundTexture = texture
                view.scene.cameraAspect = 0.75f
                view.scene.mode = com.kkmc.skin3d.render.SceneMode.LIVE
                view.scene.useLivePose = true
                listener.onCameraStarted(usingFront)
            } catch (_: Throwable) {
            }
            return
        }
        bindWithTexture(texture)
    }

    private fun bindWithTexture(texture: SurfaceTexture) {
        if (bound) return
        bound = true
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try {
                if (!started.get()) return@addListener
                val prov = future.get()
                provider = prov
                val wantFront = settings.useFrontCamera
                val candidates = ArrayList<Int>()
                if (wantFront) {
                    candidates.add(CameraSelector.LENS_FACING_FRONT)
                    candidates.add(CameraSelector.LENS_FACING_BACK)
                } else {
                    candidates.add(CameraSelector.LENS_FACING_BACK)
                    candidates.add(CameraSelector.LENS_FACING_FRONT)
                }
                // If an explicit camera id is configured and exists, try it first
                settings.cameraId?.let { id ->
                    try {
                        val mgr = context.getSystemService(Context.CAMERA_SERVICE) as android.hardware.camera2.CameraManager
                        val chars = mgr.getCameraCharacteristics(id)
                        chars.get(CameraCharacteristics.LENS_FACING)?.let { facing ->
                            candidates.add(0, facing)
                        }
                    } catch (_: Throwable) {
                    }
                }
                var lastError: Throwable? = null
                for (facing in candidates) {
                    try {
                        bindUseCases(prov, facing, texture)
                        usingFront = facing == CameraSelector.LENS_FACING_FRONT
                        val s = settings.copy(useFrontCamera = usingFront)
                        solver.reset()
                        tracker?.close()
                        tracker = MotionTracker(context, profile, mirrored = usingFront && settings.mirrorCamera)
                        if (tracker?.poseLoaded == false) {
                            val msg = tracker?.initError ?: "Pose model failed to load"
                            reportError(msg)
                            return@addListener
                        }
                        view.scene.cameraAspect = 0.75f
                        view.scene.mode = com.kkmc.skin3d.render.SceneMode.LIVE
                        view.scene.useLivePose = true
                        view.targetFps = profile.previewFps
                        boundTexture = texture
                        ready = true
                        mainHandler.removeCallbacks(watchdog)
                        mainHandler.post { if (started.get()) listener.onCameraStarted(usingFront) }
                        return@addListener
                    } catch (t: Throwable) {
                        lastError = t
                        try {
                            prov.unbindAll()
                        } catch (_: Throwable) {
                        }
                    }
                }
                reportError(lastError?.message ?: "No usable camera")
            } catch (t: Throwable) {
                reportError(t.message ?: "Camera provider failed")
            }
        }, ContextCompat.getMainExecutor(context))
    }

    private fun bindUseCases(prov: ProcessCameraProvider, facing: Int, texture: SurfaceTexture) {
        val selector = CameraSelector.Builder().requireLensFacing(facing).build()
        cameraSurface?.release()
        val surface = Surface(texture)
        cameraSurface = surface
        val previewUseCase = Preview.Builder()
            .setTargetRotation(Surface.ROTATION_0)
            .build()
        previewUseCase.setSurfaceProvider { request ->
            request.provideSurface(surface, ContextCompat.getMainExecutor(context)) { result ->
                // Release the producer surface only when it is no longer the active one (rebind / stop).
                // The SurfaceTexture itself stays owned by the GL renderer.
                if (cameraSurface !== result.surface) {
                    try {
                        result.surface.release()
                    } catch (_: Throwable) {
                    }
                }
            }
        }
        val analysisUseCase = ImageAnalysis.Builder()
            .setTargetResolution(PerformanceManager.analysisResolution(profile))
            .setTargetRotation(Surface.ROTATION_0)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .build()
        analysisUseCase.setAnalyzer(analysisExecutor, ::analyze)
        prov.unbindAll()
        camera = prov.bindToLifecycle(lifecycleOwner, selector, previewUseCase, analysisUseCase)
        preview = previewUseCase
        analysis = analysisUseCase
        firstFrame = true
        fpsWindowStart = 0L
        fpsFrames = 0
    }

    // reusable buffers for frame conversion
    private var padded: Bitmap? = null
    private var rgbBytes: ByteBuffer? = null
    private var rgbBytesSize = 0

    private fun analyze(image: ImageProxy) {
        val t0 = SystemClock.elapsedRealtime()
        try {
            val tr = tracker
            if (tr == null) {
                image.close()
                return
            }
            val w = image.width
            val h = image.height
            var frameBitmap: Bitmap? = null
            if (image.format == PixelFormat.RGBA_8888) {
                val plane = image.planes[0]
                val buffer = plane.buffer
                val pixelStride = plane.pixelStride
                val rowStride = plane.rowStride
                val rowPadding = rowStride - pixelStride * w
                val padPx = if (pixelStride > 0) rowPadding / pixelStride else 0
                var bmp = padded
                if (bmp == null || bmp.width != w + padPx || bmp.height != h) {
                    bmp?.recycle()
                    bmp = Bitmap.createBitmap(w + padPx, h, Bitmap.Config.ARGB_8888)
                    padded = bmp
                }
                buffer.rewind()
                if (buffer.remaining() >= bmp.byteCount) {
                    bmp.copyPixelsFromBuffer(buffer)
                }
                frameBitmap = Bitmap.createBitmap(bmp, 0, 0, w, h)
            } else {
                // Should not happen (RGBA requested), but keep the pipeline alive.
                image.close()
                return
            }
            val rotation = image.imageInfo.rotationDegrees
            val upright: Bitmap = if (rotation != 0) {
                val m = Matrix().apply { postRotate(rotation.toFloat()) }
                Bitmap.createBitmap(frameBitmap, 0, 0, frameBitmap.width, frameBitmap.height, m, false).also {
                    if (it !== frameBitmap) frameBitmap.recycle()
                }
            } else frameBitmap
            image.close()

            val ts = SystemClock.elapsedRealtime()
            val sample = tr.process(upright, ts)
            upright.recycle()

            solver.aspect = if (usingFront) 0.75f else 0.75f
            val pose = solver.update(sample)
            view.scene.setLivePose(pose)

            // ---------- metrics & status
            latencyMs = latEma(latencyMs, (SystemClock.elapsedRealtime() - t0).toFloat())
            if (fpsWindowStart == 0L) fpsWindowStart = ts
            fpsFrames++
            if (ts - fpsWindowStart >= 1000L) {
                fps = fpsFrames * 1000f / (ts - fpsWindowStart)
                fpsFrames = 0
                fpsWindowStart = ts
            }
            if (ts - lastStatusSent >= 180L) {
                lastStatusSent = ts
                val fresh = solver.torsoVisible
                val hands = solver.leftHandDetected || solver.rightHandDetected
                val statusText = when {
                    fresh && !solver.anyEstimated -> TrackingStatus.TRACKING
                    fresh || hands || solver.faceVisible || solver.leftArmVisible || solver.rightArmVisible -> TrackingStatus.PARTIAL
                    else -> TrackingStatus.LOST
                }
                val st = TrackingStatus(
                    poseVisible = fresh,
                    faceVisible = solver.faceVisible,
                    leftHandVisible = solver.leftArmVisible,
                    rightHandVisible = solver.rightArmVisible,
                    fingersVisible = hands,
                    estimated = solver.anyEstimated,
                    fps = fps,
                    latencyMs = latencyMs,
                    status = statusText,
                )
                mainHandler.post { listener.onTrackingStatus(st) }
            }
            view.requestRender()
        } catch (t: Throwable) {
            try {
                image.close()
            } catch (_: Throwable) {
            }
            mainHandler.post { listener.onTrackingStatus(TrackingStatus(status = TrackingStatus.PARTIAL, latencyMs = latencyMs, fps = fps)) }
        }
    }

    private fun latEma(cur: Float, v: Float): Float = if (cur <= 0f) v else cur * 0.85f + v * 0.15f

    fun switchCamera() {
        if (!started.get()) return
        val prov = provider ?: return
        val tex = view.cameraSurfaceTexture ?: return
        try {
            prov.unbindAll()
        } catch (_: Throwable) {
        }
        val nextFacing = if (usingFront) CameraSelector.LENS_FACING_BACK else CameraSelector.LENS_FACING_FRONT
        try {
            bindUseCases(prov, nextFacing, tex)
            usingFront = nextFacing == CameraSelector.LENS_FACING_FRONT
            solver.reset()
            tracker?.close()
            tracker = MotionTracker(context, profile, mirrored = usingFront && settings.mirrorCamera)
            view.scene.cameraAspect = 0.75f
            listener.onCameraStarted(usingFront)
        } catch (t: Throwable) {
            listener.onCameraError(t.message ?: "Could not switch camera")
        }
    }

    fun stop() {
        if (!started.compareAndSet(true, false)) return
        view.clearCameraTextureWaiter()
        mainHandler.removeCallbacks(watchdog)
        try {
            provider?.unbindAll()
        } catch (_: Throwable) {
        }
        provider = null
        camera = null
        preview = null
        analysis = null
        try {
            analysisExecutor.execute {
                tracker?.close()
                tracker = null
                solver.reset()
            }
        } catch (_: Throwable) {
        }
        try {
            cameraSurface?.release()
        } catch (_: Throwable) {
        }
        cameraSurface = null
        analysisExecutor.shutdown()
        padded?.recycle()
        padded = null
    }
}
