package com.lyldz.rasit.work

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.lyldz.rasit.RasitApplication
import com.lyldz.rasit.alerts.WeatherAlertEvaluator
import com.lyldz.rasit.data.model.Forecast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

/**
 * Saatte bir çalışır: seçili şehrin önbelleğini yeniler, eşik aşılırsa
 * bildirim üretir ve widget'ları günceller.
 */
class WeatherRefreshWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? RasitApplication ?: return Result.success()
        val container = app.container
        return try {
            var hadError = false
            container.notificationHelper.ensureChannel()
            val settings = container.settingsRepository.settings.first()
            val cities = container.cityRepository.cities.first()
            val selectedId = container.cityRepository.selectedCityId.first()
            val city = cities.firstOrNull { it.id == selectedId } ?: cities.firstOrNull()
            var refreshedForecast: Forecast? = null
            if (city != null) {
                val outcome = container.weatherRepository.refresh(city, settings)
                if (outcome.error != null) hadError = true
                val cached = outcome.cached
                if (outcome.error == null && cached != null) {
                    refreshedForecast = cached.forecast
                    val state = container.alertStateStore.load()
                    val now = System.currentTimeMillis()
                    val alerts = WeatherAlertEvaluator.evaluate(
                        forecast = cached.forecast,
                        settings = settings,
                        state = state,
                        now = now,
                        cityName = city.name
                    )
                    if (alerts.isNotEmpty()) {
                        alerts.forEach { container.notificationHelper.notifyAlert(it) }
                        container.alertStateStore.save(
                            WeatherAlertEvaluator.advanceState(state, alerts, now)
                        )
                    }
                }
            }
            if (!settings.liveNotificationEnabled) {
                container.notificationHelper.cancelLiveWeather()
            } else if (city != null && refreshedForecast != null) {
                container.notificationHelper.showLiveWeather(refreshedForecast, city.name, settings)
            } else if (city == null) {
                container.notificationHelper.cancelLiveWeather()
            }
            container.widgetUpdater.updateAll()
            if (hadError) Result.retry() else Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Result.retry()
        }
    }
}

object RefreshScheduler {
    private const val UNIQUE_WORK_NAME = "rasit_hourly_weather_refresh"

    fun scheduleHourly(context: Context) {
        val request = PeriodicWorkRequestBuilder<WeatherRefreshWorker>(1, TimeUnit.HOURS)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }
}
