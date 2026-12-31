package com.lyldz.rasit

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.os.PowerManager
import android.provider.Settings as AndroidSettings
import com.lyldz.rasit.util.OnboardingPermissions
import com.lyldz.rasit.util.PermissionAction
import com.lyldz.rasit.util.PermissionStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Onboarding izin/pil yardımcılarının davranışı: durum çözümleme, aksiyon seçimi
 * ("İzin ver" / "Ayarları aç"), sistem intent'leri ve gerçek izin/pil durumunun
 * Robolectric gölgeleriyle okunması.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class OnboardingPermissionsTest {

    // ---- Konum ---------------------------------------------------------------------

    @Test
    fun locationStatus_grantedWithFineOrCoarse() {
        assertEquals(
            PermissionStatus.GRANTED,
            OnboardingPermissions.resolveLocationStatus(
                fineGranted = true, coarseGranted = false, askedBefore = false, showRationale = false
            )
        )
        assertEquals(
            PermissionStatus.GRANTED,
            OnboardingPermissions.resolveLocationStatus(
                fineGranted = false, coarseGranted = true, askedBefore = true, showRationale = false
            )
        )
        assertEquals(
            PermissionStatus.GRANTED,
            OnboardingPermissions.resolveLocationStatus(
                fineGranted = true, coarseGranted = true, askedBefore = true, showRationale = true
            )
        )
    }

    @Test
    fun locationStatus_distinguishesFirstAskNormalDenialAndPermanentDenial() {
        // Henüz sorulmadı: shouldShowRationale false olsa bile "kalıcı red" değildir.
        assertEquals(
            PermissionStatus.NOT_GRANTED,
            OnboardingPermissions.resolveLocationStatus(
                fineGranted = false, coarseGranted = false, askedBefore = false, showRationale = false
            )
        )
        // Soruldu, sistem gerekçe göstermeye izin veriyor: tekrar istenebilir.
        assertEquals(
            PermissionStatus.NOT_GRANTED,
            OnboardingPermissions.resolveLocationStatus(
                fineGranted = false, coarseGranted = false, askedBefore = true, showRationale = true
            )
        )
        // Soruldu ve gerekçe de kalmadı: kalıcı red → Ayarlar.
        assertEquals(
            PermissionStatus.DENIED_PERMANENTLY,
            OnboardingPermissions.resolveLocationStatus(
                fineGranted = false, coarseGranted = false, askedBefore = true, showRationale = false
            )
        )
    }

    @Test
    fun locationAction_requestsOnlyWhenNotGrantedAndNotPermanentlyDenied() {
        assertEquals(PermissionAction.REQUEST, OnboardingPermissions.locationAction(PermissionStatus.NOT_GRANTED))
        assertEquals(PermissionAction.OPEN_SETTINGS, OnboardingPermissions.locationAction(PermissionStatus.GRANTED))
        assertEquals(PermissionAction.OPEN_SETTINGS, OnboardingPermissions.locationAction(PermissionStatus.DENIED_PERMANENTLY))
    }

    @Test
    fun locationGrantedFromResult_acceptsEitherPermission() {
        val fine = Manifest.permission.ACCESS_FINE_LOCATION
        val coarse = Manifest.permission.ACCESS_COARSE_LOCATION
        assertFalse(OnboardingPermissions.locationGrantedFromResult(emptyMap()))
        assertFalse(OnboardingPermissions.locationGrantedFromResult(mapOf(fine to false, coarse to false)))
        assertTrue(OnboardingPermissions.locationGrantedFromResult(mapOf(fine to true, coarse to false)))
        assertTrue(OnboardingPermissions.locationGrantedFromResult(mapOf(fine to false, coarse to true)))
        assertTrue(OnboardingPermissions.locationGrantedFromResult(mapOf(fine to true, coarse to true)))
    }

    @Test
    fun requestedLocationPermissions_asksFineAndCoarseTogether() {
        val requested = OnboardingPermissions.requestedLocationPermissions().toList()
        assertEquals(
            listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
            requested
        )
        assertTrue(OnboardingPermissions.notificationPermissionRequired(36))
        assertTrue(OnboardingPermissions.notificationPermissionRequired(33))
        assertFalse(OnboardingPermissions.notificationPermissionRequired(32))
        assertFalse(OnboardingPermissions.notificationPermissionRequired(31))
    }

    // ---- Bildirim ------------------------------------------------------------------

    @Test
    fun notificationStatus_api33Plus_requiresPermissionAndSystemSwitch() {
        assertEquals(
            PermissionStatus.GRANTED,
            OnboardingPermissions.resolveNotificationStatus(
                sdkInt = 36, permissionGranted = true, systemEnabled = true, askedBefore = true, showRationale = false
            )
        )
        // İzin verilmiş ama sistemde bildirimler kapalı: "Verildi" denmez; aksiyon Ayarlar.
        assertEquals(
            PermissionStatus.NOT_GRANTED,
            OnboardingPermissions.resolveNotificationStatus(
                sdkInt = 36, permissionGranted = true, systemEnabled = false, askedBefore = false, showRationale = false
            )
        )
        // Hiç sorulmadı: NOT_GRANTED (REQUEST).
        assertEquals(
            PermissionStatus.NOT_GRANTED,
            OnboardingPermissions.resolveNotificationStatus(
                sdkInt = 36, permissionGranted = false, systemEnabled = true, askedBefore = false, showRationale = false
            )
        )
        // Soruldu, gerekçe var: tekrar istenebilir.
        assertEquals(
            PermissionStatus.NOT_GRANTED,
            OnboardingPermissions.resolveNotificationStatus(
                sdkInt = 36, permissionGranted = false, systemEnabled = true, askedBefore = true, showRationale = true
            )
        )
        // Soruldu, gerekçe yok: kalıcı red.
        assertEquals(
            PermissionStatus.DENIED_PERMANENTLY,
            OnboardingPermissions.resolveNotificationStatus(
                sdkInt = 36, permissionGranted = false, systemEnabled = true, askedBefore = true, showRationale = false
            )
        )
    }

    @Test
    fun notificationStatus_belowApi33_usesSystemSwitchOnly() {
        assertEquals(
            PermissionStatus.GRANTED,
            OnboardingPermissions.resolveNotificationStatus(
                sdkInt = 31, permissionGranted = false, systemEnabled = true, askedBefore = false, showRationale = false
            )
        )
        assertEquals(
            PermissionStatus.NOT_GRANTED,
            OnboardingPermissions.resolveNotificationStatus(
                sdkInt = 32, permissionGranted = false, systemEnabled = false, askedBefore = true, showRationale = false
            )
        )
    }

    @Test
    fun notificationAction_onlyRequestsRuntimePermissionWhenItCanHelp() {
        // API >= 33, izin yok, kalıcı red yok → sistem diyaloğu.
        assertEquals(
            PermissionAction.REQUEST,
            OnboardingPermissions.notificationAction(36, permissionGranted = false, status = PermissionStatus.NOT_GRANTED)
        )
        // Kalıcı red → Ayarlar.
        assertEquals(
            PermissionAction.OPEN_SETTINGS,
            OnboardingPermissions.notificationAction(36, permissionGranted = false, status = PermissionStatus.DENIED_PERMANENTLY)
        )
        // Zaten verilmiş → Ayarlar (aç/kapat yönetimi).
        assertEquals(
            PermissionAction.OPEN_SETTINGS,
            OnboardingPermissions.notificationAction(36, permissionGranted = true, status = PermissionStatus.GRANTED)
        )
        // İzin var ama sistem anahtarı kapalı → Ayarlar (izin istemek işe yaramaz).
        assertEquals(
            PermissionAction.OPEN_SETTINGS,
            OnboardingPermissions.notificationAction(36, permissionGranted = true, status = PermissionStatus.NOT_GRANTED)
        )
        // API < 33: çalışma zamanı izni yok → her durumda Ayarlar.
        assertEquals(
            PermissionAction.OPEN_SETTINGS,
            OnboardingPermissions.notificationAction(32, permissionGranted = true, status = PermissionStatus.NOT_GRANTED)
        )
        assertEquals(
            PermissionAction.OPEN_SETTINGS,
            OnboardingPermissions.notificationAction(31, permissionGranted = true, status = PermissionStatus.GRANTED)
        )
    }

    // ---- Pil -----------------------------------------------------------------------

    @Test
    fun batteryStatusAndAction_reflectExemption() {
        assertEquals(PermissionStatus.GRANTED, OnboardingPermissions.resolveBatteryStatus(true))
        assertEquals(PermissionStatus.NOT_GRANTED, OnboardingPermissions.resolveBatteryStatus(false))
        assertEquals(PermissionAction.REQUEST, OnboardingPermissions.batteryAction(PermissionStatus.NOT_GRANTED))
        assertEquals(PermissionAction.OPEN_SETTINGS, OnboardingPermissions.batteryAction(PermissionStatus.GRANTED))
    }

    @Test
    fun actionLabels_matchTurkishCopy() {
        assertEquals("İzin ver", PermissionAction.REQUEST.label)
        assertEquals("Ayarları aç", PermissionAction.OPEN_SETTINGS.label)
        assertEquals("Verildi", PermissionStatus.GRANTED.label)
        assertEquals("Verilmedi", PermissionStatus.NOT_GRANTED.label)
        assertEquals("Verilmedi", PermissionStatus.DENIED_PERMANENTLY.label)
        assertTrue(PermissionStatus.GRANTED.granted)
        assertFalse(PermissionStatus.NOT_GRANTED.granted)
        assertFalse(PermissionStatus.DENIED_PERMANENTLY.granted)
    }

    // ---- Intent'ler ----------------------------------------------------------------

    @Test
    fun batteryRequestIntent_usesPackageUriAndRequestAction() {
        val intent = OnboardingPermissions.batteryRequestIntent("com.lyldz.rasit")
        assertEquals(AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, intent.action)
        assertEquals("package:com.lyldz.rasit", intent.dataString)
    }

    @Test
    fun batteryRequestIntents_fallBackFromDialogToListToAppDetails() {
        val intents = OnboardingPermissions.batteryRequestIntents("com.lyldz.rasit")
        assertEquals(3, intents.size)
        assertEquals(AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, intents[0].action)
        assertEquals(AndroidSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS, intents[1].action)
        assertEquals(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, intents[2].action)
        assertEquals("package:com.lyldz.rasit", intents[2].dataString)
    }

    @Test
    fun notificationSettingsIntents_targetAppNotificationScreenThenAppDetails() {
        val intents = OnboardingPermissions.notificationSettingsIntents("com.lyldz.rasit")
        assertEquals(2, intents.size)
        assertEquals(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS, intents[0].action)
        assertEquals(
            "com.lyldz.rasit",
            intents[0].getStringExtra(AndroidSettings.EXTRA_APP_PACKAGE)
        )
        assertEquals(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, intents[1].action)
    }

    @Test
    fun appSettingsIntents_openAppDetailsFirstWithPackageUri() {
        val intents = OnboardingPermissions.appSettingsIntents("com.lyldz.rasit")
        assertEquals(2, intents.size)
        assertEquals(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, intents[0].action)
        assertEquals("package:com.lyldz.rasit", intents[0].dataString)
        assertEquals(AndroidSettings.ACTION_SETTINGS, intents[1].action)
    }

    // ---- Context okuyucuları ve gerçek başlatma (Robolectric) ---------------------

    @Test
    fun contextReaders_reflectLocationNotificationAndBatteryState() {
        val app = RuntimeEnvironment.getApplication()

        // Başlangıç: hiçbir izin yok, pil muafiyeti yok.
        assertFalse(OnboardingPermissions.isLocationGranted(app))
        assertEquals(PermissionStatus.NOT_GRANTED, OnboardingPermissions.locationStatus(app, askedBefore = false))
        assertEquals(
            PermissionAction.REQUEST,
            OnboardingPermissions.locationAction(OnboardingPermissions.locationStatus(app, askedBefore = false))
        )
        assertEquals(PermissionStatus.NOT_GRANTED, OnboardingPermissions.batteryStatus(app))

        // Konum izni verilince durum "Verildi" ve aksiyon "Ayarları aç" olur.
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        assertTrue(OnboardingPermissions.isLocationGranted(app))
        assertEquals(PermissionStatus.GRANTED, OnboardingPermissions.locationStatus(app, askedBefore = false))
        assertEquals(
            PermissionAction.OPEN_SETTINGS,
            OnboardingPermissions.locationAction(OnboardingPermissions.locationStatus(app, askedBefore = true))
        )

        // Bildirim: izin + sistem anahtarı birlikte.
        val notificationManager = app.getSystemService(NotificationManager::class.java)
        shadowOf(notificationManager).setNotificationsEnabled(true)
        assertFalse(OnboardingPermissions.isPostNotificationsGranted(app))
        assertEquals(
            PermissionAction.REQUEST,
            OnboardingPermissions.notificationAction(
                sdkInt = 36,
                permissionGranted = OnboardingPermissions.isPostNotificationsGranted(app),
                status = OnboardingPermissions.notificationStatus(app, askedBefore = false)
            )
        )
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertTrue(OnboardingPermissions.isPostNotificationsGranted(app))
        assertEquals(PermissionStatus.GRANTED, OnboardingPermissions.notificationStatus(app, askedBefore = false))

        // İzin var ama sistemde bildirimler kapalı → "Verilmedi" + Ayarlar.
        shadowOf(notificationManager).setNotificationsEnabled(false)
        val disabled = OnboardingPermissions.notificationStatus(app, askedBefore = false)
        assertEquals(PermissionStatus.NOT_GRANTED, disabled)
        assertEquals(
            PermissionAction.OPEN_SETTINGS,
            OnboardingPermissions.notificationAction(
                sdkInt = 36,
                permissionGranted = OnboardingPermissions.isPostNotificationsGranted(app),
                status = disabled
            )
        )

        // Pil muafiyeti verilince "Verildi" ve aksiyon Ayarlar listesi olur.
        val powerManager = app.getSystemService(PowerManager::class.java)
        shadowOf(powerManager).setIgnoringBatteryOptimizations(app.packageName, true)
        assertEquals(PermissionStatus.GRANTED, OnboardingPermissions.batteryStatus(app))
        assertEquals(
            PermissionAction.OPEN_SETTINGS,
            OnboardingPermissions.batteryAction(OnboardingPermissions.batteryStatus(app))
        )
        shadowOf(powerManager).setIgnoringBatteryOptimizations(app.packageName, false)
        assertEquals(PermissionStatus.NOT_GRANTED, OnboardingPermissions.batteryStatus(app))
    }

    @Test
    fun openAppSettings_startsAppDetailsWithPackageUri() {
        val app = RuntimeEnvironment.getApplication()
        assertTrue(OnboardingPermissions.openAppSettings(app))
        val started = shadowOf(app).nextStartedActivity
        assertNotNull(started)
        assertEquals(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, started.action)
        assertEquals("package:${app.packageName}", started.dataString)
        // Activity dışı context'te NEW_TASK zorunlu.
        assertTrue(started.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }

    @Test
    fun openNotificationSettings_startsAppNotificationSettings() {
        val app = RuntimeEnvironment.getApplication()
        assertTrue(OnboardingPermissions.openNotificationSettings(app))
        val started = shadowOf(app).nextStartedActivity
        assertNotNull(started)
        assertEquals(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS, started.action)
        assertEquals(app.packageName, started.getStringExtra(AndroidSettings.EXTRA_APP_PACKAGE))
    }

    @Test
    fun openBatteryOptimizationRequest_startsSystemDialogFirst() {
        val app = RuntimeEnvironment.getApplication()
        assertTrue(OnboardingPermissions.openBatteryOptimizationRequest(app))
        val started = shadowOf(app).nextStartedActivity
        assertNotNull(started)
        assertEquals(AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, started.action)
        assertEquals("package:${app.packageName}", started.dataString)
    }

    @Test
    fun openBatteryOptimizationSettings_startsExemptionList() {
        val app = RuntimeEnvironment.getApplication()
        assertTrue(OnboardingPermissions.openBatteryOptimizationSettings(app))
        val started = shadowOf(app).nextStartedActivity
        assertNotNull(started)
        assertEquals(AndroidSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS, started.action)
    }
}
