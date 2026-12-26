package com.kkmc.skin3d.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.kkmc.skin3d.Skin3dApp
import com.kkmc.skin3d.capture.MediaStoreSaver
import com.kkmc.skin3d.capture.PhotoExporter
import com.kkmc.skin3d.data.AppSettings
import com.kkmc.skin3d.mocap.Animations
import com.kkmc.skin3d.mocap.AvatarPose
import com.kkmc.skin3d.perf.EffectiveProfile
import com.kkmc.skin3d.render.AvatarSurfaceView
import com.kkmc.skin3d.render.SceneMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 3D stage that hosts the [AvatarSurfaceView] and forwards drag gestures for 360° rotation. */
@Composable
fun AvatarStage(view: AvatarSurfaceView, modifier: Modifier = Modifier, onDrag: ((Float, Float) -> Unit)? = null) {
    AndroidView(
        factory = { view },
        modifier = modifier.then(
            if (onDrag != null) {
                Modifier.pointerInput(view) {
                    detectDragGestures { change, drag ->
                        change.consume()
                        onDrag(drag.x, drag.y)
                    }
                }
            } else Modifier
        ),
    )
}

/** Requests the legacy storage permission only when needed (Android 9 and lower). */
@Composable
fun rememberCaptureAction(onGranted: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val latest by rememberUpdatedState(onGranted)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) latest()
        else Toast.makeText(context, "Storage permission is needed to save on this Android version", Toast.LENGTH_SHORT).show()
    }
    return {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        ) latest()
        else launcher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }
}

/** Renders a photo of the current scene (studio / animations) and stores it in the gallery. */
suspend fun captureScenePhoto(context: Context, app: Skin3dApp, view: AvatarSurfaceView, bgBitmap: android.graphics.Bitmap?): Boolean {
    val skin = app.skins.current.value ?: return false
    val pose = AvatarPose()
    view.scene.snapshotPose(pose)
    val settings = app.settings.settings.value
    val (w, h) = SceneBinding.photoSize(settings)
    return withContext(Dispatchers.IO) {
        try {
            val bmp = PhotoExporter.render(
                sharedContext = if (view.scene.background.type == com.kkmc.skin3d.render.BackgroundType.CAMERA) view.eglContext else null,
                scene = view.scene,
                skin = skin.bitmap,
                model = skin.model,
                bgBitmap = bgBitmap,
                previewRenderer = null,
                pose = pose,
                width = w,
                height = h,
            )
            val saved = MediaStoreSaver.saveImage(context, bmp, "skin3d_${System.currentTimeMillis()}", context.filesDir)
            bmp.recycle()
            saved != null
        } catch (t: Throwable) {
            false
        }
    }
}

/** Drives the scene's manual pose with a procedural animation. */
@Composable
fun rememberAnimationDriver(view: AvatarSurfaceView, animId: String, enabled: Boolean) {
    LaunchedEffect(animId, enabled, view) {
        val pose = AvatarPose()
        val startNs = System.nanoTime()
        while (isActive) {
            withFrameNanos { }
            val tSec = ((System.nanoTime() - startNs) / 1_000_000_000.0).toFloat()
            if (enabled) Animations.apply(animId, pose, tSec) else pose.reset()
            view.scene.setManualPose(pose)
        }
    }
}

