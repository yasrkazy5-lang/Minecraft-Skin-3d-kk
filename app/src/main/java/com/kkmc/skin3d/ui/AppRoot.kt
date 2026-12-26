package com.kkmc.skin3d.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kkmc.skin3d.Skin3dApp
import com.kkmc.skin3d.data.AppSettings
import com.kkmc.skin3d.perf.EffectiveProfile
import com.kkmc.skin3d.perf.PerformanceManager
import com.kkmc.skin3d.ui.ScreenKeys.ANIMATIONS
import com.kkmc.skin3d.ui.ScreenKeys.BACKGROUNDS
import com.kkmc.skin3d.ui.ScreenKeys.GALLERY
import com.kkmc.skin3d.ui.ScreenKeys.HOME
import com.kkmc.skin3d.ui.ScreenKeys.LIVE
import com.kkmc.skin3d.ui.ScreenKeys.SETTINGS
import com.kkmc.skin3d.ui.ScreenKeys.SKIN
import com.kkmc.skin3d.ui.ScreenKeys.STUDIO

object ScreenKeys {
    const val HOME = "home"
    const val SKIN = "skin"
    const val STUDIO = "studio"
    const val LIVE = "live"
    const val BACKGROUNDS = "backgrounds"
    const val ANIMATIONS = "animations"
    const val GALLERY = "gallery"
    const val SETTINGS = "settings"
}

@Composable
fun AppRoot(app: Skin3dApp) {
    val settings by app.settings.settings.collectAsStateSafe()
    val lang = settings.language
    val profile = remember(settings.perfMode, settings.previewFps, settings.fingers, settings.avatarShadows, app.device) {
        PerformanceManager.effective(app.device, settings)
    }
    var screen by rememberSaveable { mutableStateOf(HOME) }
    val t: (String) -> String = remember(lang) { { key -> Strings.t(lang, key) } }

    CompositionLocalProvider(LocalLayoutDirection provides if (lang == "ar") LayoutDirection.Rtl else LayoutDirection.Ltr) {
        BackHandler(enabled = screen != HOME && screen != LIVE) { screen = HOME }
        Box(Modifier.fillMaxSize().background(PixelColors.Bg)) {
            PixelBackdrop(Modifier.matchParentSize())
            Column(Modifier.fillMaxSize()) {
                if (screen != HOME && screen != LIVE) {
                    PixelTopBar(title = t(titleKey(screen)), onBack = { screen = HOME })
                }
                Box(Modifier.fillMaxSize()) {
                    when (screen) {
                        HOME -> HomeScreen(
                            app = app, settings = settings, profile = profile, t = t,
                            onNavigate = { screen = it },
                            onToggleLanguage = { app.settings.setLanguage(if (lang == "ar") "en" else "ar") },
                        )
                        SKIN -> SkinScreen(app, settings, t)
                        STUDIO -> StudioScreen(app, settings, profile, t)
                        LIVE -> LiveScreen(
                            app = app, settings = settings, profile = profile, t = t,
                            onBack = { screen = HOME },
                            onOpenBackgrounds = { screen = BACKGROUNDS },
                        )
                        BACKGROUNDS -> BackgroundsScreen(app, settings, t)
                        ANIMATIONS -> AnimationsScreen(app, settings, profile, t)
                        GALLERY -> GalleryScreen(app, settings, t)
                        SETTINGS -> SettingsScreen(app, settings, profile, t)
                        else -> HomeScreen(app, settings, profile, t, { screen = it }, { app.settings.setLanguage(if (lang == "ar") "en" else "ar") })
                    }
                }
            }
        }
    }
}

private fun titleKey(screen: String): String = when (screen) {
    SKIN -> "skin_title"
    STUDIO -> "studio_title"
    BACKGROUNDS -> "bg_title"
    ANIMATIONS -> "anim_title"
    GALLERY -> "gallery_title"
    SETTINGS -> "settings_title"
    else -> "app_name"
}

/** Subtle blocky backdrop with a cyan glow at the top. */
@Composable
fun PixelBackdrop(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        drawRect(
            brush = Brush.verticalGradient(
                listOf(Color(0xFF12303F), PixelColors.Bg, PixelColors.BgDeep),
                startY = 0f, endY = size.height,
            )
        )
        val cell = 28.dp.toPx()
        val cols = (size.width / cell).toInt() + 1
        val rows = (size.height / cell).toInt() + 1
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                if ((r * 7 + c * 13) % 11 == 0) {
                    drawRect(Color(0xFF1A3B4C).copy(alpha = 0.35f), Offset(c * cell, r * cell), Size(cell - 2f, cell - 2f))
                }
            }
        }
    }
}

@Composable
fun PixelTopBar(title: String, onBack: () -> Unit, trailing: (@Composable () -> Unit)? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(PixelColors.PanelDark)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PixelIconButton(icon = "back", onClick = onBack, size = 38.dp, contentDescription = "Back")
        Spacer(Modifier.width(12.dp))
        PixelText(title, size = 18.sp, weight = FontWeight.ExtraBold, modifier = Modifier.weight(1f), maxLines = 1)
        trailing?.invoke()
    }
    Box(Modifier.fillMaxWidth().height(3.dp).background(PixelColors.Border))
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).background(PixelColors.Cyan))
        Spacer(Modifier.width(8.dp))
        PixelText(text, color = PixelColors.TextDim, size = 12.sp, weight = FontWeight.ExtraBold)
    }
}

