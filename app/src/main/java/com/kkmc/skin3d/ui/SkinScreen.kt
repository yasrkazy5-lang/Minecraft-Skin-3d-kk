package com.kkmc.skin3d.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kkmc.skin3d.Skin3dApp
import com.kkmc.skin3d.data.AppSettings
import com.kkmc.skin3d.skin.SkinFormat
import com.kkmc.skin3d.skin.SkinModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SkinScreen(app: Skin3dApp, settings: AppSettings, t: (String) -> String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val current by app.skins.current.collectAsStateSafe()
    val library by app.skins.library.collectAsStateSafe()
    var importing by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            importing = true
            scope.launch {
                val result = withContext(Dispatchers.IO) { app.skins.importFromUri(uri) }
                importing = false
                Toast.makeText(context, if (result.ok) t("skin_imported") else t("skin_failed"), Toast.LENGTH_SHORT).show()
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        SectionLabel(t("skin_current"))
        Spacer(Modifier.height(10.dp))
        PixelPanel(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.size(96.dp).border(2.dp, PixelColors.Border).background(PixelColors.BgDeep),
                    contentAlignment = Alignment.Center,
                ) {
                    CheckerBackground(Modifier.fillMaxSize(), cell = 12.dp)
                    current?.let { skin ->
                        Image(
                            bitmap = skin.bitmap.asImageBitmap(),
                            contentDescription = null,
                            filterQuality = FilterQuality.None,
                            modifier = Modifier.size(88.dp),
                        )
                    }
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    PixelText(current?.name ?: "-", size = 16.sp, weight = FontWeight.ExtraBold, maxLines = 1)
                    Spacer(Modifier.height(6.dp))
                    if (current != null) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PixelBadge(
                                text = t(if (current!!.model == SkinModel.SLIM) "model_slim_short" else "model_classic_short"),
                                color = if (current!!.model == SkinModel.SLIM) PixelColors.Gold else PixelColors.Cyan,
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        PixelText(
                            t(if (current!!.format == SkinFormat.LEGACY_64x32) "format_legacy" else "format_modern"),
                            color = PixelColors.TextDim, size = 11.sp, weight = FontWeight.Normal,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        PixelButton(
            text = if (importing) t("skin_importing") else t("skin_import"),
            onClick = { if (!importing) picker.launch("image/*") },
            enabled = !importing,
            icon = "plus",
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        PixelText(t("skin_hint"), color = PixelColors.TextDim, size = 11.sp, weight = FontWeight.Normal, lineHeight = 15.sp)

        Spacer(Modifier.height(20.dp))
        SectionLabel(t("skin_model"))
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PixelChip(t("model_auto"), settings.skinModelOverride == "auto", {
                app.settings.setSkinModelOverride("auto"); app.skins.setOverride("auto")
            })
            PixelChip(t("model_classic"), settings.skinModelOverride == "classic", {
                app.settings.setSkinModelOverride("classic"); app.skins.setOverride("classic")
            })
            PixelChip(t("model_slim"), settings.skinModelOverride == "slim", {
                app.settings.setSkinModelOverride("slim"); app.skins.setOverride("slim")
            })
        }

        Spacer(Modifier.height(20.dp))
        SectionLabel(t("skin_library"))
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            for (entry in library) {
                val selected = entry.key == current?.key
                Column(
                    modifier = Modifier
                        .width(96.dp)
                        .clickable { app.skins.select(entry.key) }
                        .background(if (selected) PixelColors.PanelLight else PixelColors.Panel, RoundedCornerShape(3.dp))
                        .border(2.dp, if (selected) PixelColors.Gold else PixelColors.Border, RoundedCornerShape(3.dp))
                        .padding(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.size(64.dp).background(PixelColors.BgDeep), contentAlignment = Alignment.Center) {
                        CheckerBackground(Modifier.fillMaxSize(), cell = 8.dp)
                        Image(
                            bitmap = entry.bitmap.asImageBitmap(),
                            contentDescription = null,
                            filterQuality = FilterQuality.None,
                            modifier = Modifier.size(60.dp),
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    PixelText(entry.name, size = 10.sp, maxLines = 1, align = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                    PixelText(
                        t(if (entry.builtin) "builtin" else "custom"),
                        color = if (entry.builtin) PixelColors.Grass else PixelColors.Gold,
                        size = 9.sp, weight = FontWeight.Normal, align = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
fun PixelBadge(text: String, color: Color) {
    Box(Modifier.background(color.copy(alpha = 0.18f), RoundedCornerShape(2.dp)).border(1.dp, color, RoundedCornerShape(2.dp)).padding(horizontal = 6.dp, vertical = 2.dp)) {
        PixelText(text, color = color, size = 10.sp)
    }
}
