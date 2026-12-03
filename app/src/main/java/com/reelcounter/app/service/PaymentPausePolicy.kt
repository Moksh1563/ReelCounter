package com.reelcounter.app.service

import com.reelcounter.app.data.TrackedApp

/**
 * Edits the colon-separated Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES value. Pure string
 * logic (no ComponentName) so it runs in JVM tests. A component may be written "pkg/.Cls" or
 * "pkg/pkg.Cls" and is compared case-insensitively; other services are never touched.
 */
object AccessibilityServicesList {
    private const val SEPARATOR = ':'

    /** [flat] without [component] (every spelling of it), with empty segments dropped. */
    fun without(flat: String?, component: String): String {
        val target = normalise(component)
        return segments(flat).filterNot { normalise(it) == target }.joinToString(SEPARATOR.toString())
    }

    /** [flat] with [component] added at the end unless already present; empty segments dropped. */
    fun with(flat: String?, component: String): String {
        val target = normalise(component)
        val kept = mutableListOf<String>()
        var present = false
        for (segment in segments(flat)) {
            val ours = normalise(segment) == target
            if (ours && present) continue // a duplicate of our service
            if (ours) present = true
            kept += segment
        }
        if (!present) kept += component
        return kept.joinToString(SEPARATOR.toString())
    }

    private fun segments(flat: String?): List<String> = flat.orEmpty().split(SEPARATOR).map { it.trim() }.filter { it.isNotEmpty() }

    /** "pkg/.Cls" becomes "pkg/pkg.Cls"; lower case so spellings compare equal. */
    private fun normalise(component: String): String {
        val c = component.trim().lowercase()
        val slash = c.indexOf('/')
        if (slash <= 0 || slash + 1 >= c.length || c[slash + 1] != '.') return c
        val pkg = c.substring(0, slash)
        return pkg + "/" + pkg + c.substring(slash + 1)
    }
}

enum class ResumeDecision { RESUME, WAIT }

/**
 * When Reel Counter switches itself off for a payment (UPI) app and when it switches back on.
 * Pure logic, no Android types. Only package names are ever looked at, never screen content.
 */
object PaymentPausePolicy {
    /** Without a readable front app (no usage access), turn back on after this long. */
    const val FALLBACK_RESUME_MS = 5 * 60_000L

    /** Safety net: tracking is never left off longer than this, whatever is in front. */
    const val MAX_PAUSE_MS = 30 * 60_000L

    private const val OWN_PACKAGE = "com.reelcounter.app"

    /** True for a package in [paymentApps], except Instagram, YouTube and Reel Counter itself. */
    fun isPaymentApp(pkg: String?, paymentApps: Set<String>): Boolean {
        if (pkg == null || pkg == OWN_PACKAGE || TrackedApp.fromPackage(pkg) != null) return false
        return pkg in paymentApps
    }

    /** Switch off for [frontPackage]? Only a payment app, only when on, only with the permission. */
    fun shouldPause(frontPackage: String?, paymentApps: Set<String>, autoPause: Boolean, canWriteSecure: Boolean): Boolean =
        autoPause && canWriteSecure && isPaymentApp(frontPackage, paymentApps)

    /**
     * Switch back on? Yes once a known non-payment app is in front. With the front app unknown,
     * only after [FALLBACK_RESUME_MS]. Always after [MAX_PAUSE_MS], or if the clock went back.
     */
    fun resumeDecision(frontPackage: String?, paymentApps: Set<String>, pausedAt: Long, now: Long): ResumeDecision {
        val elapsed = now - pausedAt
        return when {
            elapsed < 0 || elapsed >= MAX_PAUSE_MS -> ResumeDecision.RESUME
            frontPackage == null -> if (elapsed >= FALLBACK_RESUME_MS) ResumeDecision.RESUME else ResumeDecision.WAIT
            isPaymentApp(frontPackage, paymentApps) -> ResumeDecision.WAIT
            else -> ResumeDecision.RESUME
        }
    }
}
