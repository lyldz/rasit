package com.lyldz.rasit

import android.app.Application
import com.lyldz.rasit.di.AppContainer
import com.lyldz.rasit.radar.MapLibreBootstrap
import com.lyldz.rasit.work.RefreshScheduler

class RasitApplication : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        // MapLibre, MapView oluşturulmadan önce ana iş parçacığında bir kez başlatılmalıdır.
        // Başarısız olursa uygulama çökmez; radar ekranı hata durumu ve yeniden dene sunar.
        MapLibreBootstrap.ensureInitialized(this)
        container = AppContainer(this)
        container.notificationHelper.ensureChannel()
        RefreshScheduler.scheduleHourly(this)
    }
}
