package com.kkmc.skin3d.capture

import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.opengl.EGLContext
import android.opengl.EGLSurface
import android.view.Surface
import com.kkmc.skin3d.mocap.AvatarPose
import com.kkmc.skin3d.render.AvatarRenderer
import com.kkmc.skin3d.render.BackgroundType
import com.kkmc.skin3d.render.EglCore
import com.kkmc.skin3d.render.SceneMode
import com.kkmc.skin3d.render.SceneState
import com.kkmc.skin3d.skin.SkinModel
import java.io.File

/**
 * Records the avatar to an MP4 (H.264 + AAC-less MP4) using MediaCodec's input Surface.
 * Rendering runs on its own EGL context/thread at a fixed frame rate, while motion tracking
 * keeps running on the camera thread (tracking is never paused for recording).
 *
 * Background notes:
 *  - GREEN / COLOR / IMAGE / CAMERA are encoded as shown.
 *  - TRANSPARENT cannot be encoded in MP4 (no alpha in H.264), so the video is written on
 *    chroma green instead. The caller tells the user about this; photos keep real alpha.
 */
class VideoRecorder(
    private val sharedContext: EGLContext?,
    private val width: Int,
    private val height: Int,
    private val fps: Int,
    private val bitrate: Int,
    private val outputFile: File,
    private val scene: SceneState,
    private val skin: Bitmap,
    private val model: SkinModel,
    private val backgroundImage: Bitmap?,
    private val previewRenderer: AvatarRenderer?,
    private val onFinished: (file: File?, message: String?) -> Unit,
) {
    @Volatile private var running = false
    @Volatile private var stopping = false
    private var thread: Thread? = null
    @Volatile var framesWritten = 0
        private set
    @Volatile var lastError: String? = null
        private set

    fun start(): Boolean {
        if (running) return false
        running = true
        stopping = false
        framesWritten = 0
        lastError = null
        val t = Thread({ recordLoop() }, "VideoEncoder")
        thread = t
        t.start()
        return true
    }

    /** Signals the encoder thread to finish, drain and close the file. Callback runs on that thread. */
    fun stop() {
        stopping = true
    }

    val isRunning: Boolean get() = running

    private fun recordLoop() {
        var egl: EglCore? = null
        var eglSurface: EGLSurface? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var renderer: AvatarRenderer? = null
        var inputSurface: Surface? = null
        var error: String? = null
        try {
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            inputSurface = encoder.createInputSurface()
            encoder.start()

            egl = EglCore(sharedContext)
            eglSurface = egl.createWindowSurface(inputSurface)
            if (!egl.makeCurrent(eglSurface)) throw RuntimeException("Encoder EGL makeCurrent failed")

            renderer = AvatarRenderer()
            renderer.init()
            renderer.setSkin(skin, model)
            backgroundImage?.let { renderer.setBackgroundImage(it) }

            val exportScene = SceneState()
            scene.copySettingsTo(exportScene)
            exportScene.mode = SceneMode.EXPORT
            exportScene.useLivePose = false
            val bg = exportScene.background
            if (bg.type == BackgroundType.TRANSPARENT) {
                exportScene.background = bg.copy(type = BackgroundType.GREEN)
            }
            if (exportScene.background.type == BackgroundType.CAMERA && previewRenderer != null && previewRenderer.cameraTextureId != 0) {
                renderer.adoptCameraTexture(previewRenderer)
            }
            val pose = AvatarPose()
            val frameDurNs = 1_000_000_000L / fps
            var frameIndex = 0L
            val startNs = System.nanoTime()

            while (true) {
                if (stopping) break
                val targetNs = frameIndex * frameDurNs
                var wait = targetNs - (System.nanoTime() - startNs)
                while (wait > 0 && !stopping) {
                    val ms = (wait / 1_000_000L).coerceIn(1L, 20L)
                    Thread.sleep(ms)
                    wait = targetNs - (System.nanoTime() - startNs)
                }
                val elapsedNs = System.nanoTime() - startNs
                // If rendering fell behind, drop frames instead of queueing them (keeps A/V time real).
                if (elapsedNs - targetNs > frameDurNs * 3) {
                    frameIndex = elapsedNs / frameDurNs
                }
                val ptsNs = frameIndex * frameDurNs

                scene.snapshotPose(pose)
                exportScene.setManualPose(pose)
                previewRenderer?.let { renderer.syncCameraState(it) }
                if (exportScene.background.type == BackgroundType.GREEN) {
                    // keep user-selected chroma colour live
                    exportScene.background = scene.background.copy(type = BackgroundType.GREEN)
                }
                renderer.draw(width, height, exportScene, ptsNs / 1e9f)
                egl.setPresentationTime(eglSurface, ptsNs)
                egl.swapBuffers(eglSurface)
                drain(encoder, null, null, null, endOfStream = false)
                framesWritten++
                frameIndex++
            }

            // finish stream: signal EOS and drain remaining output
            encoder.signalEndOfInputStream()
            if (muxState == null) muxState = MuxState(outputFile)
            val info = MediaCodec.BufferInfo()
            var eos = false
            var guard = 0
            while (!eos && guard < 600) {
                guard++
                val idx = encoder.dequeueOutputBuffer(info, 10_000)
                if (idx == MediaCodec.INFO_TRY_AGAIN_LATER) continue
                if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    muxState?.start(encoder.outputFormat)
                    continue
                }
                if (idx >= 0) {
                    val buf = encoder.getOutputBuffer(idx)
                    if (buf != null) {
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                        if (info.size > 0) muxState?.write(buf, info)
                    }
                    encoder.releaseOutputBuffer(idx, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) eos = true
                }
            }
            muxState?.finish()
            muxState = null
        } catch (t: Throwable) {
            error = t.message ?: t.javaClass.simpleName
        } finally {
            running = false
            try {
                renderer?.release()
            } catch (_: Throwable) {
            }
            try {
                eglSurface?.let { egl?.releaseSurface(it) }
                egl?.release()
            } catch (_: Throwable) {
            }
            try {
                encoder?.stop()
            } catch (_: Throwable) {
            }
            try {
                encoder?.release()
            } catch (_: Throwable) {
            }
            try {
                inputSurface?.release()
            } catch (_: Throwable) {
            }
            if (error != null) {
                try {
                    muxState?.finish()
                } catch (_: Throwable) {
                }
                muxState = null
                outputFile.delete()
                lastError = error
                onFinished(null, error)
            } else if (framesWritten == 0) {
                outputFile.delete()
                lastError = "No frames were recorded"
                onFinished(null, lastError)
            } else {
                onFinished(outputFile, null)
            }
        }
    }

    /** Muxer wrapper lazily started when the encoder reports its output format. */
    private class MuxState(file: File) {
        private val muxer = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        private var track = -1
        private var started = false

        fun start(format: MediaFormat) {
            if (started) return
            track = muxer.addTrack(format)
            muxer.start()
            started = true
        }

        fun write(buf: java.nio.ByteBuffer, info: MediaCodec.BufferInfo) {
            if (!started) return
            buf.position(info.offset)
            buf.limit(info.offset + info.size)
            muxer.writeSampleData(track, buf, info)
        }

        fun finish() {
            try {
                if (started) muxer.stop()
            } finally {
                muxer.release()
            }
        }
    }

    private var muxState: MuxState? = null

    private fun drain(encoder: MediaCodec, a: Any?, b: Any?, c: Any?, endOfStream: Boolean) {
        // Drain encoder output while recording. Muxer is created lazily on first drain call.
        if (muxState == null) muxState = MuxState(outputFile)
        val mux = muxState ?: return
        val info = MediaCodec.BufferInfo()
        while (true) {
            val idx = encoder.dequeueOutputBuffer(info, 0)
            when {
                idx == MediaCodec.INFO_TRY_AGAIN_LATER -> return
                idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> mux.start(encoder.outputFormat)
                idx >= 0 -> {
                    val buf = encoder.getOutputBuffer(idx)
                    if (buf != null) {
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                        if (info.size > 0) mux.write(buf, info)
                    }
                    encoder.releaseOutputBuffer(idx, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
                else -> return
            }
        }
    }
}
