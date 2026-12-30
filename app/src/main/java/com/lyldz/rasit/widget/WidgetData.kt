package com.lyldz.rasit.widget

import android.content.Context
import com.lyldz.rasit.RasitApplication
import com.lyldz.rasit.data.model.Forecast
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.model.TempUnit
import com.lyldz.rasit.data.weather.ForecastSelector
import com.lyldz.rasit.util.WeatherCodes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

data class WidgetHour(
    val time: String,
    val temperatureC: Double?,
    val precipitationProbability: Int?,
    val precipitationMm: Double? = null
)

data class WidgetData(
    val cityName: String,
    val region: String,
    val temperatureC: Double,
    val condition: String,
    val weatherCode: Int,
    val isDay: Boolean,
    val hourly: List<WidgetHour>,
    val curveHours: List<WidgetHour> = emptyList(),
    val tempUnit: TempUnit,
    val updatedAt: Long,
    val utcOffsetSeconds: Int
)

object WidgetDataLoader {
    /** Orta (4x2) widget'ta gösterilen saat sayısı (mevcut saatten sonraki 4 saat). */
    const val MEDIUM_WIDGET_HOURS = 4
    const val MEDIUM_WIDGET_SKIP = 1

    /** "Saatlik Eğri" (4x2) widget'ında gösterilen 6 saatlik pencere. */
    const val CURVE_WIDGET_HOURS = 6
    const val CURVE_WIDGET_SKIP = 0

    /**
     * Saf saat seçimi: [ForecastSelector.next24Hours] sonucundan [skip] saat atlanır,
     * en fazla [count] saat güvenli biçimde [WidgetHour]'a eşlenir. Geçersiz
     * (sonlu olmayan/aralık dışı) değerler `null`'a indirgenir; liste sırası korunur.
     */
    fun selectHours(forecast: Forecast, skip: Int, count: Int): List<WidgetHour> {
        if (count <= 0) return emptyList()
        return ForecastSelector.next24Hours(forecast)
            .drop(skip.coerceAtLeast(0))
            .take(count)
            .map { hour ->
                WidgetHour(
                    time = hour.time,
                    temperatureC = hour.temperatureC?.takeIf { it.isFinite() },
                    precipitationProbability = hour.precipitationProbability?.takeIf { it in 0..100 },
                    precipitationMm = hour.precipitationMm?.takeIf { it.isFinite() && it >= 0.0 }
                )
            }
    }

    suspend fun load(context: Context): WidgetData? {
        val app = context.applicationContext as? RasitApplication ?: return null
        val container = app.container
        val settings = cancellableCatching { container.settingsRepository.settings.first() }.getOrDefault(Settings())
        val cities = cancellableCatching { container.cityRepository.cities.first() }.getOrDefault(emptyList())
        val selectedId = cancellableCatching { container.cityRepository.selectedCityId.first() }.getOrNull()
        val city = cities.firstOrNull { it.id == selectedId } ?: cities.firstOrNull() ?: return null
        val cached = container.weatherRepository.loadCached(city.id) ?: return null
        val forecast = cached.forecast
        val hours = selectHours(forecast, skip = MEDIUM_WIDGET_SKIP, count = MEDIUM_WIDGET_HOURS)
        val curveHours = selectHours(forecast, skip = CURVE_WIDGET_SKIP, count = CURVE_WIDGET_HOURS)
        return WidgetData(
            cityName = city.name,
            region = city.region,
            temperatureC = forecast.current.temperatureC,
            condition = WeatherCodes.describe(forecast.current.weatherCode),
            weatherCode = forecast.current.weatherCode,
            isDay = forecast.current.isDay,
            hourly = hours,
            curveHours = curveHours,
            tempUnit = settings.tempUnit,
            updatedAt = cached.fetchedAt,
            utcOffsetSeconds = forecast.utcOffsetSeconds
        )
    }

    private suspend fun <T> cancellableCatching(block: suspend () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
}