@Composable
fun HomeScreen(
    app: Skin3dApp,
    settings: AppSettings,
    profile: EffectiveProfile,
    t: (String) -> String,
    onNavigate: (String) -> Unit,
    onToggleLanguage: () -> Unit,
) {
    val scroll = rememberScrollState()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        // ---------- header
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .background(PixelColors.Cyan, RoundedCornerShape(6.dp))
                    .border(3.dp, PixelColors.Black, RoundedCornerShape(6.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.size(42.dp)) {
                    drawPixelPattern(PixelIcons.patterns["logo"] ?: emptyList(), PixelColors.Black)
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                PixelText(t("app_name"), size = 22.sp, weight = FontWeight.ExtraBold)
                PixelText(t("tagline"), color = PixelColors.TextDim, size = 11.sp, weight = FontWeight.Normal)
            }
            PixelChip(
                text = if (settings.language == "ar") "EN" else "عربي",
                selected = false,
                onClick = onToggleLanguage,
                accent = PixelColors.Gold,
            )
            Spacer(Modifier.width(8.dp))
            PixelIconButton(icon = "gear", onClick = { onNavigate(SETTINGS) }, size = 40.dp)
        }

        Spacer(Modifier.height(16.dp))

        // ---------- hero / live motion
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF0A3648), RoundedCornerShape(4.dp))
                .border(2.dp, PixelColors.Cyan, RoundedCornerShape(4.dp))
                .padding(16.dp),
        ) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.background(PixelColors.Grass, RoundedCornerShape(2.dp)).padding(horizontal = 6.dp, vertical = 2.dp)) {
                        PixelText(t("local_badge"), color = PixelColors.Black, size = 10.sp)
                    }
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.background(PixelColors.PanelLight, RoundedCornerShape(2.dp)).padding(horizontal = 6.dp, vertical = 2.dp)) {
                        PixelText("${t("device_tier")}: ${t("tier_${app.device.tier.name.lowercase()}")}", color = PixelColors.TextDim, size = 10.sp)
                    }
                }
                Spacer(Modifier.height(10.dp))
                PixelText(t("hero_title"), size = 22.sp, weight = FontWeight.ExtraBold, color = PixelColors.Text)
                Spacer(Modifier.height(4.dp))
                PixelText(t("hero_sub"), color = PixelColors.TextDim, size = 12.sp, weight = FontWeight.Normal)
                Spacer(Modifier.height(14.dp))
                PixelButton(
                    text = t("start_live"),
                    onClick = { onNavigate(LIVE) },
                    color = PixelColors.Cyan,
                    icon = "live",
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        Spacer(Modifier.height(20.dp))
        SectionLabel(t("quick_access"))
        Spacer(Modifier.height(12.dp))

        // ---------- grid
        val items = listOf(
            MenuItem(SKIN, "skin_title", "skin", PixelColors.Grass, "skin_hint"),
            MenuItem(STUDIO, "studio_title", "cube", PixelColors.Cyan, "drag_hint"),
            MenuItem(BACKGROUNDS, "bg_title", "image", PixelColors.Gold, "bg_change_live"),
            MenuItem(ANIMATIONS, "anim_title", "play", Color(0xFFB36BE0), "anim_dance"),
            MenuItem(GALLERY, "gallery_title", "gallery", Color(0xFFE57A44), "gallery_empty"),
            MenuItem(SETTINGS, "settings_title", "gear", PixelColors.TextDim, "perf_note"),
        )
        for (row in items.chunked(2)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (item in row) {
                    MenuCard(
                        title = t(item.titleKey),
                        icon = item.icon,
                        accent = item.accent,
                        modifier = Modifier.weight(1f),
                        onClick = { onNavigate(item.route) },
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth().background(PixelColors.PanelDark, RoundedCornerShape(2.dp)).padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PixelIcon("lock", size = 16.dp, tint = PixelColors.Grass)
            Spacer(Modifier.width(8.dp))
            PixelText(t("privacy_line"), color = PixelColors.TextDim, size = 11.sp, weight = FontWeight.Normal, modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(16.dp))
    }
}

data class MenuItem(val route: String, val titleKey: String, val icon: String, val accent: Color, val descKey: String)

@Composable
fun MenuCard(title: String, icon: String, accent: Color, modifier: Modifier = Modifier, onClick: () -> Unit, desc: String? = null) {
    Column(
        modifier = modifier
            .clickable(onClick = onClick)
            .padding(end = 3.dp, bottom = 3.dp)
            .background(PixelColors.BgDeep, RoundedCornerShape(3.dp))
            .padding(start = 3.dp, top = 3.dp)
            .background(PixelColors.Panel, RoundedCornerShape(3.dp))
            .border(2.dp, PixelColors.Border, RoundedCornerShape(3.dp))
            .padding(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .background(accent.copy(alpha = 0.18f), RoundedCornerShape(2.dp))
                .border(2.dp, accent, RoundedCornerShape(2.dp)),
            contentAlignment = Alignment.Center,
        ) {
            PixelIcon(icon, size = 24.dp, tint = accent)
        }
        Spacer(Modifier.height(10.dp))
        PixelText(title, size = 14.sp, weight = FontWeight.ExtraBold, maxLines = 1)
        if (desc != null) {
            Spacer(Modifier.height(2.dp))
            PixelText(desc, color = PixelColors.TextMuted, size = 10.sp, weight = FontWeight.Normal, maxLines = 2, lineHeight = 13.sp)
        }
    }
}
