package com.lyldz.rasit.util

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings as AndroidSettings
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/**
 * İlk açılış izin sayfasının kullanıcıya gösterilen satır durumu.
 *
 * [DENIED_PERMANENTLY], izin en az bir kez istendikten sonra sistemin artık gerekçe
 * göstermediği (bir daha sorulmayacak) durumdur; satır "Ayarları aç" aksiyonuna döner.
 * [label] sağlayıcıdan gelen durum metnidir ("Verildi" / "Verilmedi").
 */
enum class PermissionStatus(val label: String, val granted: Boolean) {
    GRANTED("Verildi", true),
    NOT_GRANTED("Verilmedi", false),
    DENIED_PERMANENTLY("Verilmedi", false)
}

/** İzin satırındaki butonun ne yapacağı: sistem diyaloğu mu, Ayarlar ekranı mı? */
enum class PermissionAction(val label: String) {
    REQUEST("İzin ver"),
    OPEN_SETTINGS("Ayarları aç")
}

/**
 * Onboarding izin/pil yardımcıları.
 *
 * Karar mantığı ([resolveLocationStatus], [resolveNotificationStatus],
 * [locationAction], [notificationAction], [batteryAction]) saf fonksiyonlardır ve
 * birim testlerinde Android çerçevesi olmadan doğrulanır. Context alan yardımcılar
 * yalnız gerçek durumu okur ve ilgili sistem ekranını açar.
 *
 * Not: `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, uygulama Play dışı dağıtıldığı için
 * manifestte kullanılır (bkz. `AndroidManifest.xml`); izin uygun, kullanıcıya pil
 * optimizasyonu diyaloğu gösterilir, desteklenmezse Ayarlar listesine düşülür.
 */
object OnboardingPermissions {

    /** Konum için istenen izin çifti: kesin + yaklaşık. Yaklaşık izin de yeterlidir. */
    fun requestedLocationPermissions(): Array<String> = arrayOf(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION
    )

    fun locationGranted(fineGranted: Boolean, coarseGranted: Boolean): Boolean =
        fineGranted || coarseGranted

    /** `RequestMultiplePermissions` sonucundan konum izninin verilip verilmediği. */
    fun locationGrantedFromResult(result: Map<String, Boolean>): Boolean =
        locationGranted(
            fineGranted = result[Manifest.permission.ACCESS_FINE_LOCATION] == true,
            coarseGranted = result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        )

    /**
     * Konum satırı durumu. `askedBefore` bu oturumda en az bir kez istendi mi;
     * `showRationale` sistemin "neden istiyorsunuz" gerekçesini hâlâ göstermeye izin
     * verip vermediği (`shouldShowRequestPermissionRationale`). İstendikten sonra
     * gerekçe de kalmadıysa izin kalıcı olarak reddedilmiş sayılır.
     */
    fun resolveLocationStatus(
        fineGranted: Boolean,
        coarseGranted: Boolean,
        askedBefore: Boolean,
        showRationale: Boolean
    ): PermissionStatus = when {
        locationGranted(fineGranted, coarseGranted) -> PermissionStatus.GRANTED
        askedBefore && !showRationale -> PermissionStatus.DENIED_PERMANENTLY
        else -> PermissionStatus.NOT_GRANTED
    }

    /**
     * Konum satırı aksiyonu: verilmişse veya kalıcı reddedilmişse Ayarlar, aksi halde
     * izin diyaloğu. Verilmiş izinde "Ayarları aç" kullanıcıya izni geri alma imkânı verir.
     */
    fun locationAction(status: PermissionStatus): PermissionAction = when (status) {
        PermissionStatus.GRANTED, PermissionStatus.DENIED_PERMANENTLY -> PermissionAction.OPEN_SETTINGS
        PermissionStatus.NOT_GRANTED -> PermissionAction.REQUEST
    }

    /** Android 13 (API 33) ve sonrasında `POST_NOTIFICATIONS` çalışma zamanı izni gerekir. */
    fun notificationPermissionRequired(sdkInt: Int = Build.VERSION.SDK_INT): Boolean =
        sdkInt >= Build.VERSION_CODES.TIRAMISU

