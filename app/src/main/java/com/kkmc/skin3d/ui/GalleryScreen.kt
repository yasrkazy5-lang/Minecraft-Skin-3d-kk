package com.kkmc.skin3d.ui

import android.content.Intent
import android.graphics.Bitmap
import android.widget.Toast
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.kkmc.skin3d.Skin3dApp
import com.kkmc.skin3d.data.AppSettings
import com.kkmc.skin3d.data.GalleryRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun GalleryScreen(app: Skin3dApp, settings: AppSettings, t: (String) -> String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    var items by remember { mutableStateOf<List<GalleryRepository.GalleryItem>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var refreshTick by remember { mutableStateOf(0) }
    var selected by remember { mutableStateOf<GalleryRepository.GalleryItem?>(null) }

    LaunchedEffect(refreshTick) {
        items = withContext(Dispatchers.IO) { app.gallery.query() }
        loaded = true
    }
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) refreshTick++ }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PixelText("${items.size}", color = PixelColors.TextDim, size = 12.sp, weight = FontWeight.Normal, modifier = Modifier.weight(1f))
            PixelButton(t("refresh"), { refreshTick++ }, small = true, color = PixelColors.PanelLight, textColor = PixelColors.Text, icon = "flip")
        }
        Spacer(Modifier.height(12.dp))
        if (loaded && items.isEmpty()) {
            PixelPanel(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PixelIcon("gallery", size = 28.dp, tint = PixelColors.TextMuted)
                    Spacer(Modifier.width(12.dp))
                    PixelText(t("gallery_empty"), color = PixelColors.TextDim, size = 12.sp, weight = FontWeight.Normal, lineHeight = 17.sp)
                }
            }
        } else {
            LazyVerticalGrid(columns = GridCells.Fixed(3), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(items, key = { it.uri.toString() }) { item ->
                    GalleryCell(app, item, onClick = { selected = item }, modifier = Modifier.aspectRatio(0.72f))
                }
            }
        }
    }

    selected?.let { item ->
        GalleryDialog(app, item, t, onDismiss = { selected = null }, onDeleted = { refreshTick++ })
    }
}

@Composable
private fun GalleryCell(app: Skin3dApp, item: GalleryRepository.GalleryItem, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val thumb by produceState<Bitmap?>(initialValue = null, item.uri) {
        value = withContext(Dispatchers.IO) { app.gallery.thumbnail(item, 320) }
    }
    Box(
        modifier = modifier
            .clickable(onClick = onClick)
            .background(PixelColors.PanelDark, RoundedCornerShape(2.dp))
            .border(2.dp, PixelColors.Border, RoundedCornerShape(2.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (item.isVideo) CheckerBackground(Modifier.fillMaxSize(), cell = 10.dp) else CheckerBackground(Modifier.fillMaxSize(), cell = 10.dp)
        thumb?.let {
            Image(bitmap = it.asImageBitmap(), contentDescription = item.name, modifier = Modifier.fillMaxSize())
        }
        if (item.isVideo) {
            Box(Modifier.align(Alignment.Center).background(PixelColors.Black.copy(alpha = 0.65f), RoundedCornerShape(2.dp)).padding(6.dp)) {
                PixelIcon("play", size = 22.dp, tint = PixelColors.Text)
            }
        }
    }
}

@Composable
private fun GalleryDialog(app: Skin3dApp, item: GalleryRepository.GalleryItem, t: (String) -> String, onDismiss: () -> Unit, onDeleted: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val full by produceState<Bitmap?>(initialValue = null, item.uri) {
        if (!item.isVideo) value = withContext(Dispatchers.IO) { app.gallery.thumbnail(item, 1400) }
    }
    Dialog(onDismissRequest = onDismiss) {
        PixelPanel(Modifier.fillMaxWidth(), background = PixelColors.Panel) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                PixelText(item.name, size = 13.sp, weight = FontWeight.ExtraBold, maxLines = 1, modifier = Modifier.fillMaxWidth(), align = TextAlign.Start)
                Spacer(Modifier.height(10.dp))
                Box(
                    Modifier.fillMaxWidth().height(360.dp).background(PixelColors.BgDeep, RoundedCornerShape(2.dp)).border(2.dp, PixelColors.Border),
                    contentAlignment = Alignment.Center,
                ) {
                    if (item.isVideo) {
                        CheckerBackground(Modifier.fillMaxSize(), cell = 12.dp)
                        AndroidView(
                            factory = { ctx ->
                                VideoView(ctx).apply {
                                    setVideoURI(item.uri)
                                    setOnPreparedListener { mp ->
                                        mp.isLooping = true
                                        start()
                                    }
                                    setOnErrorListener { _, _, _ -> true }
                                }
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        CheckerBackground(Modifier.fillMaxSize(), cell = 12.dp)
                        full?.let {
                            Image(bitmap = it.asImageBitmap(), contentDescription = item.name, modifier = Modifier.fillMaxSize())
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PixelButton(t("share"), {
                        try {
                            val intent = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(item.uri, if (item.isVideo) "video/mp4" else "image/png")
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            context.startActivity(intent)
                        } catch (e: Throwable) {
                            Toast.makeText(context, e.message ?: "No app found", Toast.LENGTH_SHORT).show()
                        }
                    }, small = true, color = PixelColors.Cyan, modifier = Modifier.weight(1f))
                    PixelButton(t("delete"), {
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) { app.gallery.delete(item) }
                            if (ok) {
                                Toast.makeText(context, t("deleted"), Toast.LENGTH_SHORT).show()
                                onDeleted()
                                onDismiss()
                            }
                        }
                    }, small = true, color = PixelColors.Red, textColor = PixelColors.Text, icon = "trash", modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.height(6.dp))
                PixelButton(t("close"), onDismiss, small = true, color = PixelColors.PanelLight, textColor = PixelColors.Text, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}
