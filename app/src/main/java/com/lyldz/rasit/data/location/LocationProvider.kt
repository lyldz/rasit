package com.lyldz.rasit.data.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.lyldz.rasit.util.Coordinates
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

data class GeoPoint(val latitude: Double, val longitude: Double)

/**
 * Taze konum için sağlayıcı önceliği ve süre bütçesi (P2-13). Android API'lerinden bağımsız
 * saf karar katmanı; cihaz/izin durumundan bağımsız birim testiyle doğrulanır.
 *
 * Öncelik: FUSED → GPS → NETWORK. Ağ (NETWORK) tabanlı düşük doğruluklu konum tek başına
 * denenip bırakılmaz; GPS/FUSED önce denenir. Toplam süre [LOCATION_TIMEOUT_MS]'yi aşmaz;
 * kalan süre kalan sağlayıcılara paylaştırılır (her birine en az [MIN_PROVIDER_TIMEOUT_MS]).
 */
internal object LocationProviderPolicy {
    const val LOCATION_TIMEOUT_MS = 10_000L
    const val MIN_PROVIDER_TIMEOUT_MS = 2_500L
    const val RECENT_LOCATION_MS = 5L * 60L * 1000L

    /** Taze konum için denenecek sağlayıcı sırası: yüksek doğruluk önce. */
    val FRESH_PROVIDER_PRIORITY: List<String> = listOf(
        LocationManager.FUSED_PROVIDER,
        LocationManager.GPS_PROVIDER,
        LocationManager.NETWORK_PROVIDER
    )

    /** Son bilinen konum için taranacak sağlayıcılar (PASSIVE dahil). */
    val LAST_KNOWN_PROVIDER_PRIORITY: List<String> = FRESH_PROVIDER_PRIORITY +
        LocationManager.PASSIVE_PROVIDER

    fun enabledFreshProviders(isEnabled: (String) -> Boolean): List<String> =
        FRESH_PROVIDER_PRIORITY.filter { provider -> runCatching { isEnabled(provider) }.getOrDefault(false) }

    /** Tek sağlayıcıya ayrılacak süre: kalan süre / kalan sağlayıcı, alt sınır korunur. */
    fun sliceTimeoutMs(remainingMs: Long, providersLeft: Int): Long {
        if (remainingMs <= 0L) return 0L
        if (providersLeft <= 1) return remainingMs
        return (remainingMs / providersLeft)
            .coerceAtLeast(MIN_PROVIDER_TIMEOUT_MS)
            .coerceAtMost(remainingMs)
    }
}

/** Konum sağlayıcı sınırı; testlerde sahte uygulama ile değiştirilebilir. */
interface LocationProvider {
    suspend fun currentLocation(): GeoPoint?
}

class AndroidLocationProvider(private val context: Context) : LocationProvider {

    fun hasPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION)
        return fine == PackageManager.PERMISSION_GRANTED || coarse == PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission")
    override suspend fun currentLocation(): GeoPoint? = withContext(Dispatchers.IO) {
        if (!hasPermission()) return@withContext null
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return@withContext null
        val enabledProviders = LocationProviderPolicy.enabledFreshProviders { provider ->
            manager.isProviderEnabled(provider)
        }
        if (enabledProviders.isEmpty()) return@withContext null

        val lastKnown = LocationProviderPolicy.LAST_KNOWN_PROVIDER_PRIORITY
            .filter { provider -> runCatching { manager.isProviderEnabled(provider) }.getOrDefault(false) }
            .mapNotNull { provider -> runCatching { manager.getLastKnownLocation(provider) }.getOrNull() }
            .maxByOrNull { it.time }

        if (lastKnown != null &&
            System.currentTimeMillis() - lastKnown.time <= LocationProviderPolicy.RECENT_LOCATION_MS
        ) {
            lastKnown.toGeoPointOrNull()?.let { return@withContext it }
        }

        // FUSED → GPS → NETWORK sırayla, toplam süre bütçesi içinde; geçersiz taze konum
        // (NaN vb.) geçerli son bilinen konumu gölgelemez (N5).
        val fresh = fetchFreshLocation(manager, enabledProviders)
        return@withContext fresh?.toGeoPointOrNull() ?: lastKnown?.toGeoPointOrNull()
    }

    private fun Location.toGeoPointOrNull(): GeoPoint? =
        if (Coordinates.isValid(latitude, longitude)) GeoPoint(latitude, longitude) else null

    /**
     * Sağlayıcıları öncelik sırasıyla dener; her biri kalan süreden payına düşeni alır.
     * Geçerli koordinat döndüren ilk sonuç kazanır; tümü boş/geçersizse `null`.
     */
    @SuppressLint("MissingPermission")
    private suspend fun fetchFreshLocation(
        manager: LocationManager,
        providers: List<String>
    ): Location? {
        val deadline = SystemClock.elapsedRealtime() + LocationProviderPolicy.LOCATION_TIMEOUT_MS
        for ((index, provider) in providers.withIndex()) {
            val remaining = deadline - SystemClock.elapsedRealtime()
            if (remaining <= 0L) break
            val slice = LocationProviderPolicy.sliceTimeoutMs(
                remainingMs = remaining,
                providersLeft = providers.size - index
            )
            if (slice <= 0L) break
            val location = fetchFreshLocation(manager, provider, slice)
            if (location?.toGeoPointOrNull() != null) return location
        }
        return null
    }

    @SuppressLint("MissingPermission")
    private suspend fun fetchFreshLocation(
        manager: LocationManager,
        provider: String,
        timeoutMs: Long
    ): Location? {
        val signal = CancellationSignal()
        return try {
            withTimeoutOrNull(timeoutMs) {
                suspendCancellableCoroutine { continuation ->
                    try {
                        manager.getCurrentLocation(provider, signal, context.mainExecutor) { location ->
                            if (continuation.isActive) continuation.resume(location)
                        }
                        continuation.invokeOnCancellation { signal.cancel() }
                    } catch (_: SecurityException) {
                        if (continuation.isActive) continuation.resume(null)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        if (continuation.isActive) continuation.resume(null)
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        val REQUIRED_PERMISSIONS = arrayOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
    }
}
