package com.lyldz.rasit.util

import com.lyldz.rasit.data.cache.CacheFreshness
import com.lyldz.rasit.data.model.ForecastModel
import com.lyldz.rasit.data.model.ServerPreset
import com.lyldz.rasit.data.model.Settings
import java.net.URI
import java.util.Locale

/**
 * Ana ekran alt künyesindeki tahmin şeffaflık satırı için saf yardımcılar:
 * aktif model, güvenli veri kaynağı ve son güncelleme zamanı.
 */
object ForecastTransparency {

    const val OPEN_METEO_SOURCE = "Open-Meteo"
    const val CUSTOM_SERVER_FALLBACK = "Özel sunucu"

    /** Örn. "Otomatik (best_match)", "ECMWF (ecmwf_ifs025)", "ICON (icon_global)". */
    fun modelLabel(model: ForecastModel): String = "${model.label} (${model.apiValue})"

    fun sourceLabel(settings: Settings): String =
        sourceLabel(settings.serverPreset, settings.customServerUrl)

    fun sourceLabel(preset: ServerPreset, customServerUrl: String): String = when (preset) {
        ServerPreset.OPEN_METEO -> OPEN_METEO_SOURCE
        ServerPreset.CUSTOM -> customServerHost(customServerUrl) ?: CUSTOM_SERVER_FALLBACK
    }

    /** Hero'daki önbellek kararıyla aynı: [CacheFreshness.isStale] ve yerel saat dilimi. */
    fun updatedLabel(fetchedAt: Long, utcOffsetSeconds: Int, now: Long): String {
        val clock = TimeFormat.formatLocalClock(fetchedAt, utcOffsetSeconds)
        return if (CacheFreshness.isStale(fetchedAt, now)) "Önbellek · $clock" else clock
    }

    fun footerLine(settings: Settings, fetchedAt: Long, utcOffsetSeconds: Int, now: Long): String =
        "${modelLabel(settings.model)} · ${sourceLabel(settings)} · ${
            updatedLabel(fetchedAt, utcOffsetSeconds, now)
        }"

    fun footerDescription(
        settings: Settings,
        fetchedAt: Long,
        utcOffsetSeconds: Int,
        now: Long
    ): String = "Tahmin modeli: ${modelLabel(settings.model)}. Veri kaynağı: ${
        sourceLabel(settings)
    }. Son güncelleme: ${updatedLabel(fetchedAt, utcOffsetSeconds, now)}."

    /**
     * Özel sunucu adresinden yalnızca host'u çıkarır; kullanıcı bilgisi, path, query ve
     * fragment hiçbir zaman döndürülmez. Bozuk/eksik adreste null döner (çağıran güvenli
     * yedek etiket kullanır).
     */
    internal fun customServerHost(raw: String): String? {
        val value = raw.trim()
        if (value.isEmpty()) return null
        val uri = runCatching { URI(value) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        if (uri.port != -1 && uri.port !in 1..65535) return null
        val host = uri.host?.trim()?.trimEnd('.')?.lowercase(Locale.ROOT)
        if (host.isNullOrBlank()) return null
        // Savunma amaçlı: host alanında asla kullanıcı bilgisi/ayırıcı bulunmasın.
        if (host.any { it.isWhitespace() || it in "@/?#\\" }) return null
        return host
    }
}