    /**
     * Bildirim satırı durumu.
     *
     * - API < 33: çalışma zamanı izni yoktur; yalnız sistemde bildirimlerin açık olup
     *   olmadığına bakılır (kapalıysa "Verilmedi" ve aksiyon Ayarlar'dır).
     * - API >= 33: izin ve sistem anahtarı birlikte açık olmalıdır. İzin verilmiş ama
     *   sistemde bildirimler kapatılmışsa durum "Verilmedi" kalır; aksiyon Ayarlar'dır.
     */
    fun resolveNotificationStatus(
        sdkInt: Int,
        permissionGranted: Boolean,
        systemEnabled: Boolean,
        askedBefore: Boolean,
        showRationale: Boolean
    ): PermissionStatus = when {
        sdkInt < Build.VERSION_CODES.TIRAMISU ->
            if (systemEnabled) PermissionStatus.GRANTED else PermissionStatus.NOT_GRANTED
        permissionGranted && systemEnabled -> PermissionStatus.GRANTED
        permissionGranted -> PermissionStatus.NOT_GRANTED
        askedBefore && !showRationale -> PermissionStatus.DENIED_PERMANENTLY
        else -> PermissionStatus.NOT_GRANTED
    }

    /**
     * Bildirim satırı aksiyonu. Çalışma zamanı izni yalnız API >= 33'te, izin henüz hiç
     * verilmemişken ve kalıcı red yokken istenebilir; diğer tüm durumlarda Ayarlar açılır.
     */
    fun notificationAction(
        sdkInt: Int,
        permissionGranted: Boolean,
        status: PermissionStatus
    ): PermissionAction = when {
        sdkInt < Build.VERSION_CODES.TIRAMISU -> PermissionAction.OPEN_SETTINGS
        status == PermissionStatus.GRANTED -> PermissionAction.OPEN_SETTINGS
        permissionGranted -> PermissionAction.OPEN_SETTINGS
        status == PermissionStatus.DENIED_PERMANENTLY -> PermissionAction.OPEN_SETTINGS
        else -> PermissionAction.REQUEST
    }

    fun resolveBatteryStatus(ignoringOptimizations: Boolean): PermissionStatus =
        if (ignoringOptimizations) PermissionStatus.GRANTED else PermissionStatus.NOT_GRANTED

    /** Pil satırı aksiyonu: muafiyet yoksa sistem diyaloğu, varsa Ayarlar listesi. */
    fun batteryAction(status: PermissionStatus): PermissionAction =
        if (status.granted) PermissionAction.OPEN_SETTINGS else PermissionAction.REQUEST

    // ---- Android durum okuyucuları -------------------------------------------------

    fun isLocationGranted(context: Context): Boolean =
        isGranted(context, Manifest.permission.ACCESS_FINE_LOCATION) ||
            isGranted(context, Manifest.permission.ACCESS_COARSE_LOCATION)

