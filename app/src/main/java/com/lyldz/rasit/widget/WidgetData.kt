package com.lyldz.rasit.widget

import android.content.Context
import com.lyldz.rasit.RasitApplication
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.model.TempUnit
import com.lyldz.rasit.data.weather.ForecastSelector
import com.lyldz.rasit.util.WeatherCodes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

data class WidgetHour(
    val time: String,
    val temperatureC: Double?,
    val precipitationProbability: Int?
)

data class WidgetData(
    val cityName: String,
    val region: String,
    val temperatureC: Double,
    val condition: String,
    val weatherCode: Int,
    val isDay: Boolean,
    val hourly: List<WidgetHour>,
    val tempUnit: TempUnit,
    val updatedAt: Long,
    val utcOffsetSeconds: Int
)

object WidgetDataLoader {
    suspend fun load(context: Context): WidgetData? {
        val app = context.applicationContext as? RasitApplication ?: return null
        val container = app.container
        val settings = cancellableCatching { container.settingsRepository.settings.first() }.getOrDefault(Settings())
        val cities = cancellableCatching { container.cityRepository.cities.first() }.getOrDefault(emptyList())
        val selectedId = cancellableCatching { container.cityRepository.selectedCityId.first() }.getOrNull()
        val city = cities.firstOrNull { it.id == selectedId } ?: cities.firstOrNull() ?: return null
        val cached = container.weatherRepository.loadCached(city.id) ?: return null
        val forecast = cached.forecast
        val hours = ForecastSelector.next24Hours(forecast).drop(1).take(4).map { hour ->
            WidgetHour(
                time = hour.time,
                temperatureC = hour.temperatureC,
                precipitationProbability = hour.precipitationProbability
            )
        }
        return WidgetData(
            cityName = city.name,
            region = city.region,
            temperatureC = forecast.current.temperatureC,
            condition = WeatherCodes.describe(forecast.current.weatherCode),
            weatherCode = forecast.current.weatherCode,
            isDay = forecast.current.isDay,
            hourly = hours,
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
