package com.kkmc.skin3d.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kkmc.skin3d.Skin3dApp
import com.kkmc.skin3d.data.AppSettings
import com.kkmc.skin3d.perf.EffectiveProfile

@Composable
fun SettingsScreen(app: Skin3dApp, settings: AppSettings, profile: EffectiveProfile, t: (String) -> String) {
    val s = settings
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        // ---------------- language
        SectionLabel(t("language"))
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PixelChip("العربية", s.language == "ar", { app.settings.setLanguage("ar") })
            PixelChip("English", s.language == "en", { app.settings.setLanguage("en") })
        }

        // ---------------- performance
        Spacer(Modifier.height(20.dp))
        SectionLabel(t("performance"))
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((key, label) in listOf("auto" to "perf_auto", "low" to "perf_low", "medium" to "perf_medium", "high" to "perf_high")) {
                PixelChip(t(label), s.perfMode == key, { app.settings.setPerfMode(key) })
            }
        }
        Spacer(Modifier.height(8.dp))
        PixelText(t("perf_note"), color = PixelColors.TextDim, size = 11.sp, weight = FontWeight.Normal, lineHeight = 15.sp)
        Spacer(Modifier.height(10.dp))
        PixelPanel(Modifier.fillMaxWidth()) {
            Column {
                InfoRow(t("device_tier"), t("tier_${app.device.tier.name.lowercase()}"))
                InfoRow(t("device_cores"), app.device.cores.toString())
                InfoRow(t("device_ram"), "${app.device.ramMb} MB")
                InfoRow(t("device_gles"), app.device.glEsVersion)
                InfoRow(t("preview_fps"), "${profile.previewFps} FPS")
                InfoRow("Model", profile.poseModelAsset.substringAfterLast('/'))
            }
        }

        // ---------------- preview fps
        Spacer(Modifier.height(18.dp))
        SectionLabel(t("preview_fps"))
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (fps in listOf(24, 30, 60)) {
                PixelChip(t("fps_$fps"), s.previewFps == fps, { app.settings.setPreviewFps(fps) })
            }
        }

        // ---------------- video
        Spacer(Modifier.height(18.dp))
        SectionLabel(t("video_resolution"))
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (res in listOf("portrait_720p", "portrait_1080p", "square_720", "landscape_720p")) {
                PixelChip(t("resolution_$res"), s.videoResolution == res, { app.settings.setVideoResolution(res) })
            }
        }
        Spacer(Modifier.height(14.dp))
        SectionLabel(t("video_fps"))
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (fps in listOf(24, 30, 60)) {
                PixelChip(t("fps_$fps"), s.videoFps == fps, { app.settings.setVideoFps(fps) })
            }
        }
        Spacer(Modifier.height(14.dp))
        SectionLabel(t("photo_size"))
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((key, w, h) in listOf(Triple("photo_720", 720, 1280), Triple("photo_1080", 1080, 1920), Triple("photo_1440", 1440, 2560))) {
                PixelChip(t(key), s.photoWidth == w && s.photoHeight == h, {
                    app.settings.update { it.copy(photoWidth = w, photoHeight = h) }
                })
            }
        }

        // ---------------- camera
        Spacer(Modifier.height(18.dp))
        SectionLabel(t("camera_section"))
        Spacer(Modifier.height(10.dp))
        ToggleRow(t("front_camera"), s.useFrontCamera) { v -> app.settings.update { it.copy(useFrontCamera = v) } }
        ToggleRow(t("mirror_camera"), s.mirrorCamera) { v -> app.settings.update { it.copy(mirrorCamera = v) } }

        // ---------------- tracking & rendering
        Spacer(Modifier.height(18.dp))
        SectionLabel(t("tracking_section"))
        Spacer(Modifier.height(10.dp))
        ToggleRow(t("opt_fingers"), s.fingers) { v -> app.settings.update { it.copy(fingers = v) } }
        ToggleRow(t("opt_eyes"), s.eyeAnimation) { v -> app.settings.update { it.copy(eyeAnimation = v) } }
        ToggleRow(t("opt_ground_shadow"), s.groundShadow) { v -> app.settings.update { it.copy(groundShadow = v) } }
        ToggleRow(t("opt_avatar_shadows"), s.avatarShadows) { v -> app.settings.update { it.copy(avatarShadows = v) } }
        ToggleRow(t("opt_animations"), s.animationsEnabled) { v -> app.settings.update { it.copy(animationsEnabled = v) } }

        // ---------------- privacy
        Spacer(Modifier.height(18.dp))
        SectionLabel(t("privacy_section"))
        Spacer(Modifier.height(10.dp))
        PixelPanel(Modifier.fillMaxWidth()) {
            PixelText(t("privacy_text"), color = PixelColors.TextDim, size = 11.sp, weight = FontWeight.Normal, lineHeight = 17.sp)
        }
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        PixelText(label, color = PixelColors.TextDim, size = 11.sp, weight = FontWeight.Normal, modifier = Modifier.weight(1f))
        PixelText(value, color = PixelColors.Text, size = 11.sp, weight = FontWeight.Bold, align = TextAlign.End, maxLines = 1)
    }
}

@Composable
fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .background(PixelColors.Panel, RoundedCornerShape(2.dp))
            .border(2.dp, PixelColors.Border, RoundedCornerShape(2.dp))
            .clickable { onChange(!checked) }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PixelText(label, size = 12.sp, modifier = Modifier.weight(1f), maxLines = 2)
        Spacer(Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .background(if (checked) PixelColors.Grass else PixelColors.PanelDark, RoundedCornerShape(2.dp))
                .border(2.dp, if (checked) PixelColors.GrassDark else PixelColors.Border, RoundedCornerShape(2.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp),
        ) {
            PixelText(if (checked) "ON" else "OFF", color = if (checked) PixelColors.Black else PixelColors.TextDim, size = 11.sp)
        }
    }
}
