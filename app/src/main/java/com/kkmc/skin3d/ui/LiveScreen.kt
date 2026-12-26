package com.kkmc.skin3d.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings as AndroidSettings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.kkmc.skin3d.Skin3dApp
import com.kkmc.skin3d.capture.MediaStoreSaver
import com.kkmc.skin3d.capture.PhotoExporter
import com.kkmc.skin3d.capture.VideoRecorder
import com.kkmc.skin3d.data.AppSettings
import com.kkmc.skin3d.mocap.AvatarPose
import com.kkmc.skin3d.mocap.CameraMocapSession
import com.kkmc.skin3d.mocap.TrackingStatus
import com.kkmc.skin3d.perf.EffectiveProfile
import com.kkmc.skin3d.render.AvatarSurfaceView
import com.kkmc.skin3d.render.BackgroundConfig
import com.kkmc.skin3d.render.BackgroundType
import com.kkmc.skin3d.render.SceneMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun LiveScreen(
    app: Skin3dApp,
    settings: AppSettings,
    profile: EffectiveProfile,
    t: (String) -> String,
    onBack: () -> Unit,
    onOpenBackgrounds: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val view = remember { AvatarSurfaceView(context) }
    val bgBitmap = rememberBackgroundBitmap(settings.background.imageUri)

    var hasPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var askedOnce by rememberSaveable { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasPermission = granted
        askedOnce = true
    }

    // Ask for the camera permission automatically the first time this screen opens.
    var autoAsked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(hasPermission) {
        if (!hasPermission && !autoAsked) {
            autoAsked = true
            delay(250)
            try {
                permissionLauncher.launch(Manifest.permission.CAMERA)
            } catch (_: Throwable) {
            }
        }
    }

    // Re-check the permission when the user comes back from the system settings (manual enable).
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                if (granted != hasPermission) hasPermission = granted
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var status by remember { mutableStateOf(TrackingStatus()) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var cameraReady by remember { mutableStateOf(false) }
    var usingFront by remember { mutableStateOf(settings.useFrontCamera) }
    var retryTick by remember { mutableStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var recording by remember { mutableStateOf(false) }
    var recStartMs by remember { mutableStateOf(0L) }
    var recElapsed by remember { mutableStateOf(0L) }
    var recorder by remember { mutableStateOf<VideoRecorder?>(null) }
    var exitAfterStop by remember { mutableStateOf(false) }
    var activeSession by remember { mutableStateOf<CameraMocapSession?>(null) }

    BindScene(view, app, settings, profile, SceneMode.LIVE, bgBitmap)

    // Surface GL renderer failures in the UI (instead of a black stage with an endless spinner).
    DisposableEffect(view) {
        view.onGlError = { msg ->
            cameraError = "GL: $msg"
            cameraReady = false
        }
        onDispose { view.onGlError = null }
    }

    // ---------------- camera + tracking session
    DisposableEffect(hasPermission, profile, settings.useFrontCamera, settings.mirrorCamera, retryTick) {
        var session: CameraMocapSession? = null
        if (hasPermission) {
            val s = CameraMocapSession(
                context = context,
                lifecycleOwner = lifecycleOwner,
                view = view,
                profile = profile,
                settings = settings,
                listener = object : CameraMocapSession.Listener {
                    override fun onTrackingStatus(st: TrackingStatus) {
                        status = st
                    }

                    override fun onCameraError(message: String) {
                        cameraError = message
                        cameraReady = false
                    }

                    override fun onCameraStarted(front: Boolean) {
                        cameraReady = true
                        cameraError = null
                        usingFront = front
                    }
                },
            )
            session = s
            activeSession = s
            cameraError = null
            cameraReady = false
            s.start()
        }
        onDispose {
            activeSession = null
            session?.stop()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            recorder?.stop()
        }
    }

    // recording timer
    LaunchedEffect(recording) {
        while (recording) {
            recElapsed = SystemClock.elapsedRealtime() - recStartMs
            delay(200)
        }
    }

    // ---------------- actions
    val doPhoto: () -> Unit = {
        if (!busy) {
            val skinNow = app.skins.current.value
            if (skinNow == null) {
                Toast.makeText(context, t("photo_failed"), Toast.LENGTH_SHORT).show()
            } else {
                busy = true
                scope.launch {
                    val pose = AvatarPose()
                    view.scene.snapshotPose(pose)
                    val ok = withContext(Dispatchers.IO) {
                        try {
                            val (w, h) = SceneBinding.photoSize(settings)
                            val bmp = PhotoExporter.render(
                                sharedContext = view.eglContext,
                                scene = view.scene,
                                skin = skinNow.bitmap,
                                model = skinNow.model,
                                bgBitmap = bgBitmap,
                                previewRenderer = view.renderer,
                                pose = pose,
                                width = w,
                                height = h,
                            )
                            val saved = MediaStoreSaver.saveImage(context, bmp, "skin3d_${System.currentTimeMillis()}", context.filesDir)
                            bmp.recycle()
                            saved != null
                        } catch (e: Throwable) {
                            false
                        }
                    }
                    busy = false
                    Toast.makeText(context, t(if (ok) "photo_saved" else "photo_failed"), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
    val gatedPhoto = rememberCaptureAction { doPhoto() }

    fun startRecording() {
        if (recording || busy) return
        val skinNow = app.skins.current.value ?: return
        val s = app.settings.settings.value
        val (w, h) = SceneBinding.videoSize(s.videoResolution, s)
        val fps = s.videoFps.coerceIn(15, 60)
        val bitrate = if (s.videoBitrateMbps > 0) s.videoBitrateMbps * 1_000_000
        else (w.toLong() * h * fps * 0.12).toInt().coerceIn(2_000_000, 16_000_000)
        val file = File(context.cacheDir, "rec_${System.currentTimeMillis()}.mp4")
        val rec = VideoRecorder(
            sharedContext = view.eglContext,
            width = w, height = h, fps = fps, bitrate = bitrate, outputFile = file,
            scene = view.scene,
            skin = skinNow.bitmap,
            model = skinNow.model,
            backgroundImage = if (s.background.type == BackgroundType.IMAGE) bgBitmap else null,
            previewRenderer = view.renderer,
        ) { out, err ->
            val saved = if (out != null) MediaStoreSaver.saveVideo(context, out, "skin3d_${System.currentTimeMillis()}") else null
            if (out != null) out.delete()
            scope.launch(Dispatchers.Main) {
                recording = false
                recorder = null
                busy = false
                Toast.makeText(
                    context,
                    if (saved != null) t("video_saved") else t("video_failed") + (err?.let { " ($it)" } ?: ""),
                    Toast.LENGTH_SHORT,
                ).show()
                if (exitAfterStop) {
                    exitAfterStop = false
                    onBack()
                }
            }
        }
        busy = true
        if (!rec.start()) {
            busy = false
            return
        }
        recorder = rec
        recStartMs = SystemClock.elapsedRealtime()
        recElapsed = 0
        recording = true
        if (s.background.type == BackgroundType.TRANSPARENT) {
            Toast.makeText(context, t("transparent_video_note"), Toast.LENGTH_LONG).show()
        } else {
            Toast.makeText(context, t("video_started"), Toast.LENGTH_SHORT).show()
        }
    }

    val gatedRecord = rememberCaptureAction {
        if (recording) {
            busy = true
            recorder?.stop()
        } else {
            startRecording()
        }
    }

    BackHandler {
        when {
            recording -> {
                exitAfterStop = true
                recorder?.stop()
            }
            else -> onBack()
        }
    }

    // ---------------- UI
    Box(Modifier.fillMaxSize().background(PixelColors.BgDeep)) {
        if (!hasPermission) {
            PermissionGate(
                t = t,
                denied = askedOnce,
                onRequest = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                onOpenSettings = {
                    try {
                        val intent = Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(intent)
                    } catch (_: Throwable) {
                    }
                },
                onBack = onBack,
            )
        } else {
            AvatarStage(view, Modifier.fillMaxSize())

            // dark gradients for overlay readability
            Box(
                Modifier.align(Alignment.TopCenter).fillMaxWidth().height(96.dp)
                    .background(Brush.verticalGradient(listOf(PixelColors.BgDeep.copy(alpha = 0.85f), Color.Transparent))),
            )
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(180.dp)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, PixelColors.BgDeep.copy(alpha = 0.92f)))),
            )

            // ---------- top bar
            Row(
                modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PixelIconButton(icon = "back", onClick = { if (recording) { exitAfterStop = true; recorder?.stop() } else onBack() }, size = 40.dp)
                Spacer(Modifier.width(8.dp))
                TrackingChip(status, t, Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                PixelIconButton(icon = "flip", onClick = {
                    val s = activeSession
                    if (s != null) s.switchCamera() else retryTick++
                }, size = 40.dp)
            }

            // ---------- recording indicator
            if (recording) {
                Row(
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 64.dp)
                        .background(PixelColors.RedDark, RoundedCornerShape(2.dp)).border(2.dp, PixelColors.Red, RoundedCornerShape(2.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(10.dp).background(PixelColors.Red))
                    Spacer(Modifier.width(6.dp))
                    PixelText("${t("recording")}  ${formatTime(recElapsed)}", color = PixelColors.Text, size = 12.sp, weight = FontWeight.ExtraBold)
                }
            }

            // ---------- camera error / starting
            if (cameraError != null) {
                Column(
                    modifier = Modifier.align(Alignment.Center).padding(24.dp)
                        .background(PixelColors.Panel.copy(alpha = 0.96f), RoundedCornerShape(3.dp))
                        .border(2.dp, PixelColors.Red, RoundedCornerShape(3.dp)).padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    PixelText(t("camera_error"), color = PixelColors.Red, size = 15.sp, weight = FontWeight.ExtraBold)
                    Spacer(Modifier.height(6.dp))
                    PixelText(cameraError ?: "", color = PixelColors.TextDim, size = 11.sp, weight = FontWeight.Normal, align = TextAlign.Center)
                    Spacer(Modifier.height(12.dp))
                    PixelButton(t("retry"), {
                        cameraError = null
                        cameraReady = false
                        view.restartRenderer()
                        retryTick++
                    }, icon = "flip", small = true)
                }
            } else if (!cameraReady) {
                Row(
                    modifier = Modifier.align(Alignment.Center)
                        .background(PixelColors.BgDeep.copy(alpha = 0.8f), RoundedCornerShape(2.dp)).padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PixelText(t("camera_starting"), color = PixelColors.TextDim, size = 12.sp, weight = FontWeight.Normal)
                }
            }

            // ---------- bottom controls
            Column(
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (status.estimated && cameraReady && !recording) {
                    PixelText(
                        t("estimated_note"), color = PixelColors.TextMuted, size = 9.sp, weight = FontWeight.Normal,
                        align = TextAlign.Center, maxLines = 2, modifier = Modifier.padding(horizontal = 8.dp),
                    )
                    Spacer(Modifier.height(6.dp))
                }
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    QuickBgChip(t("camera_bg"), settings.background.type == BackgroundType.CAMERA) {
                        app.settings.setBackground(app.settings.settings.value.background.copy(type = BackgroundType.CAMERA))
                    }
                    QuickBgChip(t("green_bg"), settings.background.type == BackgroundType.GREEN) {
                        app.settings.setBackground(app.settings.settings.value.background.copy(type = BackgroundType.GREEN))
                    }
                    QuickBgChip(t("transparent_bg"), settings.background.type == BackgroundType.TRANSPARENT) {
                        app.settings.setBackground(app.settings.settings.value.background.copy(type = BackgroundType.TRANSPARENT))
                    }
                    QuickBgChip(t("image_bg"), settings.background.type == BackgroundType.IMAGE) {
                        if (app.settings.settings.value.background.imageUri == null) onOpenBackgrounds()
                        else app.settings.setBackground(app.settings.settings.value.background.copy(type = BackgroundType.IMAGE))
                    }
                    QuickBgChip("⚙", false, onOpenBackgrounds)
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // photo button
                    Box(
                        modifier = Modifier
                            .size(62.dp)
                            .background(if (busy && !recording) PixelColors.PanelLight else PixelColors.Panel, RoundedCornerShape(6.dp))
                            .border(3.dp, PixelColors.Cyan, RoundedCornerShape(6.dp))
                            .then(Modifier),
                        contentAlignment = Alignment.Center,
                    ) {
                        PixelIconButton(
                            icon = "live", onClick = gatedPhoto, size = 52.dp,
                            background = Color.Transparent, border = Color.Transparent,
                            tint = if (busy && !recording) PixelColors.TextMuted else PixelColors.Text,
                        )
                    }
                    // record button
                    Box(
                        modifier = Modifier
                            .size(76.dp)
                            .background(if (recording) PixelColors.RedDark else PixelColors.Panel, RoundedCornerShape(8.dp))
                            .border(4.dp, if (recording) PixelColors.Red else PixelColors.Text, RoundedCornerShape(8.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        PixelIconButton(
                            icon = if (recording) "stop" else "rec",
                            onClick = gatedRecord,
                            size = 62.dp,
                            background = Color.Transparent,
                            border = Color.Transparent,
                            tint = if (recording) PixelColors.Red else PixelColors.Text,
                        )
                    }
                    // backgrounds shortcut
                    PixelIconButton(
                        icon = "image",
                        onClick = onOpenBackgrounds,
                        size = 56.dp,
                        tint = PixelColors.Gold,
                        background = PixelColors.Panel,
                        border = PixelColors.GoldDark,
                    )
                }
                if (busy && recording) {
                    Spacer(Modifier.height(6.dp))
                    PixelText(t("video_processing"), color = PixelColors.Gold, size = 10.sp, weight = FontWeight.Normal)
                }
                Spacer(Modifier.height(4.dp))
                PixelText(
                    "${t("video_resolution")}: ${t("resolution_${settings.videoResolution}")}  •  ${settings.videoFps} FPS  •  ${t("device_tier")}: ${t("tier_${profile.tier.name.lowercase()}")}",
                    color = PixelColors.TextMuted, size = 9.sp, weight = FontWeight.Normal, align = TextAlign.Center,
                )
            }
        }
    }
}

private fun formatTime(ms: Long): String {
    val total = (ms / 1000).toInt()
    val m = total / 60
    val s = total % 60
    return "%02d:%02d".format(m, s)
}

@Composable
private fun TrackingChip(status: TrackingStatus, t: (String) -> String, modifier: Modifier = Modifier) {
    val (label, color) = when (status.status) {
        TrackingStatus.TRACKING -> t("status_tracking") to PixelColors.Grass
        TrackingStatus.PARTIAL -> t("status_partial") to PixelColors.Gold
        TrackingStatus.LOST -> t("status_lost") to PixelColors.Red
        else -> t("status_idle") to PixelColors.TextDim
    }
    Row(
        modifier = modifier
            .background(PixelColors.BgDeep.copy(alpha = 0.82f), RoundedCornerShape(2.dp))
            .border(2.dp, color.copy(alpha = 0.8f), RoundedCornerShape(2.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(9.dp).background(color))
        Spacer(Modifier.width(6.dp))
        PixelText(label, color = color, size = 11.sp, weight = FontWeight.ExtraBold, maxLines = 1)
        Spacer(Modifier.width(8.dp))
        PixelText(
            "${status.fps.toInt()} ${t("status_fps")}  ${status.latencyMs.toInt()} ${t("status_ms")}",
            color = PixelColors.TextDim, size = 9.sp, weight = FontWeight.Normal, maxLines = 1,
        )
    }
}

@Composable
private fun QuickBgChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val bg = if (selected) PixelColors.Cyan else PixelColors.Panel.copy(alpha = 0.9f)
    val fg = if (selected) PixelColors.Black else PixelColors.Text
    Box(
        modifier = Modifier
            .background(bg, RoundedCornerShape(2.dp))
            .border(2.dp, if (selected) PixelColors.Black else PixelColors.Border, RoundedCornerShape(2.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 6.dp),
    ) {
        PixelText(text, color = fg, size = 11.sp, maxLines = 1)
    }
}

@Composable
private fun PermissionGate(
    t: (String) -> String,
    denied: Boolean,
    onRequest: () -> Unit,
    onOpenSettings: () -> Unit,
    onBack: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PixelIconButton(icon = "back", onClick = onBack, size = 40.dp)
            Spacer(Modifier.width(10.dp))
            PixelText(t("live_title"), size = 18.sp, weight = FontWeight.ExtraBold)
        }
        Spacer(Modifier.height(28.dp))
        PixelPanel(Modifier.fillMaxWidth()) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier.size(70.dp).background(PixelColors.Cyan.copy(alpha = 0.15f), RoundedCornerShape(4.dp)).border(2.dp, PixelColors.Cyan, RoundedCornerShape(4.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    PixelIcon("lock", size = 36.dp, tint = PixelColors.Cyan)
                }
                Spacer(Modifier.height(14.dp))
                PixelText(t("permission_title"), size = 17.sp, weight = FontWeight.ExtraBold, align = TextAlign.Center)
                Spacer(Modifier.height(10.dp))
                PixelText(
                    t("permission_body"), color = PixelColors.TextDim, size = 12.sp, weight = FontWeight.Normal,
                    align = TextAlign.Center, lineHeight = 18.sp,
                )
                if (denied) {
                    Spacer(Modifier.height(10.dp))
                    PixelText(t("permission_denied"), color = PixelColors.Red, size = 11.sp, weight = FontWeight.Normal, align = TextAlign.Center, lineHeight = 16.sp)
                }
                Spacer(Modifier.height(16.dp))
                PixelButton(
                    text = if (denied) t("open_settings") else t("permission_grant"),
                    onClick = if (denied) onOpenSettings else onRequest,
                    icon = "live",
                    modifier = Modifier.fillMaxWidth(),
                )
                if (denied) {
                    Spacer(Modifier.height(8.dp))
                    PixelButton(
                        text = t("permission_grant"),
                        onClick = onRequest,
                        color = PixelColors.PanelLight,
                        textColor = PixelColors.Text,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}
