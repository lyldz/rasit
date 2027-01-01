package com.lyldz.rasit.alerts

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.lyldz.rasit.MainActivity
import com.lyldz.rasit.R
import com.lyldz.rasit.data.model.Forecast
import com.lyldz.rasit.data.model.Settings

/** Bildirim sınırı; testlerde sahte uygulama ile değiştirilebilir. */
interface NotificationHelper {
    fun ensureChannel()

    fun showLiveWeather(
        forecast: Forecast,
        cityName: String,
        settings: Settings,
        cityId: String? = null
    )

    fun cancelLiveWeather()

    fun notifyAlert(alert: WeatherAlert)
}

class AndroidNotificationHelper(private val context: Context) : NotificationHelper {

    override fun ensureChannel() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val alertsChannel = NotificationChannel(
            CHANNEL_ID,
            "Hava uyarıları",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Yağmur ve şiddetli hava uyarıları"
        }
        val liveChannel = NotificationChannel(
            LIVE_CHANNEL_ID,
            "Canlı hava durumu",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Üst çubuk ve kilit ekranında sürekli hava durumu güncellemesi"
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
        }
        manager.createNotificationChannel(alertsChannel)
        manager.createNotificationChannel(liveChannel)
    }

    fun hasPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    fun areNotificationsEnabled(): Boolean =
        NotificationManagerCompat.from(context).areNotificationsEnabled()

    fun canPostPromotedNotifications(): Boolean =
        LiveWeatherNotification.canPostPromoted(context)

    /**
     * Canlı hava durumu bildirimini günceller; kapalıysa veya izin yoksa kaldırır/atlar.
     * API 36+ cihazlarda Android Canlı Güncellemeler API'si, alt sürümlerde sessiz sürekli bildirim kullanılır.
     */
    override fun showLiveWeather(
        forecast: Forecast,
        cityName: String,
        settings: Settings,
        cityId: String?
    ) {
        if (!settings.liveNotificationEnabled || !hasPermission() || !areNotificationsEnabled()) {
            cancelLiveWeather()
            return
        }
        ensureChannel()
        val content = LiveWeatherFormat.build(forecast, cityName, settings)
        runCatching {
            LiveWeatherNotification.show(context, LIVE_CHANNEL_ID, content, cityId)
        }
    }

    override fun cancelLiveWeather() {
        LiveWeatherNotification.cancel(context)
    }

    override fun notifyAlert(alert: WeatherAlert) {
        if (!hasPermission()) return
        ensureChannel()
        val destination = NotificationDeepLink.forAlert(alert.kind, alert.cityKey)
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            NotificationDeepLink.extrasFor(destination).forEach { (key, value) ->
                putExtra(key, value)
            }
        }
        val pending = PendingIntent.getActivity(
            context,
            alert.kind.ordinal,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_rasit)
            .setContentTitle(alert.title)
            .setContentText(alert.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(alert.body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pending)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID_BASE + alert.kind.ordinal, notification)
        } catch (_: SecurityException) {
            // İzin kaldırılmışsa sessizce geç.
        }
    }

    companion object {
        const val CHANNEL_ID = "weather_alerts"
        const val LIVE_CHANNEL_ID = "weather_live"
        private const val NOTIFICATION_ID_BASE = 2100
    }
}
