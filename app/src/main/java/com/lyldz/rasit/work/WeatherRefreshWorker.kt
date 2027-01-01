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
import com.lyldz.rasit.data.model.SavedCity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

/** İşçinin canlı bildirim için seçtiği eylem (saf karar; kolay test edilir). */
internal sealed interface LiveWeatherUpdate {
    data class Show(
        val forecast: Forecast,
        val cityName: String,
        val cityId: String
    ) : LiveWeatherUpdate

    data object Cancel : LiveWeatherUpdate
}

/**
 * Seçili şehir ve yenileme sonucuna göre canlı bildirim kararını verir:
 * - Canlı bildirim kapalıysa, seçili şehir yoksa veya o şehrin önbelleği yoksa iptal edilir
 *   (seçim değiştiyse eski şehrin bildirimi ekranda kalmaz).
 * - Yenileme başarısız olsa bile aynı şehrin son önbelleği varsa gösterilir; bayatlık
 *   geri sayımını [com.lyldz.rasit.alerts.LiveWeatherFormat] cihaz saatine göre gizler.
 */
internal fun resolveLiveWeatherUpdate(
    liveNotificationEnabled: Boolean,
    city: SavedCity?,
    cachedForecast: Forecast?
): LiveWeatherUpdate {
    if (!liveNotificationEnabled || city == null || cachedForecast == null) {
        return LiveWeatherUpdate.Cancel
    }
    return LiveWeatherUpdate.Show(
        forecast = cachedForecast,
        cityName = city.name,
        cityId = city.id
    )
}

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
            var selectedForecast: Forecast? = null
            if (city != null) {
                val outcome = container.weatherRepository.refresh(city, settings)
                if (outcome.error != null) hadError = true
                val cached = outcome.cached
                // Başarısız yenilemede de aynı şehrin son önbelleği kullanılabilir (bayat olabilir;
                // LiveWeatherFormat yaş kuralı geri sayımı gizler). Önbellek yoksa aşağıda iptal edilir.
                selectedForecast = cached?.forecast
                if (outcome.error == null && cached != null) {
                    val state = container.alertStateStore.load()
                    val now = System.currentTimeMillis()
                    // Ekran şeridiyle aynı ortak akış: minutely_15 + saatlik fallback, AQI/UV dahil.
                    val evaluation = WeatherAlertEvaluator.evaluateAll(
                        forecast = cached.forecast,
                        airQuality = cached.airQuality,
                        settings = settings,
                        state = state,
                        now = now,
                        cityName = city.name,
                        cityId = city.id
                    )
                    if (evaluation.alerts.isNotEmpty()) {
                        evaluation.alerts.forEach { container.notificationHelper.notifyAlert(it) }
                        container.alertStateStore.save(
                            WeatherAlertEvaluator.advanceState(state, evaluation.alerts, now)
                        )
                    }
                }
            }
            // Canlı bildirim her çalıştırmada seçili şehri yansıtır: şehir değiştiyse eski
            // şehrin bildirimi kalmaz; önbellek yoksa bildirim kaldırılır.
            when (
                val update = resolveLiveWeatherUpdate(
                    liveNotificationEnabled = settings.liveNotificationEnabled,
                    city = city,
                    cachedForecast = selectedForecast
                )
            ) {
                is LiveWeatherUpdate.Show -> container.notificationHelper.showLiveWeather(
                    update.forecast,
                    update.cityName,
                    settings,
                    update.cityId
                )
                LiveWeatherUpdate.Cancel -> container.notificationHelper.cancelLiveWeather()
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
