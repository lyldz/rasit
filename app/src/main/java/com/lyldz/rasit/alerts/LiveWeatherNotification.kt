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
 * Android 16+ (API 36) Canlı Güncelleme bildirimi: Notification.ProgressStyle +
 * `android.requestPromotedOngoing` + shortCriticalText. HyperOS 3 doğrudan bu
 * platform API'sini kullanır (HyperIsland açıkken kamera adacığı, kapalıyken
 * sol üst beyaz hap); gizli `miui.focus.*` meta verisi kullanılmaz.
 * API < 36 ve builder hatasında sessiz, sürekli, düşük öncelikli bildirime düşer.
 */
object LiveWeatherNotification {
    const val LIVE_NOTIFICATION_ID = 2200
    const val EXTRA_REQUEST_PROMOTED_ONGOING = "android.requestPromotedOngoing"
    private const val ACCENT_COLOR = 0xFF285875.toInt()

    fun canPostPromoted(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) return false
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        return runCatching { manager.canPostPromotedNotifications() }.getOrDefault(false)
    }

    fun contentIntent(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        LIVE_NOTIFICATION_ID,
        Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    @SuppressLint("MissingPermission") // Çağıran NotificationHelper.hasPermission/areNotificationsEnabled denetler.
    fun show(context: Context, channelId: String, content: LiveWeatherContent) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val intent = contentIntent(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            val live = runCatching { buildLive(context, channelId, content, intent) }.getOrNull()
            if (live != null) {
                manager.notify(LIVE_NOTIFICATION_ID, live)
                return
            }
        }
        manager.notify(LIVE_NOTIFICATION_ID, buildFallback(context, channelId, content, intent))
    }

    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    internal fun buildLive(
        context: Context,
        channelId: String,
        content: LiveWeatherContent,
        contentIntent: PendingIntent,
        promote: Boolean = canPostPromoted(context)
    ): Notification {
        val segments = listOf(
            Notification.ProgressStyle.Segment(content.progressMax).setColor(ACCENT_COLOR)
        )
        val style = Notification.ProgressStyle()
            .setStyledByProgress(true)
            .setProgressSegments(segments)
            .setProgress(content.progress)
        val extras = Bundle().apply {
            putBoolean(EXTRA_REQUEST_PROMOTED_ONGOING, promote)
        }
        return Notification.Builder(context, channelId)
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
            .addExtras(extras)
            .setShortCriticalText(content.shortCriticalText)
            .build()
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
        .setProgress(content.progressMax, content.progress, false)
        .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        .build()

    fun cancel(context: Context) {
        runCatching {
            context.getSystemService(NotificationManager::class.java)?.cancel(LIVE_NOTIFICATION_ID)
        }
    }
}
