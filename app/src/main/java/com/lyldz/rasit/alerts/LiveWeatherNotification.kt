package com.lyldz.rasit.alerts

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import com.lyldz.rasit.MainActivity
import com.lyldz.rasit.R

/**
 * Android 16+ Canlı Güncelleme bildirimi (HyperOS 3 doğrudan bu platform API'sini kullanır;
 * gizli `miui.focus.*` meta verisi yoktur):
 * - Android 16 (36.0): `Notification.ProgressStyle` + `setColorized(true)` + `android.requestPromotedOngoing` extra.
 * - Android 16 QPR / 17 (36.1+): `setRequestPromotedOngoing(true)` + `setColorized(false)`.
 * - Her iki yolda da `shortCriticalText` ≤ 7 karakterdir (ör. "14°", "14:30"); detay `contentText`'tedir.
 * - `ProgressStyle` çubuğu yaklaşan yağışta geri sayımı, yağış yoksa gün içi sıcaklık konumunu gösterir.
 * - Tıklama intenti hedef sekme (Ana Sayfa) ve varsa şehir kimliği extra'larını taşır.
 * API < 36 ve builder hatasında sessiz, sürekli, düşük öncelikli bildirime düşer.
 */
object LiveWeatherNotification {
    const val LIVE_NOTIFICATION_ID = 2200
    const val EXTRA_REQUEST_PROMOTED_ONGOING = "android.requestPromotedOngoing"
    private const val ACCENT_COLOR = 0xFF285875.toInt()

    /** API 36+ promoted bildirim dallarının saf bayrakları (test edilebilir). */
    data class PromotedApiFlags(
        val colorized: Boolean,
        val useLegacyExtra: Boolean,
        val requestPromotedOngoing: Boolean
    )

    /**
     * Android 16 (36.0) renkli adacık + platform extra anahtarı; Android 16 QPR / 17
     * (36.1+) standart promoted ongoing API dalı. HyperOS 3 her iki dalda da desteklenir.
     */
    fun promotedApiFlags(sdkFull: Int): PromotedApiFlags =
        if (sdkFull < Build.VERSION_CODES_FULL.BAKLAVA_1) {
            PromotedApiFlags(
                colorized = true,
                useLegacyExtra = true,
                requestPromotedOngoing = false
            )
        } else {
            PromotedApiFlags(
                colorized = false,
                useLegacyExtra = false,
                requestPromotedOngoing = true
            )
        }

    fun canPostPromoted(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) return false
        return Api36.canPromote(context)
    }

    fun contentIntent(context: Context, cityId: String? = null): PendingIntent {
        val destination = NotificationDeepLink.forLiveWeather(cityId)
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            NotificationDeepLink.extrasFor(destination).forEach { (key, value) ->
                putExtra(key, value)
            }
        }
        return PendingIntent.getActivity(
            context,
            LIVE_NOTIFICATION_ID,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    @SuppressLint("MissingPermission") // Çağıran NotificationHelper.hasPermission/areNotificationsEnabled denetler.
    fun show(
        context: Context,
        channelId: String,
        content: LiveWeatherContent,
        cityId: String? = null
    ) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val intent = contentIntent(context, cityId)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            val live = runCatching { Api36.build(context, channelId, content, intent) }.getOrNull()
            if (live != null) {
                manager.notify(LIVE_NOTIFICATION_ID, live)
                return
            }
        }
        manager.notify(LIVE_NOTIFICATION_ID, buildFallback(context, channelId, content, intent))
    }

    internal fun buildFallback(
        context: Context,
        channelId: String,
        content: LiveWeatherContent,
        contentIntent: PendingIntent
    ): Notification = NotificationCompat.Builder(context, channelId)
        .setSmallIcon(R.drawable.ic_stat_rasit)
        .setContentTitle(content.title)
        .setContentText(content.text)
        .setContentIntent(contentIntent)
        .setOngoing(true)
        .setSilent(true)
        .setOnlyAlertOnce(true)
        .setAutoCancel(false)
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .setCategory(NotificationCompat.CATEGORY_STATUS)
        .setProgress(content.progressMax, LiveWeatherFormat.clampProgress(content.progress), false)
        .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        .build()

    fun cancel(context: Context) {
        runCatching {
            context.getSystemService(NotificationManager::class.java)?.cancel(LIVE_NOTIFICATION_ID)
        }
    }

    /** API 36+ platform çağrıları; alt sürümlerde bu nesneye erişilmez. */
    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    internal object Api36 {
        fun canPromote(context: Context): Boolean {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return false
            return runCatching { manager.canPostPromotedNotifications() }.getOrDefault(false)
        }

        fun build(
            context: Context,
            channelId: String,
            content: LiveWeatherContent,
            contentIntent: PendingIntent,
            promote: Boolean = canPromote(context)
        ): Notification {
            val segments = listOf(
                Notification.ProgressStyle.Segment(content.progressMax).setColor(ACCENT_COLOR)
            )
            val style = Notification.ProgressStyle()
                .setStyledByProgress(true)
                .setProgressSegments(segments)
                .setProgress(LiveWeatherFormat.clampProgress(content.progress))
            val flags = promotedApiFlags(Build.VERSION.SDK_INT_FULL)
            val builder = Notification.Builder(context, channelId)
                .setSmallIcon(R.drawable.ic_stat_rasit)
                .setContentTitle(content.title)
                .setContentText(content.text)
                .setColor(ACCENT_COLOR)
                .setContentIntent(contentIntent)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setAutoCancel(false)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setStyle(style)
                .setShortCriticalText(
                    LiveWeatherFormat.truncateShortText(content.shortCriticalText)
                )
            if (flags.useLegacyExtra) {
                // Android 16 (36.0): HyperOS 3 renkli canlı adacık + platform extra anahtarı.
                builder.setColorized(flags.colorized)
                builder.addExtras(Bundle().apply {
                    putBoolean(EXTRA_REQUEST_PROMOTED_ONGOING, promote)
                })
            } else {
                // Android 16 QPR / 17 (36.1+): standart promoted ongoing API.
                builder.setColorized(flags.colorized)
                if (flags.requestPromotedOngoing &&
                    Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1
                ) {
                    builder.setRequestPromotedOngoing(promote)
                }
            }
            return builder.build()
        }
    }
}
