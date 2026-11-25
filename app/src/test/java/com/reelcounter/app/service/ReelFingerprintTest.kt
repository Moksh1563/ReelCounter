package com.reelcounter.app.service

import com.reelcounter.app.data.TrackedApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ReelFingerprintTest {

    private val ig = TrackedApp.INSTAGRAM
    private val yt = TrackedApp.YOUTUBE

    private fun fp(vararg texts: String, app: TrackedApp = ig) = ReelFingerprint.of(app, texts.toList())

    @Test
    fun `same video gives the same fingerprint`() {
        assertEquals(
            fp("travel.with.ana", "Sunset over the old harbour", "Original audio"),
            fp("travel.with.ana", "Sunset over the old harbour", "Original audio"),
        )
    }

    @Test
    fun `changing like and comment counts does not change the fingerprint`() {
        assertEquals(
            fp("travel.with.ana", "Sunset over the old harbour", "1,204 likes", "38 comments", "0:12"),
            fp("travel.with.ana", "Sunset over the old harbour", "1.3K likes", "41 comments", "0:31"),
        )
    }

    @Test
    fun `follow and like button states do not change the fingerprint`() {
        assertEquals(
            fp("travel.with.ana", "Sunset over the old harbour", "Follow", "Like"),
            fp("travel.with.ana", "Sunset over the old harbour", "Following", "Unlike"),
        )
    }

    @Test
    fun `expanding a long caption does not change the fingerprint`() {
        assertEquals(
            fp("travel.with.ana", "Sunset over the old harbour in Lisbon… more"),
            fp("travel.with.ana", "Sunset over the old harbour in Lisbon with my best friends this summer"),
        )
    }

    @Test
    fun `different videos give different fingerprints`() {
        assertNotEquals(
            fp("travel.with.ana", "Sunset over the old harbour"),
            fp("travel.with.ana", "Street food tour in Porto"),
        )
    }

    @Test
    fun `the same text in two apps gives different fingerprints`() {
        assertNotEquals(
            fp("travel.with.ana", "Sunset over the old harbour", app = ig),
            fp("travel.with.ana", "Sunset over the old harbour", app = yt),
        )
    }

    @Test
    fun `a screen with only buttons and numbers has no fingerprint`() {
        assertNull(fp("Like", "Comment", "Share", "12.3K", "0:15", "Follow"))
        assertNull(fp())
    }

    @Test
    fun `non-latin captions are kept`() {
        assertNotNull(fp("मुंबई की बारिश", "रोहन"))
        assertNotEquals(fp("मुंबई की बारिश"), fp("दिल्ली की सर्दी"))
    }

    @Test
    fun `fingerprint is a short hash, never the text itself`() {
        val f = fp("travel.with.ana", "Sunset over the old harbour")!!
        assertEquals(32, f.length)
        assertFalse(f.contains("sunset"))
    }

    // ---- review findings: stable for one video, distinct across videos -----------

    @Test
    fun `relative post times do not change the fingerprint`() {
        assertEquals(
            fp("creator.one", "Sunset over the old harbour", "2h ago"),
            fp("creator.one", "Sunset over the old harbour", "3h ago"),
        )
        assertEquals(
            fp("creator.one · 45m ago", "Sunset over the old harbour"),
            fp("creator.one · 1h ago", "Sunset over the old harbour"),
        )
    }

    @Test
    fun `numbered parts of a series are different videos`() {
        assertNotEquals(
            fp("creator.one", "Lisbon trip part 1"),
            fp("creator.one", "Lisbon trip part 2"),
        )
    }

    @Test
    fun `a like button that includes a growing count stays stable`() {
        assertEquals(
            fp("creator.one", "Sunset over the old harbour", "Like this video along with 12,345 other people"),
            fp("creator.one", "Sunset over the old harbour", "Like this video along with 12,999 other people"),
        )
    }

    @Test
    fun `a creator name alone is too weak to identify a video`() {
        assertNull(fp("travel.with.ana", "travel.with.ana · Original audio"))
    }

    @Test
    fun `a caption collapsed after its first line matches the expanded caption`() {
        assertEquals(
            fp("creator.one", "Sunset over the old harbour\n#travel #lisbon"),
            fp("creator.one", "Sunset over the old harbour… more"),
        )
    }

    // ---- landing policy ----------------------------------------------------------

    @Test
    fun `a fingerprinted reel counts once per day`() {
        assertEquals(1, LandingPolicy.reelsToRecord(fingerprint = "abc", alreadySeenToday = false, fallbackNewReels = 0))
        assertEquals(0, LandingPolicy.reelsToRecord(fingerprint = "abc", alreadySeenToday = true, fallbackNewReels = 1))
    }

    @Test
    fun `without a fingerprint the position-based answer is used`() {
        assertEquals(0, LandingPolicy.reelsToRecord(fingerprint = null, alreadySeenToday = false, fallbackNewReels = 0))
        assertEquals(2, LandingPolicy.reelsToRecord(fingerprint = null, alreadySeenToday = false, fallbackNewReels = 2))
    }

    @Test
    fun `a reel scrolled back to never counts, even with an unseen fingerprint`() {
        assertEquals(0, LandingPolicy.reelsToRecord(fingerprint = "abc", alreadySeenToday = false, fallbackNewReels = 0, revisit = true))
        assertEquals(0, LandingPolicy.reelsToRecord(fingerprint = null, alreadySeenToday = false, fallbackNewReels = 0, revisit = true))
    }

    @Test
    fun `reels skipped in a fast swipe still count alongside a fingerprinted landing`() {
        assertEquals(2, LandingPolicy.reelsToRecord(fingerprint = "abc", alreadySeenToday = false, fallbackNewReels = 2, skipped = 1))
        assertEquals(1, LandingPolicy.reelsToRecord(fingerprint = "abc", alreadySeenToday = true, fallbackNewReels = 2, skipped = 1))
    }
}
