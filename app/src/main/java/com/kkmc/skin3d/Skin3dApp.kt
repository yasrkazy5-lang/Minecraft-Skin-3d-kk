package com.kkmc.skin3d

import android.app.Application
import com.kkmc.skin3d.data.GalleryRepository
import com.kkmc.skin3d.data.SettingsRepository
import com.kkmc.skin3d.data.SkinRepository
import com.kkmc.skin3d.perf.DeviceProfile
import com.kkmc.skin3d.perf.PerformanceManager

class Skin3dApp : Application() {
    lateinit var settings: SettingsRepository
        private set
    lateinit var skins: SkinRepository
        private set
    lateinit var gallery: GalleryRepository
        private set
    lateinit var device: DeviceProfile
        private set

    override fun onCreate() {
        super.onCreate()
        settings = SettingsRepository(this)
        skins = SkinRepository(this)
        gallery = GalleryRepository(this)
        device = PerformanceManager.detect(this)
        skins.initialize(settings.settings.value.skinModelOverride)
    }
}