    /** API >= 33'te `POST_NOTIFICATIONS` izni; altında izin gerekmediği için `true`. */
    fun isPostNotificationsGranted(context: Context): Boolean =
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            true
        } else {
            isGranted(context, Manifest.permission.POST_NOTIFICATIONS)
        }

    fun areNotificationsEnabled(context: Context): Boolean =
        NotificationManagerCompat.from(context).areNotificationsEnabled()

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return runCatching { powerManager.isIgnoringBatteryOptimizations(context.packageName) }.getOrDefault(false)
    }

    fun locationStatus(context: Context, askedBefore: Boolean): PermissionStatus {
        val activity = context.findActivity()
        val showRationale = activity != null && (
            ActivityCompat.shouldShowRequestPermissionRationale(
                activity,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) || ActivityCompat.shouldShowRequestPermissionRationale(
                activity,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
            )
        return resolveLocationStatus(
            fineGranted = isGranted(context, Manifest.permission.ACCESS_FINE_LOCATION),
            coarseGranted = isGranted(context, Manifest.permission.ACCESS_COARSE_LOCATION),
            askedBefore = askedBefore,
            showRationale = showRationale
        )
    }

    fun notificationStatus(context: Context, askedBefore: Boolean): PermissionStatus {
        val sdkInt = Build.VERSION.SDK_INT
        val activity = context.findActivity()
        val showRationale = sdkInt >= Build.VERSION_CODES.TIRAMISU && activity != null &&
            ActivityCompat.shouldShowRequestPermissionRationale(
                activity,
                Manifest.permission.POST_NOTIFICATIONS
            )
        return resolveNotificationStatus(
            sdkInt = sdkInt,
            permissionGranted = isPostNotificationsGranted(context),
            systemEnabled = areNotificationsEnabled(context),
            askedBefore = askedBefore,
            showRationale = showRationale
        )
    }

    fun batteryStatus(context: Context): PermissionStatus =
        resolveBatteryStatus(isIgnoringBatteryOptimizations(context))

    // ---- Sistem ekranı intent'leri -------------------------------------------------

    /**
     * Pil optimizasyonu muafiyet diyaloğu. Desteklenmeyen/engellenen cihazlarda
     * `ActivityNotFoundException` (veya güvenlik hatası) alınabilir; [openBatteryOptimizationRequest]
     * bu durumda [batteryOptimizationSettingsIntent] ve uygulama ayrıntılarına düşer.
     */
    fun batteryRequestIntent(packageName: String): Intent =
        Intent(
            AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:$packageName")
        )

    /** Pil optimizasyonu muafiyet listesi (fallback ve "Verildi" durumundaki Ayarlar). */
    fun batteryOptimizationSettingsIntent(): Intent =
        Intent(AndroidSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)

    fun appDetailsSettingsIntent(packageName: String): Intent =
        Intent(
            AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:$packageName")
        )

    /** Uygulama bildirim ayarları ekranı (Android 8+). */
    fun notificationSettingsIntent(packageName: String): Intent =
        Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(AndroidSettings.EXTRA_APP_PACKAGE, packageName)
        }

    /**
     * Pil muafiyeti için sırayla denenecek intent'ler: önce doğrudan sistem diyaloğu,
     * olmazsa muafiyet listesi, o da olmazsa uygulama ayrıntıları.
     */
    fun batteryRequestIntents(packageName: String): List<Intent> = listOf(
        batteryRequestIntent(packageName),
        batteryOptimizationSettingsIntent(),
        appDetailsSettingsIntent(packageName)
    )

    /** Konum izni için Ayarlar: uygulama ayrıntıları (izinler burada), yoksa genel Ayarlar. */
    fun appSettingsIntents(packageName: String): List<Intent> = listOf(
        appDetailsSettingsIntent(packageName),
        Intent(AndroidSettings.ACTION_SETTINGS)
    )

    /** Bildirim Ayarları: uygulama bildirim ekranı, yoksa uygulama ayrıntıları. */
    fun notificationSettingsIntents(packageName: String): List<Intent> = listOf(
        notificationSettingsIntent(packageName),
        appDetailsSettingsIntent(packageName)
    )

    fun openBatteryOptimizationRequest(context: Context): Boolean =
        launchFirst(context, batteryRequestIntents(context.packageName))

    fun openBatteryOptimizationSettings(context: Context): Boolean =
        launchFirst(
            context,
            listOf(batteryOptimizationSettingsIntent(), appDetailsSettingsIntent(context.packageName))
        )

    fun openAppSettings(context: Context): Boolean =
        launchFirst(context, appSettingsIntents(context.packageName))

    fun openNotificationSettings(context: Context): Boolean =
        launchFirst(context, notificationSettingsIntents(context.packageName))

    private fun launchFirst(context: Context, intents: List<Intent>): Boolean {
        for (raw in intents) {
            val intent = Intent(raw)
            if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { context.startActivity(intent) }.isSuccess) return true
        }
        return false
    }

    private fun isGranted(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
}

/** Activity'yi saran context zincirinden gerçek Activity'yi bulur (gerekçe sorgusu için). */
tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
