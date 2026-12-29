package com.lyldz.rasit.data.cache

/** Önbellek tazelik kontrolü: açılışta ve periyodik yenilemede kullanılır. */
object CacheFreshness {
    const val OPEN_REFRESH_MS: Long = 15L * 60L * 1000L
    const val STALE_MS: Long = 60L * 60L * 1000L

    fun ageMs(fetchedAt: Long, now: Long): Long = (now - fetchedAt).coerceAtLeast(0L)

    fun isFresh(fetchedAt: Long?, now: Long, maxAgeMs: Long = OPEN_REFRESH_MS): Boolean =
        fetchedAt != null && ageMs(fetchedAt, now) <= maxAgeMs

    fun needsRefresh(fetchedAt: Long?, now: Long, maxAgeMs: Long = OPEN_REFRESH_MS): Boolean =
        !isFresh(fetchedAt, now, maxAgeMs)

    fun isStale(fetchedAt: Long?, now: Long, staleAfterMs: Long = STALE_MS): Boolean =
        fetchedAt == null || ageMs(fetchedAt, now) > staleAfterMs
}
