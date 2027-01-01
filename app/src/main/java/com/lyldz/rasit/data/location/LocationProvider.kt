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
    const val GOOD_ACCURACY_METERS = 200f
    private const val FUTURE_GRACE_MS = 60_000L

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

    internal data class LastKnownCandidate(
        val provider: String,
        val timeMs: Long,
        val accuracyMeters: Float?,
        val latitude: Double,
        val longitude: Double
    )

    /**
     * Geçerli koordinatlı adaylar arasından en iyi son bilinen konumu seçer.
     * Öncelik sırası: taze + iyi doğruluk → taze (zayıf/bilinmeyen doğruluk) →
     * bayat + iyi doğruluk → bayat (zayıf/bilinmeyen doğruluk). Taze zayıf doğruluklu
     * bir NETWORK sabitlemesi, 2 dk önceki 15 m GPS sabitlemesini asla geçemez.
     */
    fun selectBestLastKnown(
        candidates: List<LastKnownCandidate>,
        nowMs: Long
    ): LastKnownCandidate? {
        val normalized = candidates
            .filter { Coordinates.isValid(it.latitude, it.longitude) }
            .map { candidate ->
                candidate.copy(accuracyMeters = candidate.accuracyMeters?.takeIf { accuracy ->
                    accuracy.isFinite() && accuracy > 0f
                })
            }
        return normalized.minWithOrNull(comparatorFor(nowMs))
    }

    /**
     * Son bilinen konum, taze ve iyi doğrulukluysa ağ/uydu araması yapmadan hemen
     * kullanılabilir. Aksi halde taze konum (FUSED → GPS → NETWORK) denenmelidir.
     */
    fun shouldUseLastKnownImmediately(candidate: LastKnownCandidate?, nowMs: Long): Boolean {
        if (candidate == null) return false
        if (!Coordinates.isValid(candidate.latitude, candidate.longitude)) return false
        if (!isRecent(candidate.timeMs, nowMs)) return false
        val accuracy = candidate.accuracyMeters ?: return false
        return accuracy.isFinite() && accuracy > 0f && accuracy <= GOOD_ACCURACY_METERS
    }

    /**
     * Taze konum ile son bilinen konumu aynı doğruluk/tazelik kurallarıyla yarıştırır;
     * böylece yeni ama düşük doğruluklu bir ağ konumu daha iyi bir son bilinen konumu ezmez.
     */
    fun selectFallbackLocation(
        fresh: LastKnownCandidate?,
        lastKnown: LastKnownCandidate?,
        nowMs: Long
    ): LastKnownCandidate? = selectBestLastKnown(listOfNotNull(fresh, lastKnown), nowMs)

    private fun isRecent(timeMs: Long, nowMs: Long): Boolean {
        val ageMs = nowMs - timeMs
        val overflowed = ((nowMs xor timeMs) and (nowMs xor ageMs)) < 0L
        return !overflowed && ageMs in -FUTURE_GRACE_MS..RECENT_LOCATION_MS
    }

    private fun tier(candidate: LastKnownCandidate, nowMs: Long): Int {
        val recent = isRecent(candidate.timeMs, nowMs)
        val goodAccuracy = candidate.accuracyMeters?.let { accuracy ->
            accuracy.isFinite() && accuracy > 0f && accuracy <= GOOD_ACCURACY_METERS
        } == true
        return when {
            recent && goodAccuracy -> 0
            recent -> 1
            goodAccuracy -> 2
            else -> 3
        }
    }

    private fun comparatorFor(nowMs: Long): Comparator<LastKnownCandidate> =
        Comparator { a, b ->
            val tierA = tier(a, nowMs)
            val tierB = tier(b, nowMs)
            if (tierA != tierB) return@Comparator tierA.compareTo(tierB)
            // Taze zayıf/bilinmeyen doğrulukta önce bilinen doğruluk (küçük olan) tercih edilir.
            if (tierA == 1) {
                val accuracyDiff = compareAccuracy(a.accuracyMeters, b.accuracyMeters)
                if (accuracyDiff != 0) return@Comparator accuracyDiff
            }
            val timeDiff = b.timeMs.compareTo(a.timeMs)
            if (timeDiff != 0) return@Comparator timeDiff
            if (tierA != 1) {
                val accuracyDiff = compareAccuracy(a.accuracyMeters, b.accuracyMeters)
                if (accuracyDiff != 0) return@Comparator accuracyDiff
            }
            priorityIndex(a.provider).compareTo(priorityIndex(b.provider))
        }

    private fun compareAccuracy(a: Float?, b: Float?): Int = when {
        a == null && b == null -> 0
        a == null -> 1
        b == null -> -1
        else -> a.compareTo(b)
    }

    private fun priorityIndex(provider: String): Int =
        LAST_KNOWN_PROVIDER_PRIORITY.indexOf(provider).let { if (it >= 0) it else Int.MAX_VALUE }
}

internal typealias LastKnownCandidate = LocationProviderPolicy.LastKnownCandidate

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

        val nowMs = System.currentTimeMillis()
        val lastKnownCandidates = LocationProviderPolicy.LAST_KNOWN_PROVIDER_PRIORITY
            .filter { provider -> runCatching { manager.isProviderEnabled(provider) }.getOrDefault(false) }
            .mapNotNull { provider ->
                runCatching { manager.getLastKnownLocation(provider) }
                    .getOrNull()
                    ?.toLastKnownCandidate(provider)
            }
        val bestLastKnown = LocationProviderPolicy.selectBestLastKnown(lastKnownCandidates, nowMs)

        if (bestLastKnown != null &&
            LocationProviderPolicy.shouldUseLastKnownImmediately(bestLastKnown, nowMs)
        ) {
            return@withContext GeoPoint(bestLastKnown.latitude, bestLastKnown.longitude)
        }

        // FUSED → GPS → NETWORK sırayla, toplam süre bütçesi içinde; geçersiz taze konum
        // (NaN vb.) geçerli son bilinen konumu gölgelemez (N5).
        val fresh = fetchFreshLocation(manager, enabledProviders)
        val selected = LocationProviderPolicy.selectFallbackLocation(
            fresh = fresh,
            lastKnown = bestLastKnown,
            nowMs = System.currentTimeMillis()
        )
        selected?.let { GeoPoint(it.latitude, it.longitude) }
    }

    private fun Location.toLastKnownCandidate(provider: String): LastKnownCandidate? {
        if (!Coordinates.isValid(latitude, longitude)) return null
        val normalizedAccuracy = if (hasAccuracy() && accuracy.isFinite() && accuracy > 0f) {
            accuracy
        } else {
            null
        }
        return LastKnownCandidate(
            provider = provider,
            timeMs = time,
            accuracyMeters = normalizedAccuracy,
            latitude = latitude,
            longitude = longitude
        )
    }

    /**
     * Sağlayıcıları öncelik sırasıyla dener; her biri kalan süreden payına düşeni alır.
     * Geçerli koordinat döndüren ilk sonuç kazanır; tümü boş/geçersizse `null`.
     */
    @SuppressLint("MissingPermission")
    private suspend fun fetchFreshLocation(
        manager: LocationManager,
        providers: List<String>
    ): LastKnownCandidate? {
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
            location?.toLastKnownCandidate(provider)?.let { return it }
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
