package com.lyldz.rasit.data.repository

import com.lyldz.rasit.data.cache.WeatherCacheStore
import com.lyldz.rasit.data.model.CachedWeather
import com.lyldz.rasit.data.model.CitySummary
import com.lyldz.rasit.data.model.CitySummaryDataSource
import com.lyldz.rasit.data.model.SavedCity
import com.lyldz.rasit.data.model.ServerPreset
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.model.WeatherDataSource
import com.lyldz.rasit.data.model.WeatherError
import com.lyldz.rasit.data.model.WeatherException
import com.lyldz.rasit.data.weather.HttpOfflineException
import com.lyldz.rasit.data.weather.HttpRateLimitException
import com.lyldz.rasit.data.weather.HttpTimeoutException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

data class RefreshOutcome(
    val cached: CachedWeather?,
    val error: WeatherError?
)

/**
 * Şehirler listesi özeti sonucu: başarılı özetler `city.id -> summary` haritası; batch
 * (veya küçük listelerde tek tek fallback) hata verdiyse [error] dolu olur ve [summaries]
 * kısmi/boş olabilir.
 */
data class CitySummaryOutcome(
    val summaries: Map<String, CitySummary>,
    val error: WeatherError? = null
)

/** Hava durumu deposu sınırı; testlerde sahte uygulama ile değiştirilebilir. */
interface WeatherRepository {
    suspend fun loadCached(cityId: String): CachedWeather?

    suspend fun refresh(city: SavedCity, settings: Settings): RefreshOutcome

    /**
     * Kayıtlı şehirler için hafif liste özetleri. Varsayılan uygulama boş harita döner;
     * [CitySummaryDataSource] destekleyen veri kaynağı kullanan depo override eder.
     */
    suspend fun citySummaries(cities: List<SavedCity>, settings: Settings): CitySummaryOutcome =
        CitySummaryOutcome(emptyMap(), null)
}

/**
 * Çevrimdışı öncelikli depo: önce önbelleği döndürür, ağdan taze veri çekince
 * hem bellekteki sonucu hem de kalıcı JSON önbelleğini günceller.
 */
