package com.lyldz.rasit.radar

/**
 * MapView'a düşük bellek bildiriminin iletileceği `onTrimMemory` seviyelerini belirler.
 *
 * Android `ComponentCallbacks2` sabitleriyle aynı sayısal değerler kullanılır:
 * - `TRIM_MEMORY_RUNNING_MODERATE` = 5 (hafif ön plan baskısı; iletme)
 * - `TRIM_MEMORY_RUNNING_LOW` = 10 (ön planda düşük bellek; ilet)
 * - `TRIM_MEMORY_RUNNING_CRITICAL` = 15 (ön planda kritik bellek; ilet)
 * - `TRIM_MEMORY_UI_HIDDEN` = 20 (kullanıcı uygulamayı arka plana aldı; iletme)
 * - `TRIM_MEMORY_BACKGROUND` = 40 ve üzeri (arka planda bellek baskısı; ilet)
 *
 * `TRIM_MEMORY_UI_HIDDEN` her arka plana geçişte tetiklendiği için MapView'ın karo
 * önbelleğini boşaltıp dönüşte gereksiz yeniden yükleme/titremeye yol açabilir;
 * bu seviye bilerek dışarıda bırakılır. Arka planda gerçek bellek baskısı
 * `TRIM_MEMORY_BACKGROUND` ve üzeri seviyelerde yine iletilir.
 */
object RadarMemoryPolicy {
    const val TRIM_MEMORY_RUNNING_MODERATE = 5
    const val TRIM_MEMORY_RUNNING_LOW = 10
    const val TRIM_MEMORY_RUNNING_CRITICAL = 15
    const val TRIM_MEMORY_UI_HIDDEN = 20
    const val TRIM_MEMORY_BACKGROUND = 40

    fun shouldForwardLowMemory(level: Int): Boolean =
        level == TRIM_MEMORY_RUNNING_LOW ||
            level == TRIM_MEMORY_RUNNING_CRITICAL ||
            level >= TRIM_MEMORY_BACKGROUND
}
