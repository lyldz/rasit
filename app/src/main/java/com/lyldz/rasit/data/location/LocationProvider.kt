package com.lyldz.rasit.data.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import com.lyldz.rasit.util.Coordinates
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

data class GeoPoint(val latitude: Double, val longitude: Double)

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
        val enabledProviders = buildList {
            if (manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) add(LocationManager.NETWORK_PROVIDER)
            if (manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) add(LocationManager.GPS_PROVIDER)
        }
        if (enabledProviders.isEmpty()) return@withContext null

        val lastKnown = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            .filter { provider -> runCatching { manager.isProviderEnabled(provider) }.getOrDefault(false) }
            .mapNotNull { provider -> runCatching { manager.getLastKnownLocation(provider) }.getOrNull() }
            .maxByOrNull { it.time }

        if (lastKnown != null && System.currentTimeMillis() - lastKnown.time <= RECENT_LOCATION_MS) {
            lastKnown.toGeoPointOrNull()?.let { return@withContext it }
        }

        val fresh = fetchFreshLocation(manager, enabledProviders.first())
        val chosen = fresh ?: lastKnown
        chosen?.toGeoPointOrNull()
    }

    private fun Location.toGeoPointOrNull(): GeoPoint? =
        if (Coordinates.isValid(latitude, longitude)) GeoPoint(latitude, longitude) else null

    @SuppressLint("MissingPermission")
    private suspend fun fetchFreshLocation(manager: LocationManager, provider: String): Location? {
        val signal = CancellationSignal()
        return try {
            withTimeoutOrNull(LOCATION_TIMEOUT_MS) {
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
        private const val LOCATION_TIMEOUT_MS = 10_000L
        private const val RECENT_LOCATION_MS = 5L * 60L * 1000L
        val REQUIRED_PERMISSIONS = arrayOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
    }
}
