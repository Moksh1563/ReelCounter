package com.reelcounter.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PaymentPausePolicyTest {

    private val ours = "com.reelcounter.app/com.reelcounter.app.service.ReelTrackerService"
    private val oursShort = "com.reelcounter.app/.service.ReelTrackerService"
    private val talkback = "com.google.android.marvin.talkback/com.google.android.marvin.talkback.TalkBackService"
    private val other = "com.example.tool/.ToolService"

    private val gpay = "com.google.android.apps.nbu.paisa.user"
    private val phonepe = "com.phonepe.app"
    private val payments = setOf(gpay, phonepe, "net.one97.paytm")

    // ---- AccessibilityServicesList.without ------------------------------------------

    @Test
    fun `without removes our service and keeps the others`() {
        assertEquals("$talkback:$other", AccessibilityServicesList.without("$talkback:$ours:$other", ours))
    }

    @Test
    fun `without matches the short class form either way round`() {
        assertEquals(talkback, AccessibilityServicesList.without("$oursShort:$talkback", ours))
        assertEquals(talkback, AccessibilityServicesList.without("$talkback:$ours", oursShort))
    }

    @Test
    fun `without is case insensitive`() {
        assertEquals(talkback, AccessibilityServicesList.without("$talkback:${ours.uppercase()}", ours))
    }

    @Test
    fun `without on only our service gives an empty list`() {
        assertEquals("", AccessibilityServicesList.without(ours, ours))
    }

    @Test
    fun `without handles null empty and stray separators`() {
        assertEquals("", AccessibilityServicesList.without(null, ours))
        assertEquals("", AccessibilityServicesList.without("", ours))
        assertEquals("$talkback:$other", AccessibilityServicesList.without(":$talkback::$ours:$other:", ours))
    }

    @Test
    fun `without removes duplicates of our service`() {
        assertEquals(talkback, AccessibilityServicesList.without("$ours:$talkback:$oursShort", ours))
    }

    @Test
    fun `without leaves the list alone when we are not in it`() {
        assertEquals("$talkback:$other", AccessibilityServicesList.without("$talkback:$other", ours))
    }

    // ---- AccessibilityServicesList.with ---------------------------------------------

    @Test
    fun `with adds our service after the others`() {
        assertEquals("$talkback:$ours", AccessibilityServicesList.with(talkback, ours))
    }

    @Test
    fun `with on null or empty gives only our service`() {
        assertEquals(ours, AccessibilityServicesList.with(null, ours))
        assertEquals(ours, AccessibilityServicesList.with("", ours))
    }

    @Test
    fun `with never adds a duplicate`() {
        assertEquals("$talkback:$oursShort", AccessibilityServicesList.with("$talkback:$oursShort", ours))
        assertEquals("$ours:$talkback", AccessibilityServicesList.with("$ours:$talkback", ours))
    }

    @Test
    fun `with drops empty segments`() {
        assertEquals("$talkback:$other:$ours", AccessibilityServicesList.with("$talkback::$other:", ours))
    }

    @Test
    fun `with after without restores the service`() {
        val start = "$talkback:$ours"
        val paused = AccessibilityServicesList.without(start, ours)
        assertEquals(start, AccessibilityServicesList.with(paused, ours))
    }

    // ---- isPaymentApp ---------------------------------------------------------------

    @Test
    fun `payment apps are recognised`() {
        assertTrue(PaymentPausePolicy.isPaymentApp(gpay, payments))
        assertTrue(PaymentPausePolicy.isPaymentApp(phonepe, payments))
    }

    @Test
    fun `other and unknown apps are not payment apps`() {
        assertFalse(PaymentPausePolicy.isPaymentApp("com.android.launcher3", payments))
        assertFalse(PaymentPausePolicy.isPaymentApp(null, payments))
        assertFalse(PaymentPausePolicy.isPaymentApp(gpay, emptySet()))
    }

    @Test
    fun `tracked apps and reel counter itself are never payment apps`() {
        val listed = payments + setOf("com.instagram.android", "com.google.android.youtube", "com.reelcounter.app")
        assertFalse(PaymentPausePolicy.isPaymentApp("com.instagram.android", listed))
        assertFalse(PaymentPausePolicy.isPaymentApp("com.google.android.youtube", listed))
        assertFalse(PaymentPausePolicy.isPaymentApp("com.reelcounter.app", listed))
    }

    // ---- shouldPause ----------------------------------------------------------------

    @Test
    fun `pauses for a payment app when allowed and switched on`() {
        assertTrue(PaymentPausePolicy.shouldPause(gpay, payments, autoPause = true, canWriteSecure = true))
    }

    @Test
    fun `does not pause when switched off or without the permission`() {
        assertFalse(PaymentPausePolicy.shouldPause(gpay, payments, autoPause = false, canWriteSecure = true))
        assertFalse(PaymentPausePolicy.shouldPause(gpay, payments, autoPause = true, canWriteSecure = false))
    }

    @Test
    fun `does not pause for other apps`() {
        assertFalse(PaymentPausePolicy.shouldPause("com.instagram.android", payments, autoPause = true, canWriteSecure = true))
        assertFalse(PaymentPausePolicy.shouldPause(null, payments, autoPause = true, canWriteSecure = true))
    }

    // ---- resumeDecision -------------------------------------------------------------

    private val pausedAt = 1_000_000L

    @Test
    fun `resumes once another app is in front`() {
        assertEquals(
            ResumeDecision.RESUME,
            PaymentPausePolicy.resumeDecision("com.android.launcher3", payments, pausedAt, pausedAt + 10_000L),
        )
        assertEquals(
            ResumeDecision.RESUME,
            PaymentPausePolicy.resumeDecision("com.instagram.android", payments, pausedAt, pausedAt + 10_000L),
        )
    }

    @Test
    fun `waits while a payment app is in front`() {
        assertEquals(ResumeDecision.WAIT, PaymentPausePolicy.resumeDecision(gpay, payments, pausedAt, pausedAt + 10_000L))
        // Switching from one payment app to another still waits.
        assertEquals(ResumeDecision.WAIT, PaymentPausePolicy.resumeDecision(phonepe, payments, pausedAt, pausedAt + 60_000L))
    }

    @Test
    fun `unknown front app waits until the fallback delay`() {
        val fallback = PaymentPausePolicy.FALLBACK_RESUME_MS
        assertEquals(5 * 60_000L, fallback)
        assertEquals(ResumeDecision.WAIT, PaymentPausePolicy.resumeDecision(null, payments, pausedAt, pausedAt + fallback - 1))
        assertEquals(ResumeDecision.RESUME, PaymentPausePolicy.resumeDecision(null, payments, pausedAt, pausedAt + fallback))
    }

    @Test
    fun `always resumes after the maximum pause`() {
        val max = PaymentPausePolicy.MAX_PAUSE_MS
        assertEquals(30 * 60_000L, max)
        assertEquals(ResumeDecision.WAIT, PaymentPausePolicy.resumeDecision(gpay, payments, pausedAt, pausedAt + max - 1))
        assertEquals(ResumeDecision.RESUME, PaymentPausePolicy.resumeDecision(gpay, payments, pausedAt, pausedAt + max))
    }

    @Test
    fun `a clock that went backwards does not keep tracking off`() {
        // now before pausedAt (clock change): treat like an unknown long pause rather than wait forever.
        assertEquals(ResumeDecision.RESUME, PaymentPausePolicy.resumeDecision(gpay, payments, pausedAt, pausedAt - 1))
    }
}
