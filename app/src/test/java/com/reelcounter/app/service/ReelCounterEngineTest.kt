package com.reelcounter.app.service

import com.reelcounter.app.data.TrackedApp
import org.junit.Assert.assertEquals
import org.junit.Test

class ReelCounterEngineTest {

    private val ig = TrackedApp.INSTAGRAM
    private val engine = ReelCounterEngine()
    private var now = 1_000_000L
    private var counted = 0

    // ---- helpers -----------------------------------------------------------------

    private fun run(actions: List<EngineAction>) {
        counted += actions.count { it is EngineAction.CountReel }
    }

    private fun advance(ms: Long = 2_000L) {
        now += ms
    }

    private fun enterFeed() = run(engine.onFeedVisible(ig, now))

    /** A settled pager event at [index]; [deltaY] > 0 means the content moved down the feed. */
    private fun settle(index: Int, deltaY: Int = ScrollInput.UNDEFINED) {
        advance()
        run(engine.onScroll(ig, now, ScrollInput(fromIndex = index, toIndex = index, itemCount = 50, scrollDeltaY = deltaY, pageHeight = 2000)))
    }

    /** A full swipe from [from] to [to], as a mid-swipe event followed by the settled one. */
    private fun swipe(from: Int, to: Int) {
        advance()
        val lo = minOf(from, to)
        run(engine.onScroll(ig, now, ScrollInput(fromIndex = lo, toIndex = lo + 1, itemCount = 50, pageHeight = 2000)))
        settle(to, deltaY = if (to > from) 1500 else -1500)
    }

    /** Offset-only feed (no indices): one page of movement, down (+) or up (-). */
    private fun offsetPage(direction: Int) {
        advance()
        run(engine.onScroll(ig, now, ScrollInput(scrollDeltaY = 2000 * direction, pageHeight = 2000)))
    }

    private fun leaveApp() {
        advance()
        run(engine.onPassiveEnd(now))
    }

    // ---- first reel --------------------------------------------------------------

    @Test
    fun `opening the feed counts the first reel`() {
        enterFeed()
        assertEquals(1, counted)
    }

    @Test
    fun `first swipe counts even when the only event seen is already settled`() {
        enterFeed()
        settle(1, deltaY = 1800) // throttled: no mid-swipe event delivered
        assertEquals(2, counted)
    }

    @Test
    fun `a layout event at the entry reel does not count twice`() {
        enterFeed()
        settle(0, deltaY = 0)
        assertEquals(1, counted)
        swipe(0, 1)
        assertEquals(2, counted)
    }

    // ---- scrolling back up -------------------------------------------------------

    @Test
    fun `scrolling back up to seen reels does not count`() {
        enterFeed()
        swipe(0, 1)
        swipe(1, 2)
        swipe(2, 3)
        assertEquals(4, counted)
        swipe(3, 2)
        swipe(2, 1)
        assertEquals(4, counted)
    }

    @Test
    fun `scrolling down again over seen reels does not count until a new one`() {
        enterFeed()
        swipe(0, 1)
        swipe(1, 2)
        swipe(2, 1)
        swipe(1, 2) // seen already
        assertEquals(3, counted)
        swipe(2, 3) // new
        assertEquals(4, counted)
    }

    @Test
    fun `offset-only feeds also ignore scrolling back up`() {
        enterFeed()
        offsetPage(+1)
        offsetPage(+1)
        assertEquals(3, counted)
        offsetPage(-1)
        offsetPage(+1) // back onto a seen reel
        assertEquals(3, counted)
        offsetPage(+1) // new reel
        assertEquals(4, counted)
    }

    // ---- coming back to the app ----------------------------------------------------

    @Test
    fun `returning to the same restored reel does not count it again`() {
        enterFeed()
        swipe(0, 1)
        swipe(1, 2)
        assertEquals(3, counted)
        leaveApp()
        advance(60_000)
        enterFeed()
        assertEquals(3, counted)
        swipe(2, 3) // restored at index 2, moves on to a new one
        assertEquals(4, counted)
    }

    @Test
    fun `returning to a reloaded feed counts its first reel`() {
        enterFeed()
        repeat(6) { swipe(it, it + 1) }
        assertEquals(7, counted)
        leaveApp()
        advance(60_000)
        enterFeed() // unknown yet whether this is the old reel or a fresh one
        swipe(0, 1) // indices restarted near the top: the feed was reloaded
        assertEquals(9, counted) // first reel of the new feed + the swipe
    }

    @Test
    fun `returning after a long time counts the first reel immediately`() {
        enterFeed()
        swipe(0, 1)
        leaveApp()
        advance(ReelCounterEngine.RESUME_WINDOW_MS + 1)
        enterFeed()
        assertEquals(3, counted)
    }

    @Test
    fun `scrolling up after returning to a restored feed does not count`() {
        enterFeed()
        repeat(4) { swipe(it, it + 1) }
        assertEquals(5, counted)
        leaveApp()
        advance(60_000)
        enterFeed()
        swipe(4, 3)
        swipe(3, 2)
        assertEquals(5, counted)
    }

