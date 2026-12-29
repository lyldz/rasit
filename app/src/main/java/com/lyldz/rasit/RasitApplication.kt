package com.lyldz.rasit

import android.app.Application
import com.lyldz.rasit.di.AppContainer
import com.lyldz.rasit.work.RefreshScheduler

class RasitApplication : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.notificationHelper.ensureChannel()
        RefreshScheduler.scheduleHourly(this)
    }
}
