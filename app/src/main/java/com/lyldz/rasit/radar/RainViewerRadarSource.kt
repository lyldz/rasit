package com.lyldz.rasit.radar

import com.lyldz.rasit.data.model.RadarFrame
import com.lyldz.rasit.data.model.RadarTileSource
import com.lyldz.rasit.data.model.WeatherException
import com.lyldz.rasit.data.weather.HttpJsonClient
import com.lyldz.rasit.data.weather.HttpOfflineException
import com.lyldz.rasit.data.weather.HttpRateLimitException
import com.lyldz.rasit.data.weather.RainViewerParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * RainViewer kamu harita API'si üzerinden son 2 saatlik yağış karelerini sağlar.
 * Renk şeması 2 = Universal Blue, 512 px karolar, en yüksek zoom 7. Kişisel kullanım içindir.
 *
 * RainViewer geçiş notlarına göre `nowcast` (gelecek kareler) kaldırıldığı için
 * yalnızca `radar.past` kareleri kullanılır. Manifest isteği kısa ve sınırlı bir
 * geri çekilmeyle yeniden denenir; uzun `Retry-After` değerleri coroutine'i
 * uyutmaz, [RadarError.RateLimited] içinde cooldown bilgisi olarak döndürülür.
 * İptal (`CancellationException`) her zaman iletilir.
 */
class RainViewerRadarSource(
    private val endpoint: String = DEFAULT_ENDPOINT,
    private val http: HttpJsonClient = HttpJsonClient(),
    override val maxZoom: Int = MAX_ZOOM,
    private val colorScheme: Int = UNIVERSAL_BLUE,
    private val tileSize: Int = DEFAULT_TILE_SIZE,
    private val options: String = "1_1",
    private val maxAttempts: Int = DEFAULT_MAX_ATTEMPTS,
    private val initialBackoffMs: Long = DEFAULT_INITIAL_BACKOFF_MS,
    private val maxBackoffMs: Long = DEFAULT_MAX_BACKOFF_MS,
    private val maxInlineRetryAfterSeconds: Long = DEFAULT_MAX_INLINE_RETRY_AFTER_SECONDS,
    private val sleep: suspend (Long) -> Unit = { delay(it) }
) : RadarTileSource {

    override val colorSchemeName: String = "Universal Blue"

    override val attribution: String =
        "Yağış verisi: RainViewer (kişisel kullanım) · Harita: OpenFreeMap, OpenStreetMap"

    override suspend fun fetchFrames(): List<RadarFrame> = withContext(Dispatchers.IO) {
        fetchManifestWithRetry()
    }

    private suspend fun fetchManifestWithRetry(): List<RadarFrame> {
        val attempts = maxAttempts.coerceAtLeast(1)
        var attempt = 0
        while (attempt < attempts) {
            attempt++
            try {
                val body = http.get(endpoint)
                val frames = RainViewerParser.parse(
                    json = body,
                    maxZoom = maxZoom,
                    colorScheme = colorScheme,
                    tileSize = tileSize,
                    options = options
                )
                // Boş `past` listesi "yağış yok" değil, geçersiz manifest olarak ele alınır.
                if (frames.isEmpty()) throw RadarException(RadarError.Parse)
                return frames
            } catch (e: CancellationException) {
                throw e
            } catch (e: RadarException) {
                throw e
            } catch (e: HttpRateLimitException) {
                val rateLimited = RadarError.RateLimited(
                    retryAfterSeconds = e.retryAfterSeconds,
                    retryAfterEpochMs = e.retryAfterEpochMs
                )
                if (!canWaitInline(e.retryAfterSeconds) || attempt >= attempts) {
                    throw RadarException(rateLimited)
                }
                val waitMs = when (val seconds = e.retryAfterSeconds) {
                    null -> backoffMillis(attempt)
                    else -> secondsToMillis(seconds)
                }
                sleepIfNeeded(waitMs)
            } catch (_: HttpOfflineException) {
                if (attempt >= attempts) throw RadarException(RadarError.Offline)
                sleepBackoff(attempt)
            } catch (e: WeatherException) {
                val error = RadarError.fromWeatherError(e.error)
                if (!isRetryable(error) || attempt >= attempts) throw RadarException(error)
                sleepBackoff(attempt)
            } catch (_: Exception) {
                if (attempt >= attempts) throw RadarException(RadarError.Network)
                sleepBackoff(attempt)
            }
        }
        throw RadarException(RadarError.Network)
    }

    /**
     * `Retry-After` yoksa standart sınırlı backoff kullanılır. Varsa yalnızca kısa
     * ve makul sınır içindeki bekleme aynı çağrıda uygulanır; uzun bekleme bloklamaz.
     */
    private fun canWaitInline(retryAfterSeconds: Long?): Boolean {
        if (retryAfterSeconds == null) return true
        return retryAfterSeconds in 0L..maxInlineRetryAfterSeconds.coerceAtLeast(0L)
    }

    private fun secondsToMillis(seconds: Long): Long {
        if (seconds <= 0L) return 0L
        return if (seconds > Long.MAX_VALUE / MILLIS_PER_SECOND) {
            Long.MAX_VALUE
        } else {
            seconds * MILLIS_PER_SECOND
        }
    }

    private fun isRetryable(error: RadarError): Boolean = when (error) {
        RadarError.Offline, RadarError.Network -> true
        is RadarError.Server -> error.statusCode >= 500 || error.statusCode == 408
        is RadarError.RateLimited -> false
        RadarError.Parse, RadarError.InvalidServer -> false
    }

    private suspend fun sleepBackoff(failedAttempt: Int) {
        sleepIfNeeded(backoffMillis(failedAttempt))
    }

    private suspend fun sleepIfNeeded(waitMs: Long) {
        if (waitMs > 0L) sleep(waitMs)
    }

    private fun backoffMillis(failedAttempt: Int): Long {
        val cap = maxBackoffMs.coerceAtLeast(0L)
        var wait = initialBackoffMs.coerceIn(0L, cap)
        var remaining = (failedAttempt - 1).coerceAtLeast(0)
        while (remaining > 0 && wait > 0L && wait < cap) {
            wait = if (wait > cap / 2) cap else wait * 2
            remaining--
        }
        return wait
    }

    override fun tileUrlTemplate(frame: RadarFrame): String =
        frame.copy(maxZoom = maxZoom.coerceIn(1, 7), color = colorScheme, size = tileSize, options = options).tileUrlTemplate

    companion object {
        const val DEFAULT_ENDPOINT = "https://api.rainviewer.com/public/weather-maps.json"
        const val PUBLIC_STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"
        const val DARK_STYLE_URL = "https://tiles.openfreemap.org/styles/fiord"
        const val UNIVERSAL_BLUE = 2
        const val MAX_ZOOM = 7
        const val DEFAULT_TILE_SIZE = 512

        /** Manifest için kısa, sınırlı geri çekilme varsayılanları. */
        const val DEFAULT_MAX_ATTEMPTS = 3
        const val DEFAULT_INITIAL_BACKOFF_MS = 250L
        const val DEFAULT_MAX_BACKOFF_MS = 1_000L

        /**
         * Bu süreye kadar olan `Retry-After` beklemesi kısa kabul edilip sınırlı
         * deneme içinde beklenir; üzerindeki değerler hemen cooldown bilgisiyle döner.
         */
        const val DEFAULT_MAX_INLINE_RETRY_AFTER_SECONDS = 2L

        private const val MILLIS_PER_SECOND = 1_000L
    }
}
