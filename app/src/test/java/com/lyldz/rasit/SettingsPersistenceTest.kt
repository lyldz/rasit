package com.lyldz.rasit

import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.lyldz.rasit.data.local.DataStoreSettingsRepository
import com.lyldz.rasit.data.local.PrefKeys
import com.lyldz.rasit.data.model.ServerPreset
import com.lyldz.rasit.data.model.TempUnit
import com.lyldz.rasit.data.model.ThemeMode
import kotlinx.coroutines.CompletableJob
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * `DataStoreSettingsRepository` + gerçek (geçici klasördeki) `DataStore<Preferences>`
 * dosyasıyla kalıcılık sözleşmesi:
 *
 * - CUSTOM + adres, OPEN_METEO'ya geçilip uygulama yeniden açılsa da dosyada korunur.
 * - Başka bir ayar güncellenince özel sunucu adresi/ön ayarı alanları ezilmez.
 * - Eski/kısmi dosya ("OWN" veya yalnız URL) çökmeden OPEN_METEO + korunmuş URL'ye düşer.
 * - Bozuk dosya `ReplaceFileCorruptionHandler { emptyPreferences() }` ile sıfırlanır.
 */
class SettingsPersistenceTest {

    private class TempDataStoreDir {
        val dir: File = Files.createTempDirectory("rasit-settings-persistence").toFile()
        val file: File = File(dir, "rasit_prefs.preferences_pb")
        private var job: CompletableJob? = null

        fun open(withCorruptionHandler: Boolean = true): DataStore<Preferences> {
            val newJob = SupervisorJob()
            job = newJob
            return PreferenceDataStoreFactory.create(
                corruptionHandler = if (withCorruptionHandler) {
                    ReplaceFileCorruptionHandler { emptyPreferences() }
                } else {
                    null
                },
                scope = CoroutineScope(newJob + Dispatchers.IO),
                produceFile = { file }
            )
        }

        suspend fun close() {
            val current = job ?: return
            job = null
            current.cancelAndJoin()
        }

        fun delete() {
            dir.deleteRecursively()
        }
    }

    @Test
    fun prefKeys_keepStableStorageNames() {
        assertEquals("settings_server_preset", PrefKeys.SERVER_PRESET.name)
        assertEquals("settings_custom_server_url", PrefKeys.CUSTOM_SERVER_URL.name)
    }

    @Test
    fun customServerUrlSurvivesPresetSwitchAndRepositoryReopen() = runBlocking {
        val storage = TempDataStoreDir()
        val url = "https://sunucu.tailnet.ts.net:8445"
        try {
            val first = DataStoreSettingsRepository(storage.open())
            first.update {
                it.copy(serverPreset = ServerPreset.CUSTOM, customServerUrl = url)
            }
            assertEquals(url, first.settings.first().customServerUrl)

            // Open-Meteo'ya geç: adres dosyada korunmalı.
            first.update { it.copy(serverPreset = ServerPreset.OPEN_METEO) }
            val switched = first.settings.first()
            assertEquals(ServerPreset.OPEN_METEO, switched.serverPreset)
            assertEquals(url, switched.customServerUrl)
            storage.close()

            // Aynı dosyayı yeni bir DataStore/repository örneğiyle yeniden aç (uygulama açılışı).
            val reopenedRepo = DataStoreSettingsRepository(storage.open())
            val reopened = reopenedRepo.settings.first()
            assertEquals(ServerPreset.OPEN_METEO, reopened.serverPreset)
            assertEquals(url, reopened.customServerUrl)

            // Tekrar CUSTOM'a dönünce aynı adres gelir.
            reopenedRepo.update { it.copy(serverPreset = ServerPreset.CUSTOM) }
            val customAgain = reopenedRepo.settings.first()
            assertEquals(ServerPreset.CUSTOM, customAgain.serverPreset)
            assertEquals(url, customAgain.customServerUrl)
        } finally {
            storage.close()
            storage.delete()
        }
    }

