package com.lyldz.rasit.data.cache

/** Önbellek tazelik kontrolü: açılışta ve periyodik yenilemede kullanılır. */
object CacheFreshness {
    const val OPEN_REFRESH_MS: Long = 15L * 60L * 1000L
    const val STALE_MS: Long = 60L * 60L * 1000L

    /** Taşmayan geçen süre: gelecekteki damga 0, negatif/çok eski damga Long.MAX_VALUE. */
    fun ageMs(fetchedAt: Long, now: Long): Long = when {
        now <= fetchedAt -> 0L
        fetchedAt < 0L && now > Long.MAX_VALUE + fetchedAt -> Long.MAX_VALUE
        else -> now - fetchedAt
    }

    fun isFresh(fetchedAt: Long?, now: Long, maxAgeMs: Long = OPEN_REFRESH_MS): Boolean =
        fetchedAt != null && ageMs(fetchedAt, now) <= maxAgeMs

    fun needsRefresh(fetchedAt: Long?, now: Long, maxAgeMs: Long = OPEN_REFRESH_MS): Boolean =
        !isFresh(fetchedAt, now, maxAgeMs)

    fun isStale(fetchedAt: Long?, now: Long, staleAfterMs: Long = STALE_MS): Boolean =
        fetchedAt == null || ageMs(fetchedAt, now) > staleAfterMs
}