@Composable
fun StudioScreen(app: Skin3dApp, settings: AppSettings, profile: EffectiveProfile, t: (String) -> String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val view = remember { AvatarSurfaceView(context) }
    val bgBitmap = rememberBackgroundBitmap(settings.background.imageUri)
    var animId by rememberSaveable { mutableStateOf("idle") }
    var autoRotate by rememberSaveable { mutableStateOf(true) }
    var capturing by remember { mutableStateOf(false) }

    BindScene(view, app, settings, profile, SceneMode.STUDIO, bgBitmap)
    LaunchedEffect(autoRotate, view) { view.scene.orbitAutoRotate = autoRotate }
    LaunchedEffect(view) { view.scene.zoom = 1f; view.scene.orbitPitchDeg = -4f }
    rememberAnimationDriver(view, animId, settings.animationsEnabled)

    val doCapture: () -> Unit = {
        if (!capturing) {
            capturing = true
            scope.launch {
                val ok = captureScenePhoto(context, app, view, bgBitmap)
                capturing = false
                Toast.makeText(context, t(if (ok) "photo_saved" else "photo_failed"), Toast.LENGTH_SHORT).show()
            }
        }
    }
    val gatedCapture = rememberCaptureAction { doCapture() }

    Column(Modifier.fillMaxSize()) {
        // ---------- stage
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(PixelColors.BgDeep),
        ) {
            AvatarStage(
                view = view,
                modifier = Modifier.fillMaxSize(),
                onDrag = { dx, dy ->
                    autoRotate = false
                    view.scene.orbitAutoRotate = false
                    view.scene.orbitYawDeg += dx * 0.45f
                    view.scene.orbitPitchDeg = (view.scene.orbitPitchDeg + dy * 0.22f).coerceIn(-30f, 45f)
                },
            )
            Box(Modifier.align(Alignment.TopStart).padding(12.dp).background(PixelColors.BgDeep.copy(alpha = 0.7f), RoundedCornerShape(2.dp)).padding(horizontal = 8.dp, vertical = 4.dp)) {
                PixelText(t("drag_hint"), color = PixelColors.TextDim, size = 10.sp, weight = FontWeight.Normal)
            }
            Row(Modifier.align(Alignment.TopEnd).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PixelIconButton(
                    icon = "play", onClick = { autoRotate = !autoRotate },
                    tint = if (autoRotate) PixelColors.Gold else PixelColors.TextDim, size = 38.dp,
                )
                PixelIconButton(
                    icon = "cube", onClick = {
                        autoRotate = false; view.scene.orbitAutoRotate = false
                        view.scene.orbitYawDeg = 28f; view.scene.orbitPitchDeg = -4f
                    },
                    size = 38.dp,
                )
            }
            // gradient so the controls stay readable over the stage
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(40.dp)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, PixelColors.BgDeep.copy(alpha = 0.85f)))),
            )
        }

        // ---------- controls
        Column(Modifier.fillMaxWidth().background(PixelColors.PanelDark).padding(12.dp)) {
            SectionLabel(t("animation"))
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (anim in Animations.all) {
                    PixelChip(t("anim_${anim.id}"), animId == anim.id, { animId = anim.id })
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                PixelChip(t("auto_rotate"), autoRotate, { autoRotate = !autoRotate }, accent = PixelColors.Gold)
                Spacer(Modifier.weight(1f))
                PixelButton(
                    text = if (capturing) t("loading") else t("capture_photo"),
                    onClick = gatedCapture,
                    icon = "live",
                    enabled = !capturing,
                    small = true,
                )
            }
        }
    }
}

@Composable
fun AnimationsScreen(app: Skin3dApp, settings: AppSettings, profile: EffectiveProfile, t: (String) -> String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val view = remember { AvatarSurfaceView(context) }
    val bgBitmap = rememberBackgroundBitmap(settings.background.imageUri)
    var animId by rememberSaveable { mutableStateOf("wave") }
    var capturing by remember { mutableStateOf(false) }

    BindScene(view, app, settings, profile, SceneMode.STUDIO, bgBitmap)
    LaunchedEffect(view) {
        view.scene.orbitAutoRotate = true
        view.scene.orbitYawDeg = 22f
        view.scene.orbitPitchDeg = -4f
        view.scene.zoom = 1f
    }
    rememberAnimationDriver(view, animId, true)

    val doCapture: () -> Unit = {
        if (!capturing) {
            capturing = true
            scope.launch {
                val ok = captureScenePhoto(context, app, view, bgBitmap)
                capturing = false
                Toast.makeText(context, t(if (ok) "photo_saved" else "photo_failed"), Toast.LENGTH_SHORT).show()
            }
        }
    }
    val gatedCapture = rememberCaptureAction { doCapture() }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Box(Modifier.fillMaxWidth().height(380.dp).background(PixelColors.BgDeep)) {
            AvatarStage(
                view = view,
                modifier = Modifier.fillMaxSize(),
                onDrag = { dx, dy ->
                    view.scene.orbitAutoRotate = false
                    view.scene.orbitYawDeg += dx * 0.45f
                    view.scene.orbitPitchDeg = (view.scene.orbitPitchDeg + dy * 0.22f).coerceIn(-30f, 45f)
                },
            )
        }
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            SectionLabel(t("animations"))
            Spacer(Modifier.height(10.dp))
            for (row in Animations.all.chunked(3)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (anim in row) {
                        PixelButton(
                            text = t("anim_${anim.id}"),
                            onClick = { animId = anim.id },
                            selected = animId == anim.id,
                            small = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (row.size < 3) repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
                Spacer(Modifier.height(8.dp))
            }
            Spacer(Modifier.height(8.dp))
            PixelButton(
                text = if (capturing) t("loading") else t("capture_photo"),
                onClick = gatedCapture,
                icon = "live",
                enabled = !capturing,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