    @Test
    fun `a resume that ends before any position is known keeps the old position for the next return`() {
        enterFeed()
        repeat(6) { swipe(it, it + 1) }
        assertEquals(7, counted)
        leaveApp()
        advance(60_000)
        enterFeed() // resumed, entry pending, no scroll events seen
        assertEquals(7, counted)
        leaveApp()
        advance(60_000)
        enterFeed() // pending again; old position must still be remembered
        swipe(0, 1) // feed reloaded at the top: entry reel + the swipe are new
        assertEquals(9, counted)
    }

    @Test
    fun `high-water mark survives a resumed session with no scrolling`() {
        enterFeed()
        repeat(6) { swipe(it, it + 1) }
        swipe(6, 5); swipe(5, 4); swipe(4, 3)
        assertEquals(7, counted)
        leaveApp()
        advance(60_000)
        enterFeed() // restored at reel 3, user just watches it
        advance(10_000)
        leaveApp()
        advance(60_000)
        enterFeed() // restored at reel 3 again
        swipe(3, 4); swipe(4, 5); swipe(5, 6) // all seen before
        assertEquals(7, counted)
        swipe(6, 7) // first new reel
        assertEquals(8, counted)
    }

    @Test
    fun `offset feed restored after leaving does not recount seen reels`() {
        enterFeed()
        repeat(5) { offsetPage(+1) }
        assertEquals(6, counted)
        offsetPage(-1)
        offsetPage(-1) // two above the furthest reel
        leaveApp()
        advance(60_000)
        enterFeed() // restored on the same reel
        offsetPage(+1) // seen already
        offsetPage(+1) // seen already (the furthest one)
        assertEquals(6, counted)
        offsetPage(+1) // new
        assertEquals(7, counted)
    }

    // ---- aborted and slow swipes -------------------------------------------------

    @Test
    fun `aborted first swipe down does not swallow the next reel`() {
        enterFeed()
        assertEquals(1, counted)
        advance()
        // drag starts toward reel 1, then snaps back to reel 0
        run(engine.onScroll(ig, now, ScrollInput(fromIndex = 0, toIndex = 1, itemCount = 50, scrollDeltaY = 400, pageHeight = 2000)))
        settle(0, deltaY = -400)
        assertEquals(1, counted)
        swipe(0, 1) // really lands on reel 1 now
        assertEquals(2, counted)
    }

    @Test
    fun `aborted first swipe up does not count a reel`() {
        enterFeed() // feed opened at index 5 (e.g. from a profile grid)
        assertEquals(1, counted)
        advance()
        // drag toward reel 4 starts, then snaps back to reel 5
        run(engine.onScroll(ig, now, ScrollInput(fromIndex = 4, toIndex = 5, itemCount = 50, scrollDeltaY = -400, pageHeight = 2000)))
        settle(5, deltaY = 400)
        assertEquals(1, counted)
        swipe(5, 6)
        assertEquals(2, counted)
    }

    @Test
    fun `slow first drag still counts the reel it lands on`() {
        enterFeed()
        repeat(ReelCounterEngine.UNSETTLED_LIMIT) {
            advance(100)
            run(engine.onScroll(ig, now, ScrollInput(fromIndex = 0, toIndex = 1, itemCount = 50, scrollDeltaY = 150, pageHeight = 2000)))
        }
        assertEquals(1, counted)
        settle(1, deltaY = 800)
        assertEquals(2, counted)
    }

    @Test
    fun `fast skipping in an offset feed counts every reel landed on`() {
        enterFeed()
        advance(2_000)
        run(engine.onScroll(ig, now, ScrollInput(scrollDeltaY = 2000, pageHeight = 2000)))
        advance(400) // quick skip
        run(engine.onScroll(ig, now, ScrollInput(scrollDeltaY = 2000, pageHeight = 2000)))
        assertEquals(3, counted)
    }

    // ---- list reloads ------------------------------------------------------------

    @Test
    fun `a refreshed list mid-session counts its new reels`() {
        enterFeed()
        repeat(10) { swipe(it, it + 1) }
        assertEquals(11, counted)
        advance()
        // pull to refresh: a new, shorter list, shown from the top
        run(engine.onScroll(ig, now, ScrollInput(fromIndex = 0, toIndex = 0, itemCount = 12, scrollDeltaY = 0, pageHeight = 2000)))
        advance()
        run(engine.onScroll(ig, now, ScrollInput(fromIndex = 0, toIndex = 1, itemCount = 12, scrollDeltaY = 900, pageHeight = 2000)))
        advance()
        run(engine.onScroll(ig, now, ScrollInput(fromIndex = 1, toIndex = 1, itemCount = 12, scrollDeltaY = 900, pageHeight = 2000)))
        assertEquals(13, counted) // new top reel + 1 swipe
    }

    @Test
    fun `jumping back to the top of the same list does not count`() {
        enterFeed()
        repeat(10) { swipe(it, it + 1) }
        assertEquals(11, counted)
        settle(0, deltaY = -20000) // tap the tab: scroll to top, same list
        swipe(0, 1)
        assertEquals(11, counted)
    }

    // ---- sessions ----------------------------------------------------------------

    @Test
    fun `session end reports the reels counted in it`() {
        enterFeed()
        swipe(0, 1)
        swipe(1, 0)
        swipe(0, 1)
        swipe(1, 2)
        advance()
        val end = engine.onPassiveEnd(now).filterIsInstance<EngineAction.EndSession>().single()
        assertEquals(3, end.reelCount)
    }
}
