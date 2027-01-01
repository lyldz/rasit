package com.lyldz.rasit

import com.lyldz.rasit.alerts.LiveWeatherFormat
import com.lyldz.rasit.alerts.LiveWeatherProgressMode
import com.lyldz.rasit.data.model.CurrentWeather
import com.lyldz.rasit.data.model.Forecast
import com.lyldz.rasit.data.model.HourlyPoint
import com.lyldz.rasit.data.model.SavedCity
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.work.LiveWeatherUpdate
import com.lyldz.rasit.work.resolveLiveWeatherUpdate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Saatte bir çalışan yenileme işçisinin canlı bildirim kararı (P1-01):
 * başarısız yenileme / şehir değişimi eski şehrin bildirimini bırakmaz.
 */
class WeatherRefreshWorkerTest {

    private val istanbul = SavedCity(
        id = "tr:34",
        name = "İstanbul",
        region = "İstanbul",
        latitude = 41.0,
        longitude = 29.0
    )
    private val ankara = SavedCity(
        id = "tr:06",
        name = "Ankara",
        region = "Ankara",
        latitude = 39.93,
        longitude = 32.85
    )

    private val hourFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:00")
    private val offset = ZoneOffset.ofHours(3)

    private fun forecast(city: String): Forecast = Forecast(
        timezone = "Europe/Istanbul",
        utcOffsetSeconds = 10800,
        fetchedAt = 1_800_000_000_000L,
        latitude = 41.0,
        longitude = 29.0,
        current = CurrentWeather(
            time = "2026-12-29T08:30",
            temperatureC = 8.0,
            apparentTemperatureC = 7.0,
            humidityPercent = 70,
            precipitationMm = 0.0,
            weatherCode = 2,
            cloudCoverPercent = 40,
            pressureHpa = 1015.0,
            windSpeedKmh = 10.0,
            windGustsKmh = 14.0,
            windDirectionDeg = 180,
            isDay = true,
            dewPointC = 4.0
        ),
        hourly = (0 until 12).map { index ->
            val time = LocalDateTime.of(2026, 12, 29, 8, 0).plusHours(index.toLong())
            val rain = index == 3
            HourlyPoint(
                time = time.format(hourFormatter),
                temperatureC = 8.0,
                precipitationProbability = if (rain) 80 else 0,
                precipitationMm = if (rain) 1.2 else 0.0,
                weatherCode = if (rain) 61 else 2,
                uvIndex = 0.5,
                humidityPercent = 70,
                windSpeedKmh = 10.0,
                windGustsKmh = 14.0,
                isDay = true
            )
        },
        daily = emptyList()
    )

    @Test
    fun selectedCityHasCache_showsThatCityWithFreshOrStaleForecast() {
        val ankaraForecast = forecast("Ankara")
        // Yenileme başarılı olsun ya da olmasın, seçili şehrin önbelleği gösterilir.
        val update = resolveLiveWeatherUpdate(
            liveNotificationEnabled = true,
            city = ankara,
            cachedForecast = ankaraForecast
        )
        assertEquals(LiveWeatherUpdate.Show(ankaraForecast, "Ankara", ankara.id), update)
    }

    @Test
    fun selectedCityChangedAndNewCityHasNoCache_cancelsPreviousCityNotification() {
        // İstanbul bildirimi açıktı; kullanıcı Ankara'yı seçti, yenileme başarısız ve Ankara
        // önbelleği yok → işçi Ankara için null önbellek görür ve eski İstanbul bildirimini iptal eder.
        val update = resolveLiveWeatherUpdate(
            liveNotificationEnabled = true,
            city = ankara,
            cachedForecast = null
        )
        assertEquals(LiveWeatherUpdate.Cancel, update)
    }

    @Test
    fun selectionChangedAndNewCityHasStaleCache_showsOnlyNewCity() {
        // Ankara'nın eski bir önbelleği var: gösterilen tahmin Ankara'ya ait olmalı, İstanbul'a değil.
        val ankaraForecast = forecast("Ankara")
        val update = resolveLiveWeatherUpdate(
            liveNotificationEnabled = true,
            city = ankara,
            cachedForecast = ankaraForecast
        )
        val show = update as LiveWeatherUpdate.Show
        assertEquals("Ankara", show.cityName)
        assertEquals(ankara.id, show.cityId)
        assertEquals(ankaraForecast, show.forecast)
        assertTrue("İstanbul adı taşınmamalı", !show.cityName.contains("İstanbul"))
    }

    @Test
    fun liveNotificationDisabled_orNoSelectedCity_cancels() {
        assertEquals(
            LiveWeatherUpdate.Cancel,
            resolveLiveWeatherUpdate(
                liveNotificationEnabled = false,
                city = istanbul,
                cachedForecast = forecast("İstanbul")
            )
        )
        assertEquals(
            LiveWeatherUpdate.Cancel,
            resolveLiveWeatherUpdate(
                liveNotificationEnabled = true,
                city = null,
                cachedForecast = forecast("İstanbul")
            )
        )
    }

    @Test
    fun staleCachedForecastForSelectedCity_neverShowsCountdown() {
        // İşçi başarısız yenilemede aynı şehrin bayat önbelleğini gösterebilir; canlı bildirim
        // geçmiş saati/geri sayımı göstermemeli, sade "Yağmur bekleniyor" + sıcaklık moduna düşmeli.
        val forecast = forecast("Ankara")
        val show = resolveLiveWeatherUpdate(
            liveNotificationEnabled = true,
            city = ankara,
            cachedForecast = forecast
        ) as LiveWeatherUpdate.Show
        val anchorLocal = LocalDateTime.of(2026, 12, 29, 8, 30)
        val anchorMs = anchorLocal.toEpochSecond(offset) * 1000L
        // Cihaz saati 10:30 (veri 2 saat bayat); yağış 11:00'de (30 dk sonra) bekleniyor.
        val content = LiveWeatherFormat.build(
            forecast = show.forecast,
            cityName = show.cityName,
            settings = Settings(rainThresholdPercent = 50),
            now = anchorMs + 2L * 60L * 60L * 1000L
        )
        assertEquals("Ankara · Parçalı bulutlu · Yağmur bekleniyor", content.title)
        assertNull(content.rainClock)
        assertNull(content.rainEtaMinutes)
        assertNull(content.rainProbability)
        assertEquals(LiveWeatherProgressMode.TEMPERATURE_RANGE, content.progressMode)
        assertTrue(content.text.contains("Yağmur bekleniyor"))
        assertTrue(!content.text.contains("Yağışa"))
    }
}
