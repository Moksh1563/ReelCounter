package com.reelcounter.app.service

/**
 * One cached value that is loaded again after [ttlMs], when the clock goes backwards, or after
 * [invalidate]. Times are passed in so the rule can be unit tested.
 */
class ExpiringValue<T : Any>(private val ttlMs: Long) {
    private class Entry<T>(val value: T, val loadedAt: Long)

    @Volatile private var entry: Entry<T>? = null

    fun get(now: Long, load: () -> T): T {
        val hit = entry
        if (hit != null && now - hit.loadedAt in 0 until ttlMs) return hit.value
        val fresh = load()
        entry = Entry(fresh, now)
        return fresh
    }

    fun invalidate() {
        entry = null
    }
}
