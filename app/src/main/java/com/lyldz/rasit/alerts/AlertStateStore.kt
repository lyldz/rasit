package com.lyldz.rasit.alerts

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.lyldz.rasit.data.local.PrefKeys
import com.lyldz.rasit.data.local.ensureCorruptionRecovery
import com.lyldz.rasit.data.local.getOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import java.io.IOException
import java.util.Base64

/** Uyarı bekleme durumu deposu sınırı; testlerde sahte uygulama ile değiştirilebilir. */
interface AlertStateStore {
    suspend fun load(): AlertState

    suspend fun save(state: AlertState)
}

/**
 * Şehir bazlı uyarı kayıtları kendi DataStore anahtarlarında (`alert_*_by_city_v2`)
 * saklanır; eski tek-kayıt `ALERT_LAST_*` anahtarları geriye uyum için okunmaya ve
 * yazılmaya devam eder. Böylece bir şehirdeki uyarı başka şehri susturmaz.
 */
class DataStoreAlertStateStore(private val dataStore: DataStore<Preferences>) : AlertStateStore {

    init {
        dataStore.ensureCorruptionRecovery()
    }

    override suspend fun load(): AlertState {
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
            lastRainAt = prefs.getOrNull(PrefKeys.ALERT_LAST_RAIN_AT)?.toLongOrNull() ?: 0L,
            lastRainSignature = prefs.getOrNull(PrefKeys.ALERT_LAST_RAIN_SIG),
            lastSevereAt = prefs.getOrNull(PrefKeys.ALERT_LAST_SEVERE_AT)?.toLongOrNull() ?: 0L,
            lastSevereSignature = prefs.getOrNull(PrefKeys.ALERT_LAST_SEVERE_SIG),
            rainByCity = decodeCityAlertRecords(prefs.getOrNull(RAIN_BY_CITY_KEY)),
            severeByCity = decodeCityAlertRecords(prefs.getOrNull(SEVERE_BY_CITY_KEY))
        )
    }

    override suspend fun save(state: AlertState) {
        dataStore.edit { prefs ->
            prefs[PrefKeys.ALERT_LAST_RAIN_AT] = state.lastRainAt.toString()
            state.lastRainSignature?.let { prefs[PrefKeys.ALERT_LAST_RAIN_SIG] = it }
                ?: prefs.remove(PrefKeys.ALERT_LAST_RAIN_SIG)
            prefs[PrefKeys.ALERT_LAST_SEVERE_AT] = state.lastSevereAt.toString()
            state.lastSevereSignature?.let { prefs[PrefKeys.ALERT_LAST_SEVERE_SIG] = it }
                ?: prefs.remove(PrefKeys.ALERT_LAST_SEVERE_SIG)
            writeCityRecords(prefs, RAIN_BY_CITY_KEY, state.rainByCity)
            writeCityRecords(prefs, SEVERE_BY_CITY_KEY, state.severeByCity)
        }
    }

    private fun writeCityRecords(
        prefs: MutablePreferences,
        key: Preferences.Key<String>,
        records: Map<String, AlertRecord>
    ) {
        if (records.isEmpty()) {
            prefs.remove(key)
        } else {
            prefs[key] = encodeCityAlertRecords(records)
        }
    }

    companion object {
        const val RAIN_BY_CITY_KEY_NAME = "alert_rain_by_city_v2"
        const val SEVERE_BY_CITY_KEY_NAME = "alert_severe_by_city_v2"
        private val RAIN_BY_CITY_KEY = stringPreferencesKey(RAIN_BY_CITY_KEY_NAME)
        private val SEVERE_BY_CITY_KEY = stringPreferencesKey(SEVERE_BY_CITY_KEY_NAME)
    }
}

/**
 * Şehir kayıt haritasını düz metne çevirir: `base64URL(şehir).base64URL(imza).zaman`
 * kayıtları `;` ile ayrılır. Base64 URL alfabesi `;` ve `.` içermez; imza yoksa orta
 * alan boş kalır. Bozuk/eksik kayıtlar sessizce atlanır (depo asla çökmez).
 */
internal fun encodeCityAlertRecords(records: Map<String, AlertRecord>): String {
    if (records.isEmpty()) return ""
    val encoder = Base64.getUrlEncoder().withoutPadding()
    fun encode(raw: String): String = encoder.encodeToString(raw.toByteArray(Charsets.UTF_8))
    return records.entries.joinToString(";") { (cityKey, record) ->
        val signature = record.signature?.let(::encode).orEmpty()
        "${encode(cityKey)}.$signature.${record.at}"
    }
}

/** [encodeCityAlertRecords] çıktısını güvenle geri okur; geçersiz parçaları atlar. */
internal fun decodeCityAlertRecords(raw: String?): Map<String, AlertRecord> {
    if (raw.isNullOrBlank()) return emptyMap()
    val decoder = Base64.getUrlDecoder()
    fun decode(value: String): String? = runCatching {
        String(decoder.decode(value), Charsets.UTF_8)
    }.getOrNull()
    val result = LinkedHashMap<String, AlertRecord>()
    for (entry in raw.split(';')) {
        if (entry.isBlank()) continue
        val parts = entry.split('.')
        if (parts.size != 3) continue
        val cityKey = decode(parts[0])?.takeIf { it.isNotBlank() } ?: continue
        val signature: String? = if (parts[1].isEmpty()) {
            null
        } else {
            decode(parts[1]) ?: continue
        }
        val at = parts[2].toLongOrNull() ?: continue
        result[cityKey] = AlertRecord(at = at, signature = signature)
    }
    return result
}
