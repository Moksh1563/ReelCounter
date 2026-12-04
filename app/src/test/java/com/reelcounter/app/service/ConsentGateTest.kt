package com.reelcounter.app.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConsentGateTest {

    @Test
    fun `play build runs only after consent`() {
        assertFalse(ConsentGate.mayRun(playBuild = true, consented = false))
        assertTrue(ConsentGate.mayRun(playBuild = true, consented = true))
    }

    @Test
    fun `sideload build runs with or without consent`() {
        assertTrue(ConsentGate.mayRun(playBuild = false, consented = false))
        assertTrue(ConsentGate.mayRun(playBuild = false, consented = true))
    }

    @Test
    fun `only a play build without consent asks`() {
        assertTrue(ConsentGate.shouldAsk(playBuild = true, consented = false))
        assertFalse(ConsentGate.shouldAsk(playBuild = true, consented = true))
        assertFalse(ConsentGate.shouldAsk(playBuild = false, consented = false))
        assertFalse(ConsentGate.shouldAsk(playBuild = false, consented = true))
    }
}
