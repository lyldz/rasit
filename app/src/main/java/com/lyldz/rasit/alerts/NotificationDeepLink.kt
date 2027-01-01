package com.lyldz.rasit.alerts

import com.lyldz.rasit.data.model.SavedCity
import com.lyldz.rasit.ui.Tab

/** Bir bildirim tıklamasının hedeflediği sekme ve isteğe bağlı şehir anahtarı. */
data class NotificationDestination(
    val tab: Tab,
    val cityKey: String? = null
)

/**
 * Bildirim derin bağlantısı için saf yardımcılar: intent extra anahtarları, hedef eşleme,
 * ekstra okuma/tüketme ve kayıtlı şehir eşleme. Android sınıflarına bağlı değildir; JVM
 * birim testlerinde doğrudan çalışır.
 */
object NotificationDeepLink {
    const val EXTRA_TARGET_TAB = "com.lyldz.rasit.extra.NOTIFICATION_TARGET_TAB"
    const val EXTRA_CITY_ID = "com.lyldz.rasit.extra.NOTIFICATION_CITY_ID"

    /** Uyarı türüne göre hedef sekme: yağış → Radar, şiddetli hava → Ana Sayfa. */
    fun forAlert(kind: AlertKind, cityKey: String?): NotificationDestination =
        NotificationDestination(
            tab = when (kind) {
                AlertKind.RAIN -> Tab.RADAR
                AlertKind.SEVERE -> Tab.HOME
            },
            cityKey = normalizeCityKey(cityKey)
        )

    /** Canlı hava durumu bildirimi her zaman Ana Sayfa'yı ve ilgili şehri hedefler. */
    fun forLiveWeather(cityId: String?): NotificationDestination =
        NotificationDestination(tab = Tab.HOME, cityKey = normalizeCityKey(cityId))

    /** Hedefi intent extra'larına dönüştürür; boş şehir anahtarı yazılmaz. */
    fun extrasFor(destination: NotificationDestination): Map<String, String> = buildMap {
        put(EXTRA_TARGET_TAB, destination.tab.name)
        destination.cityKey?.let { put(EXTRA_CITY_ID, it) }
    }

    /** Bilinmeyen/eksik sekme extra'sında güvenle `null` döner; şehir anahtarı temizlenir. */
    fun parse(tabExtra: String?, cityKeyExtra: String?): NotificationDestination? {
        val tabName = tabExtra?.trim().orEmpty()
        if (tabName.isEmpty()) return null
        val tab = Tab.values().firstOrNull { it.name == tabName } ?: return null
        return NotificationDestination(tab = tab, cityKey = normalizeCityKey(cityKeyExtra))
    }

    fun parse(extras: Map<String, String?>): NotificationDestination? =
        parse(extras[EXTRA_TARGET_TAB], extras[EXTRA_CITY_ID])

    /**
     * Ekstraları okur ve hedefi ayrıştırdıktan sonra her iki anahtarı da kaldırır; böylece
     * aynı intent (ör. konfigürasyon değişimi sonrası) yönlendirmeyi tekrar tetiklemez.
     * Sekme geçersiz olsa bile ekstralar temizlenir.
     */
    fun consumeExtras(
        read: (String) -> String?,
        remove: (String) -> Unit
    ): NotificationDestination? {
        val tab = read(EXTRA_TARGET_TAB)
        val cityKey = read(EXTRA_CITY_ID)
        remove(EXTRA_TARGET_TAB)
        remove(EXTRA_CITY_ID)
        return parse(tab, cityKey)
    }

    fun normalizeCityKey(raw: String?): String? =
        raw?.trim()?.takeIf { it.isNotEmpty() }

    /**
     * Bildirimdeki şehir anahtarını kayıtlı şehirlerle eşler. Önce birebir `id` arar;
     * bulunamazsa yalnızca **benzersiz** birebir ad eşleşmesini kabul eder. Bilinmeyen,
     * silinmiş veya belirsiz (aynı adlı birden fazla) anahtarlar `null` döner; asla yanlış
     * şehir seçilmez.
     */
    fun resolveCity(cities: List<SavedCity>, cityKey: String?): SavedCity? {
        val key = normalizeCityKey(cityKey) ?: return null
        cities.firstOrNull { it.id == key }?.let { return it }
        return cities.filter { it.name.trim() == key }.singleOrNull()
    }

    fun resolveCityId(cities: List<SavedCity>, cityKey: String?): String? =
        resolveCity(cities, cityKey)?.id
}
