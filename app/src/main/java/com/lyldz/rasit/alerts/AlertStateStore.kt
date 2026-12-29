package com.lyldz.rasit.alerts

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import com.lyldz.rasit.data.local.PrefKeys
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import java.io.IOException

class AlertStateStore(private val dataStore: DataStore<Preferences>) {

    suspend fun load(): AlertState {
        val prefs = try {
            dataStore.data.catch { error ->
                if (error is IOException) emit(emptyPreferences()) else throw error
            }.first()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return AlertState()
        }
        return AlertState(
            lastRainAt = prefs[PrefKeys.ALERT_LAST_RAIN_AT]?.toLongOrNull() ?: 0L,
            lastRainSignature = prefs[PrefKeys.ALERT_LAST_RAIN_SIG],
            lastSevereAt = prefs[PrefKeys.ALERT_LAST_SEVERE_AT]?.toLongOrNull() ?: 0L,
            lastSevereSignature = prefs[PrefKeys.ALERT_LAST_SEVERE_SIG]
        )
    }

    suspend fun save(state: AlertState) {
        dataStore.edit { prefs ->
            prefs[PrefKeys.ALERT_LAST_RAIN_AT] = state.lastRainAt.toString()
            state.lastRainSignature?.let { prefs[PrefKeys.ALERT_LAST_RAIN_SIG] = it }
                ?: prefs.remove(PrefKeys.ALERT_LAST_RAIN_SIG)
            prefs[PrefKeys.ALERT_LAST_SEVERE_AT] = state.lastSevereAt.toString()
            state.lastSevereSignature?.let { prefs[PrefKeys.ALERT_LAST_SEVERE_SIG] = it }
                ?: prefs.remove(PrefKeys.ALERT_LAST_SEVERE_SIG)
        }
    }
}
