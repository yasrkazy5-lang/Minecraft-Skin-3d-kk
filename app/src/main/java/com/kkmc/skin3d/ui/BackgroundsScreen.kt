package com.kkmc.skin3d.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kkmc.skin3d.Skin3dApp
import com.kkmc.skin3d.data.AppSettings
import com.kkmc.skin3d.render.BackgroundConfig
import com.kkmc.skin3d.render.BackgroundType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun BackgroundsScreen(app: Skin3dApp, settings: AppSettings, t: (String) -> String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val bg = settings.background

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                val path = withContext(Dispatchers.IO) { SceneBinding.importBackgroundImage(context, uri) }
                if (path != null) {
                    app.settings.setBackground(app.settings.settings.value.background.copy(type = BackgroundType.IMAGE, imageUri = path))
                    Toast.makeText(context, t("bg_image_selected"), Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, t("bg_image_failed"), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun select(type: BackgroundType) {
        app.settings.setBackground(app.settings.settings.value.background.copy(type = type))
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        val options = listOf(
            Triple(BackgroundType.CAMERA, "camera_bg", "live"),
            Triple(BackgroundType.GREEN, "green_bg", "grid"),
            Triple(BackgroundType.TRANSPARENT, "transparent_bg", "grid"),
            Triple(BackgroundType.IMAGE, "image_bg", "image"),
            Triple(BackgroundType.COLOR, "color_bg", "cube"),
        )
        for (row in options.chunked(2)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for ((type, key, icon) in row) {
                    val selected = bg.type == type
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { select(type) }
                            .background(if (selected) PixelColors.PanelLight else PixelColors.Panel, RoundedCornerShape(3.dp))
                            .border(2.dp, if (selected) PixelColors.Gold else PixelColors.Border, RoundedCornerShape(3.dp))
                            .padding(10.dp),
                    ) {
                        Box(
                            modifier = Modifier.fillMaxWidth().height(64.dp).border(2.dp, PixelColors.Border).background(PixelColors.BgDeep),
                            contentAlignment = Alignment.Center,
                        ) {
                            when (type) {
                                BackgroundType.CAMERA -> Box(Modifier.fillMaxSize().background(Color(0xFF1B3B4C)), contentAlignment = Alignment.Center) {
                                    PixelIcon(icon, size = 30.dp, tint = PixelColors.Cyan)
                                }
                                BackgroundType.GREEN -> Box(Modifier.fillMaxSize().background(solid(bg.greenColor)))
                                BackgroundType.TRANSPARENT -> CheckerBackground(Modifier.fillMaxSize(), cell = 12.dp)
                                BackgroundType.IMAGE -> Box(Modifier.fillMaxSize().background(Color(0xFF203B4A)), contentAlignment = Alignment.Center) {
                                    PixelIcon(icon, size = 30.dp, tint = PixelColors.Gold)
                                }
                                BackgroundType.COLOR -> Box(Modifier.fillMaxSize().background(solid(bg.solidColor)))
                            }
                            if (selected) {
                                Box(Modifier.align(Alignment.TopEnd).padding(4.dp).background(PixelColors.Gold, RoundedCornerShape(2.dp)).padding(4.dp)) {
                                    PixelIcon("check", size = 12.dp, tint = PixelColors.Black)
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            PixelIcon(icon, size = 14.dp, tint = if (selected) PixelColors.Gold else PixelColors.TextDim)
                            Spacer(Modifier.width(6.dp))
                            PixelText(t(key), size = 13.sp, weight = FontWeight.ExtraBold, maxLines = 2)
                        }
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
            Spacer(Modifier.height(12.dp))
        }

        PixelButton(
            text = t("bg_pick_image"),
            onClick = { picker.launch("image/*") },
            icon = "image",
            color = PixelColors.Gold,
            modifier = Modifier.fillMaxWidth(),
        )

        if (bg.type == BackgroundType.GREEN) {
            Spacer(Modifier.height(18.dp))
            SectionLabel(t("bg_green_color"))
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val greens = listOf(0xFF00B140.toInt(), 0xFF00E676.toInt(), 0xFF00FF00.toInt(), 0xFF2D5BFF.toInt(), 0xFFFF2DD4.toInt())
                for (c in greens) {
                    Swatch(c, selected = bg.greenColor == c) {
                        app.settings.setBackground(app.settings.settings.value.background.copy(greenColor = c))
                    }
                }
            }
        }
        if (bg.type == BackgroundType.COLOR) {
            Spacer(Modifier.height(18.dp))
            SectionLabel(t("bg_solid_color"))
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val colors = listOf(0xFF162833.toInt(), 0xFF0E1B24.toInt(), 0xFF2B2140.toInt(), 0xFF3A1F1F.toInt(), 0xFFF2F2F2.toInt())
                for (c in colors) {
                    Swatch(c, selected = bg.solidColor == c) {
                        app.settings.setBackground(app.settings.settings.value.background.copy(solidColor = c))
                    }
                }
            }
        }

        Spacer(Modifier.height(18.dp))
        PixelPanel(Modifier.fillMaxWidth()) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PixelIcon("grid", size = 16.dp, tint = PixelColors.Cyan)
                    Spacer(Modifier.width(8.dp))
                    PixelText(t("bg_transparent_title"), size = 13.sp, weight = FontWeight.ExtraBold, color = PixelColors.Cyan)
                }
                Spacer(Modifier.height(8.dp))
                PixelText(t("bg_transparent_preview"), color = PixelColors.TextDim, size = 11.sp, weight = FontWeight.Normal, lineHeight = 15.sp)
                Spacer(Modifier.height(6.dp))
                PixelText(t("bg_transparent_export"), color = PixelColors.Text, size = 11.sp, weight = FontWeight.Normal, lineHeight = 15.sp)
                Spacer(Modifier.height(6.dp))
                PixelText(t("bg_transparent_video"), color = PixelColors.Gold, size = 11.sp, weight = FontWeight.Normal, lineHeight = 15.sp)
                Spacer(Modifier.height(8.dp))
                PixelText(t("bg_change_live"), color = PixelColors.TextMuted, size = 10.sp, weight = FontWeight.Normal, lineHeight = 14.sp)
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

fun solid(argb: Int): Color = Color(argb)

@Composable
fun Swatch(color: Int, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clickable(onClick = onClick)
            .background(solid(color), RoundedCornerShape(2.dp))
            .border(3.dp, if (selected) PixelColors.Gold else PixelColors.BgDeep, RoundedCornerShape(2.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) PixelIcon("check", size = 16.dp, tint = if (color == 0xFFF2F2F2.toInt()) PixelColors.Black else PixelColors.Text)
    }
}
