package com.kkmc.skin3d

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.ui.Modifier
import com.kkmc.skin3d.ui.AppRoot
import com.kkmc.skin3d.ui.PixelColors

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as Skin3dApp
        setContent {
            Box(Modifier.fillMaxSize().background(PixelColors.Bg).systemBarsPadding()) {
                AppRoot(app)
            }
        }
    }
}