    @Test
    fun updatingOtherSettingsKeepsCustomUrlAndPreset() = runBlocking {
        val storage = TempDataStoreDir()
        val url = "https://sunucu.tailnet.ts.net:8445"
        try {
            val repository = DataStoreSettingsRepository(storage.open())
            repository.update {
                it.copy(serverPreset = ServerPreset.CUSTOM, customServerUrl = url)
            }
            repository.update {
                it.copy(
                    theme = ThemeMode.DARK,
                    tempUnit = TempUnit.FAHRENHEIT,
                    rainThresholdPercent = 75
                )
            }

            val updated = repository.settings.first()
            assertEquals(ThemeMode.DARK, updated.theme)
            assertEquals(TempUnit.FAHRENHEIT, updated.tempUnit)
            assertEquals(75, updated.rainThresholdPercent)
            assertEquals(ServerPreset.CUSTOM, updated.serverPreset)
            assertEquals(url, updated.customServerUrl)
            storage.close()

            val reopened = DataStoreSettingsRepository(storage.open()).settings.first()
            assertEquals(ThemeMode.DARK, reopened.theme)
            assertEquals(TempUnit.FAHRENHEIT, reopened.tempUnit)
            assertEquals(ServerPreset.CUSTOM, reopened.serverPreset)
            assertEquals(url, reopened.customServerUrl)
        } finally {
            storage.close()
            storage.delete()
        }
    }

    @Test
    fun legacyFileWithOnlyCustomUrlFallsBackToOpenMeteoAndKeepsUrl() = runBlocking {
        val storage = TempDataStoreDir()
        val url = "https://eski.example.com:8445"
        try {
            val rawStore = storage.open()
            rawStore.edit { prefs ->
                prefs[PrefKeys.CUSTOM_SERVER_URL] = url
            }
            storage.close()

            val repository = DataStoreSettingsRepository(storage.open())
            val loaded = repository.settings.first()
            assertEquals(ServerPreset.OPEN_METEO, loaded.serverPreset)
            assertEquals(url, loaded.customServerUrl)
        } finally {
            storage.close()
            storage.delete()
        }
    }

    @Test
    fun legacyOwnPresetFallsBackToOpenMeteoWithoutLosingStoredUrl() = runBlocking {
        val storage = TempDataStoreDir()
        val url = "https://eski.example.com:8445"
        try {
            val rawStore = storage.open()
            rawStore.edit { prefs ->
                prefs[stringPreferencesKey("settings_server_preset")] = "OWN"
                prefs[stringPreferencesKey("settings_custom_server_url")] = url
            }
            storage.close()

            val repository = DataStoreSettingsRepository(storage.open())
            val loaded = repository.settings.first()
            assertEquals(ServerPreset.OPEN_METEO, loaded.serverPreset)
            assertEquals(url, loaded.customServerUrl)

            // Sonraki güncelleme bilinmeyen değeri temizler ama adresi korur.
            repository.update { it.copy(theme = ThemeMode.DARK) }
            val afterUpdate = repository.settings.first()
            assertEquals(ServerPreset.OPEN_METEO, afterUpdate.serverPreset)
            assertEquals(url, afterUpdate.customServerUrl)
        } finally {
            storage.close()
            storage.delete()
        }
    }

    @Test
    fun corruptedFileIsResetToDefaultsAndRemainsUsable() = runBlocking {
        val storage = TempDataStoreDir()
        val url = "https://sunucu.tailnet.ts.net:8445"
        try {
            storage.file.writeText("bozuk tercih dosyasi")
            val repository = DataStoreSettingsRepository(storage.open())
            val loaded = repository.settings.first()
            assertEquals(ServerPreset.OPEN_METEO, loaded.serverPreset)
            assertEquals("", loaded.customServerUrl)

            repository.update {
                it.copy(serverPreset = ServerPreset.CUSTOM, customServerUrl = url)
            }
            val saved = repository.settings.first()
            assertEquals(ServerPreset.CUSTOM, saved.serverPreset)
            assertEquals(url, saved.customServerUrl)
        } finally {
            storage.close()
            storage.delete()
        }
    }
}
