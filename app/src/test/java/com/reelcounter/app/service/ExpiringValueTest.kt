package com.reelcounter.app.service

import org.junit.Assert.assertEquals
import org.junit.Test

class ExpiringValueTest {

    private val ttl = 1_000L

    private fun counter(): Pair<ExpiringValue<Int>, () -> Int> {
        var loads = 0
        return ExpiringValue<Int>(ttl) to { ++loads }
    }

    @Test
    fun loadsOnFirstGet() {
        val (cache, load) = counter()
        assertEquals(1, cache.get(0L, load))
    }

    @Test
    fun reusesValueWithinTtl() {
        val (cache, load) = counter()
        cache.get(0L, load)
        assertEquals(1, cache.get(ttl - 1, load))
    }

    @Test
    fun reloadsAfterTtl() {
        val (cache, load) = counter()
        cache.get(0L, load)
        assertEquals(2, cache.get(ttl, load))
    }

    @Test
    fun reloadsWhenClockGoesBackwards() {
        val (cache, load) = counter()
        cache.get(5_000L, load)
        assertEquals(2, cache.get(4_000L, load))
    }

    @Test
    fun invalidateForcesReloadWithinTtl() {
        val (cache, load) = counter()
        cache.get(0L, load)
        cache.invalidate()
        assertEquals(2, cache.get(1L, load))
        assertEquals(2, cache.get(2L, load))
    }
}