class DefaultWeatherRepository(
    private val cacheStore: WeatherCacheStore,
    private val dataSourceFactory: (Settings) -> WeatherDataSource
) : WeatherRepository {
    /** Her isteğe fetch başlangıcında verilen artan sıra numarası. */
    private val startSequences = ConcurrentHashMap<String, AtomicLong>()

    /** Şehir başına önbelleğe başarıyla yazılmış en yeni isteğin başlangıç sırası. */
    private val committedSequences = ConcurrentHashMap<String, AtomicLong>()
    private val cacheLocks = ConcurrentHashMap<String, Mutex>()

    override suspend fun loadCached(cityId: String): CachedWeather? = cacheStore.load(cityId)

    override suspend fun refresh(city: SavedCity, settings: Settings): RefreshOutcome {
        val previous = cacheStore.load(city.id)
        settings.customServerValidationError()?.let {
            return RefreshOutcome(previous, WeatherError.InvalidServer)
        }
        val source = try {
            dataSourceFactory(settings)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return RefreshOutcome(previous, WeatherError.InvalidServer)
        }
        // Nesil yalnız doğrulama + veri kaynağı kurulumundan sonra, gerçek fetch
        // başlangıcında alınır. Erken dönen geçersiz istekler sayaçları ilerletmez;
        // "en yeni başarılı yazım kazanır" — başarısız yeni istek eski başarıyı ezmez.
        val startSeq = startSequences.computeIfAbsent(city.id) { AtomicLong() }.incrementAndGet()
        return try {
            val cancellationCause = AtomicReference<CancellationException?>(null)
            val (forecast, airQuality) = try {
                coroutineScope {
                    val airQualityDeferred = async {
                        try {
                            source.fetchAirQuality(city.latitude, city.longitude)
                        } catch (e: CancellationException) {
                            cancellationCause.compareAndSet(null, e)
                            throw e
                        } catch (_: Exception) {
                            null
                        }
                    }
                    val forecastDeferred = async {
                        try {
                            source.fetchForecast(city.latitude, city.longitude)
                        } catch (e: CancellationException) {
                            cancellationCause.compareAndSet(null, e)
                            throw e
                        }
                    }
                    forecastDeferred.await() to airQualityDeferred.await()
                }
            } catch (e: CancellationException) {
                // async/await sınırında kopyalanan iptal istisnası yerine özgün örneği koru.
                throw cancellationCause.get() ?: e
            }
            val airQualityFailed = airQuality == null
            val lock = cacheLocks.computeIfAbsent(city.id) { Mutex() }
            var result: CachedWeather? = null
            try {
                lock.withLock {
                    val committed = committedSequences.computeIfAbsent(city.id) { AtomicLong() }
                    if (startSeq < committed.get()) {
                        // Bu istekten daha yeni başlamış bir istek zaten başarıyla yazdı;
                        // eski snapshot yeni veriyi ezmesin, güncel önbellek döner.
                        result = latestCachedOr(previous, city.id)
                    } else {
                        // AQ isteği başarısız olduysa önceki başarılı AQ korunur; hiç yoksa null.
                        val prior = if (airQualityFailed) latestCachedOr(previous, city.id) else null
                        val snapshot = CachedWeather(
                            forecast = forecast,
                            airQuality = airQuality ?: prior?.airQuality,
                            fetchedAt = forecast.fetchedAt,
                            airQualityFailed = airQualityFailed
                        )
                        result = snapshot
                        cacheStore.save(city.id, snapshot)
                        committed.set(startSeq)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Önbellek dosyası yazılamasa bile başarılı ağ sonucu kaybedilmez.
                if (result == null) {
                    result = CachedWeather(
                        forecast = forecast,
                        airQuality = airQuality,
                        fetchedAt = forecast.fetchedAt,
                        airQualityFailed = airQualityFailed
                    )
                }
            }
            RefreshOutcome(result, null)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            RefreshOutcome(latestCachedOr(previous, city.id), mapError(e, settings))
        }
    }

    override suspend fun citySummaries(
        cities: List<SavedCity>,
        settings: Settings
    ): CitySummaryOutcome {
        if (cities.isEmpty()) return CitySummaryOutcome(emptyMap(), null)
        settings.customServerValidationError()?.let {
            return CitySummaryOutcome(emptyMap(), WeatherError.InvalidServer)
        }
        val source = try {
            dataSourceFactory(settings)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return CitySummaryOutcome(emptyMap(), WeatherError.InvalidServer)
        }
        val summarySource = source as? CitySummaryDataSource
            ?: return CitySummaryOutcome(emptyMap(), null)

        val batchResult = LinkedHashMap<String, CitySummary>()
        val batchError: WeatherError? = try {
            for (chunk in cities.chunked(CitySummaryDataSource.MAX_BATCH_SIZE)) {
                val summaries = summarySource.fetchCitySummaries(chunk)
                chunk.forEachIndexed { index, city ->
                    summaries.getOrNull(index)?.let { batchResult[city.id] = it }
                }
            }
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapError(e, settings)
        }
        if (batchError == null) return CitySummaryOutcome(batchResult, null)
        // Tekil fallback yalnız kısmi/bozuk yanıt şekli için anlamlıdır (Parse veya
        // 400-499; 429 hariç). Zaman aşımı/ağ/kendi sunucu/5xx hatalarında her şehir
        // için yeniden denemek toplam süreyi N katına çıkarır; bu durumda önbellekteki
        // son özet korunur ve tek hata raporlanır. Tek şehirde batch zaten tek istektir.
        if (cities.size !in 2..FALLBACK_MAX_CITIES || !isFallbackEligible(batchError)) {
            return CitySummaryOutcome(emptyMap(), batchError)
        }

        // Küçük listelerde (tek hatalı öğe / beklenmeyen yanıt şekli) aynı veri kaynağıyla
        // tek tek kontrollü fallback; başarılı özetler korunur, ilk hata raporlanır.
        val fallbackResult = LinkedHashMap<String, CitySummary>()
        var fallbackError: WeatherError? = null
        for (city in cities) {
            try {
                val single = summarySource.fetchCitySummaries(listOf(city))
                single.getOrNull(0)?.let { fallbackResult[city.id] = it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (fallbackError == null) fallbackError = mapError(e, settings)
            }
        }
        if (fallbackResult.isEmpty() && fallbackError == null) fallbackError = batchError
        return CitySummaryOutcome(fallbackResult, fallbackError)
    }

    private suspend fun latestCachedOr(previous: CachedWeather?, cityId: String): CachedWeather? =
        try {
            cacheStore.load(cityId) ?: previous
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            previous
        }

    /** Hata türlerini kullanıcıya anlamlı [WeatherError]'a eşler (refresh ve şehir özetleri ortak). */
    private fun mapError(e: Exception, settings: Settings): WeatherError = when (e) {
        is HttpRateLimitException -> WeatherError.Server(429, e.responseBody)
        is HttpTimeoutException -> WeatherError.Timeout
        is HttpOfflineException ->
            if (settings.serverPreset == ServerPreset.CUSTOM) {
                WeatherError.CustomServerUnreachable
            } else {
                WeatherError.Network
            }
        is WeatherException -> e.error
        else -> WeatherError.Network
    }

    /**
     * Batch yanıtı yalnız biçim/öğe hatası nedeniyle başarısız olduysa (bozuk JSON veya
     * 400-499; 429 hariç) tek tek isteklere düşmek anlamlıdır. Ağ, zaman aşımı, 429 ve
     * 5xx hatalarında fallback yoktur.
     */
    private fun isFallbackEligible(error: WeatherError): Boolean = when (error) {
        is WeatherError.Parse -> true
        is WeatherError.Server -> error.code in 400..499 && error.code != 429
        else -> false
    }

    companion object {
        /** Batch hatasında tek tek fallback denenecek en fazla şehir sayısı. */
        const val FALLBACK_MAX_CITIES = 5
    }
}
