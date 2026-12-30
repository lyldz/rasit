@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.lyldz.rasit

import androidx.lifecycle.viewModelScope
import com.lyldz.rasit.data.DownloadResult
import com.lyldz.rasit.data.UpdateInfo
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.model.TempUnit
import com.lyldz.rasit.data.model.ThemeMode
import com.lyldz.rasit.ui.SettingsViewModel
import com.lyldz.rasit.ui.UpdateUiState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.advanceUntilIdle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SettingsViewModelTest {

    private fun updateInfo(
        version: String = "99.0.0",
        downloadUrl: String = "https://github.com/lyldz/rasit/releases/download/v99.0.0/app-release.apk"
    ): UpdateInfo = UpdateInfo(
        version = version,
        downloadUrl = downloadUrl,
        notes = "",
        sizeBytes = 1024L
    )

    @Test
    fun settingsUpdate_persistsToRepositoryAndUpdatesState() = vmTest {
        val deps = TestContainer()
        val vm = deps.settingsViewModel()
        try {
            advanceUntilIdle()
            assertEquals(Settings(), vm.settings.value)

            vm.updateSettings {
                it.copy(theme = ThemeMode.DARK, tempUnit = TempUnit.FAHRENHEIT)
            }
            advanceUntilIdle()
            assertEquals(ThemeMode.DARK, deps.settings.state.value.theme)
            assertEquals(TempUnit.FAHRENHEIT, deps.settings.state.value.tempUnit)
            assertEquals(TempUnit.FAHRENHEIT, vm.settings.value.tempUnit)
            assertEquals(1, deps.settings.updates.size)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun checkForUpdates_guardsConcurrentChecksAndAppliesLatestAttempt() = vmTest {
        val deps = TestContainer()
        val gate = CompletableDeferred<UpdateInfo?>()
        deps.updater.fetchLatestHandler = { gate.await() }
        val vm = deps.settingsViewModel()
        try {
            advanceUntilIdle()
            vm.checkForUpdates()
            advanceUntilIdle()
            assertEquals(UpdateUiState.Checking, vm.updateState.value)
            assertEquals(1, deps.updater.fetchCount.get())

            // Checking sırasında ikinci istek yok sayılır.
            vm.checkForUpdates()
            advanceUntilIdle()
            assertEquals(1, deps.updater.fetchCount.get())
            assertEquals(UpdateUiState.Checking, vm.updateState.value)

            val newer = updateInfo(version = "99.0.0")
            gate.complete(newer)
            advanceUntilIdle()
            assertEquals(UpdateUiState.Available(newer), vm.updateState.value)

            val gate2 = CompletableDeferred<UpdateInfo?>()
            deps.updater.fetchLatestHandler = { gate2.await() }
            vm.checkForUpdates()
            advanceUntilIdle()
            assertEquals(UpdateUiState.Checking, vm.updateState.value)
            assertEquals(2, deps.updater.fetchCount.get())
            gate2.complete(updateInfo(version = "0.0.1"))
            advanceUntilIdle()
            assertEquals(UpdateUiState.UpToDate, vm.updateState.value)

            val gate3 = CompletableDeferred<UpdateInfo?>()
            deps.updater.fetchLatestHandler = { gate3.await() }
            vm.checkForUpdates()
            advanceUntilIdle()
            gate3.complete(null)
            advanceUntilIdle()
            val failed = vm.updateState.value as UpdateUiState.Failed
            assertTrue(failed.message.contains("Güncelleme bilgisi alınamadı"))
            assertEquals(3, deps.updater.fetchCount.get())
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun updateDownload_waitsForForegroundStateFlowBeforeRequestingInstall() = vmTest {
        val deps = TestContainer()
        deps.foreground.state.value = false
        val apk = File.createTempFile("rasit-test-", ".apk")
        try {
            apk.writeText("apk")
            deps.updater.downloadHandler = { _, onProgress ->
                onProgress(512L, 1024L)
                DownloadResult.Ok(apk)
            }
            val info = updateInfo()
            val vm = deps.settingsViewModel()
            try {
                advanceUntilIdle()
                vm.startUpdateDownload(info)
                advanceUntilIdle()
                assertEquals(
                    UpdateUiState.ReadyToInstall(info, apk, autoInstall = true),
                    vm.updateState.value
                )
                assertNull(vm.installRequest.value)
                assertEquals(listOf(info), deps.updater.downloads)

                // ReadyToInstall/Installing durumunda denetleme yeniden başlatılmaz.
                vm.checkForUpdates()
                advanceUntilIdle()
                assertEquals(0, deps.updater.fetchCount.get())

                // Arka planda manuel kurulum ve resume kurulum isteği üretmez.
                vm.installReadyUpdate()
                advanceUntilIdle()
                assertEquals(
                    UpdateUiState.ReadyToInstall(info, apk, autoInstall = true),
                    vm.updateState.value
                )
                vm.onUpdateResume()
                advanceUntilIdle()
                assertEquals(1, vm.updateResumeTick.value)
                assertEquals(
                    UpdateUiState.ReadyToInstall(info, apk, autoInstall = true),
                    vm.updateState.value
                )
                assertNull(vm.installRequest.value)

                // Ön plana dönünce Activity'nin başlatacağı kurulum isteği yayınlanır.
                deps.foreground.state.value = true
                vm.onUpdateResume()
                advanceUntilIdle()
                assertEquals(2, vm.updateResumeTick.value)
                assertEquals(UpdateUiState.Installing(info, apk), vm.updateState.value)
                val firstRequest = vm.installRequest.value
                assertNotNull(firstRequest)
                assertEquals(info, firstRequest!!.info)
                assertEquals(apk, firstRequest.apkFile)
                vm.onInstallLaunched(firstRequest.id)
                assertNull(vm.installRequest.value)
                assertEquals(UpdateUiState.Installing(info, apk), vm.updateState.value)

                // Kurulumdan dönüş ReadyToInstall(autoInstall=false) olur; manuel kurulum tekrar istek üretir.
                vm.onUpdateResume()
                advanceUntilIdle()
                assertEquals(3, vm.updateResumeTick.value)
                assertEquals(
                    UpdateUiState.ReadyToInstall(info, apk, autoInstall = false),
                    vm.updateState.value
                )
                vm.installReadyUpdate()
                advanceUntilIdle()
                assertEquals(UpdateUiState.Installing(info, apk), vm.updateState.value)
                val secondRequest = vm.installRequest.value
                assertNotNull(secondRequest)
                assertTrue(secondRequest!!.id > firstRequest.id)
                vm.onInstallLaunched(secondRequest.id)
                assertNull(vm.installRequest.value)
            } finally {
                vm.viewModelScope.cancel()
            }
        } finally {
            apk.delete()
        }
    }

    @Test
    fun updateDownload_foregroundDirectInstallAndFailureSafety() = vmTest {
        val deps = TestContainer()
        deps.foreground.state.value = true
        val apk = File.createTempFile("rasit-test-", ".apk")
        try {
            apk.writeText("apk")
            val info = updateInfo()
            deps.updater.downloadHandler = { _, _ -> DownloadResult.Ok(apk) }
            val vm = deps.settingsViewModel()
            try {
                advanceUntilIdle()
                vm.startUpdateDownload(info)
                advanceUntilIdle()
                assertEquals(UpdateUiState.Installing(info, apk), vm.updateState.value)
                val request = vm.installRequest.value
                assertNotNull(request)
                assertEquals(apk, request!!.apkFile)
                vm.onInstallLaunched(request.id)
                assertNull(vm.installRequest.value)

                // İndirme hatası kurulum isteği üretmez ve güvenli hata durumuna geçer.
                val info2 = updateInfo(
                    downloadUrl = "https://github.com/lyldz/rasit/releases/download/v99.0.0/app-release-2.apk"
                )
                deps.updater.downloadHandler = { _, _ -> DownloadResult.HashMismatch }
                vm.startUpdateDownload(info2)
                advanceUntilIdle()
                val failed = vm.updateState.value as UpdateUiState.Failed
                assertTrue(failed.message.contains("SHA-256"))
                assertEquals(info2, failed.info)
                assertNull(vm.installRequest.value)

                // Activity kurulum intentini başlatamazsa güvenli hata durumuna geçer.
                val info3 = updateInfo(
                    downloadUrl = "https://github.com/lyldz/rasit/releases/download/v99.0.0/app-release-3.apk"
                )
                deps.updater.downloadHandler = { _, _ -> DownloadResult.Ok(apk) }
                vm.startUpdateDownload(info3)
                advanceUntilIdle()
                assertEquals(UpdateUiState.Installing(info3, apk), vm.updateState.value)
                val failedLaunchRequest = vm.installRequest.value!!
                vm.onInstallLaunchFailed(failedLaunchRequest.id)
                val installFailed = vm.updateState.value as UpdateUiState.Failed
                assertEquals("Kurulum ekranı açılamadı.", installFailed.message)
                assertEquals(info3, installFailed.info)
                assertNull(vm.installRequest.value)

                // APK dosyası bulunamazsa kurulum isteği üretilmeden Failed döner.
                val missing = File(apk.parentFile, "rasit-missing-${System.nanoTime()}.apk")
                assertFalse(missing.exists())
                deps.updater.downloadHandler = { _, _ -> DownloadResult.Ok(missing) }
                val info4 = updateInfo(
                    downloadUrl = "https://github.com/lyldz/rasit/releases/download/v99.0.0/app-release-4.apk"
                )
                vm.startUpdateDownload(info4)
                advanceUntilIdle()
                val missingFailed = vm.updateState.value as UpdateUiState.Failed
                assertTrue(missingFailed.message.contains("bulunamadı"))
                assertEquals(info4, missingFailed.info)
                assertNull(vm.installRequest.value)

                // Eski/yanlış istek kimliğiyle gelen başarısızlık güncel durumu ezmez.
                val info5 = updateInfo(
                    downloadUrl = "https://github.com/lyldz/rasit/releases/download/v99.0.0/app-release-5.apk"
                )
                deps.updater.downloadHandler = { _, _ -> DownloadResult.Ok(apk) }
                vm.startUpdateDownload(info5)
                advanceUntilIdle()
                val pending = vm.installRequest.value!!
                vm.onInstallLaunchFailed(pending.id + 999L)
                assertEquals(UpdateUiState.Installing(info5, apk), vm.updateState.value)
                assertEquals(pending, vm.installRequest.value)
                vm.onInstallLaunched(pending.id)
                assertNull(vm.installRequest.value)
            } finally {
                vm.viewModelScope.cancel()
            }
        } finally {
            apk.delete()
        }
    }

    @Test
    fun cancelUpdateDownload_preventsLateCompletionFromChangingState() = vmTest {
        val deps = TestContainer()
        val gate = CompletableDeferred<DownloadResult>()
        val apk = File.createTempFile("rasit-test-", ".apk")
        try {
            apk.writeText("apk")
            val info = updateInfo()
            deps.updater.downloadHandler = { _, _ -> gate.await() }
            val vm = deps.settingsViewModel()
            try {
                advanceUntilIdle()
                vm.startUpdateDownload(info)
                advanceUntilIdle()
                assertTrue(vm.updateState.value is UpdateUiState.Downloading)

                vm.cancelUpdateDownload()
                advanceUntilIdle()
                assertEquals(UpdateUiState.Available(info), vm.updateState.value)

                gate.complete(DownloadResult.Ok(apk))
                advanceUntilIdle()
                assertEquals(UpdateUiState.Available(info), vm.updateState.value)
                assertNull(vm.installRequest.value)
            } finally {
                vm.viewModelScope.cancel()
            }
        } finally {
            apk.delete()
        }
    }

    @Test
    fun updateDownload_progressIsReportedAndResultErrorsMapToSafeFailures() = vmTest {
        val deps = TestContainer()
        deps.foreground.state.value = true
        val gate = CompletableDeferred<DownloadResult>()
        val info = updateInfo()
        deps.updater.downloadHandler = { _, onProgress ->
            onProgress(256L, 1024L)
            gate.await()
        }
        val vm = deps.settingsViewModel()
        try {
            advanceUntilIdle()
            vm.startUpdateDownload(info)
            advanceUntilIdle()
            assertEquals(UpdateUiState.Downloading(info, 256L, 1024L), vm.updateState.value)

            // İndirme sürerken yeni indirme isteği yok sayılır.
            val second = updateInfo(
                downloadUrl = "https://github.com/lyldz/rasit/releases/download/v99.0.0/app-release-2.apk"
            )
            vm.startUpdateDownload(second)
            advanceUntilIdle()
            assertEquals(UpdateUiState.Downloading(info, 256L, 1024L), vm.updateState.value)
            assertEquals(listOf(info), deps.updater.downloads)

            gate.complete(DownloadResult.NetworkError)
            advanceUntilIdle()
            val networkFailed = vm.updateState.value as UpdateUiState.Failed
            assertTrue(networkFailed.message.contains("Ağ hatası"))
            assertEquals(info, networkFailed.info)
            assertNull(vm.installRequest.value)

            deps.updater.downloadHandler = { _, _ -> DownloadResult.IncompatibleApk }
            vm.startUpdateDownload(second)
            advanceUntilIdle()
            val incompatible = vm.updateState.value as UpdateUiState.Failed
            assertTrue(incompatible.message.contains("uyumlu değil"))
            assertEquals(second, incompatible.info)
            assertNull(vm.installRequest.value)

            val third = updateInfo(
                downloadUrl = "https://github.com/lyldz/rasit/releases/download/v99.0.0/app-release-3.apk"
            )
            deps.updater.downloadHandler = { _, _ -> DownloadResult.Failed }
            vm.startUpdateDownload(third)
            advanceUntilIdle()
            val genericFailed = vm.updateState.value as UpdateUiState.Failed
            assertTrue(genericFailed.message.contains("indirilemedi"))
            assertEquals(third, genericFailed.info)
            assertNull(vm.installRequest.value)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun checkForUpdates_ignoredWhileDownloadingOrInstalling() = vmTest {
        val deps = TestContainer()
        deps.foreground.state.value = true
        val apk = File.createTempFile("rasit-test-", ".apk")
        try {
            apk.writeText("apk")
            val gate = CompletableDeferred<DownloadResult>()
            deps.updater.downloadHandler = { _, _ -> gate.await() }
            val info = updateInfo()
            val vm = deps.settingsViewModel()
            try {
                advanceUntilIdle()
                vm.startUpdateDownload(info)
                advanceUntilIdle()
                assertTrue(vm.updateState.value is UpdateUiState.Downloading)
                vm.checkForUpdates()
                advanceUntilIdle()
                assertEquals(0, deps.updater.fetchCount.get())
                assertEquals(0, vm.updateResumeTick.value)

                gate.complete(DownloadResult.Ok(apk))
                advanceUntilIdle()
                assertEquals(UpdateUiState.Installing(info, apk), vm.updateState.value)
                vm.checkForUpdates()
                advanceUntilIdle()
                assertEquals(0, deps.updater.fetchCount.get())
            } finally {
                vm.viewModelScope.cancel()
            }
        } finally {
            apk.delete()
        }
    }

    @Test
    fun installReadyUpdateAndCancelDownload_areNoOpsOutsideExpectedStates() = vmTest {
        val deps = TestContainer()
        val info = updateInfo()
        val vm = deps.settingsViewModel()
        try {
            advanceUntilIdle()
            assertEquals(UpdateUiState.Idle, vm.updateState.value)
            vm.installReadyUpdate()
            vm.cancelUpdateDownload()
            advanceUntilIdle()
            assertEquals(UpdateUiState.Idle, vm.updateState.value)
            assertNull(vm.installRequest.value)

            deps.updater.fetchLatestHandler = { info }
            vm.checkForUpdates()
            advanceUntilIdle()
            assertEquals(UpdateUiState.Available(info), vm.updateState.value)

            vm.installReadyUpdate()
            vm.cancelUpdateDownload()
            advanceUntilIdle()
            assertEquals(UpdateUiState.Available(info), vm.updateState.value)
            assertNull(vm.installRequest.value)
            assertTrue(deps.updater.downloads.isEmpty())
        } finally {
            vm.viewModelScope.cancel()
        }
    }

}
