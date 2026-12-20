package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.relevance.lifetimeMs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class FirstCopiesTest : InboxFixture() {
    private val firsts = FirstCopies()
    private val feeds = FeedInbox()

    private fun route(
        change: Change,
        caughtUp: Boolean,
    ) = assertNotNull(
        AlertRouting.route(inbox, feeds, mapOf("u1" to change), feed = false, caughtUp = caughtUp, now = now, lifetime = lifetimeMs(24)),
    )

    // The add event then the import event of one copy, as ATAK sends them: the alert the import routes. [stamped]: the
    // import carries a later time than the add, so the Inbox sees a re-timed copy and reports it SILENT, not IGNORED.
    private fun alerts(
        north: Double,
        caughtUp: Boolean,
        stamped: Boolean = false,
    ): List<Raised> {
        val added = observe(enemy(north = north, time = if (stamped) now - 1_000 else now))
        assertEquals(Change.RAISED, added)
        val early = firsts.early("u1", added, 0)
        assertEquals(Change.SILENT, early)
        assertEquals(emptyList(), route(early, caughtUp).alerts, "the add event alerts nothing")
        val import = observe(enemy(north = north))
        assertEquals(if (stamped) Change.SILENT else Change.IGNORED, import)
        val raised = firsts.imported("u1", import)
        assertEquals(Change.RAISED, raised)
        return route(raised, caughtUp).alerts
    }

    @Test
    fun `a catch-up copy beyond 500 m raises no alert`() {
        assertEquals(emptyList(), alerts(north = 770.0, caughtUp = true))
    }

    @Test
    fun `the same copy live raises a near alert at its import`() {
        assertEquals(listOf(Raised("u1", Level.NEAR)), alerts(north = 770.0, caughtUp = false))
    }

    @Test
    fun `a close catch-up still raises a close alert`() {
        assertEquals(listOf(Raised("u1", Level.CLOSE)), alerts(north = 300.0, caughtUp = true))
    }

    @Test
    fun `an import that only re-times the copy still raises the near alert`() {
        assertEquals(listOf(Raised("u1", Level.NEAR)), alerts(north = 770.0, caughtUp = false, stamped = true))
    }

    @Test
    fun `a close catch-up re-timed by its import still raises a close alert`() {
        assertEquals(listOf(Raised("u1", Level.CLOSE)), alerts(north = 300.0, caughtUp = true, stamped = true))
    }

    @Test
    fun `a silent import of a held first copy raises it`() {
        firsts.early("u1", Change.RAISED, 0)
        assertEquals(Change.RAISED, firsts.imported("u1", Change.SILENT))
        assertEquals(emptyList(), firsts.due(Long.MAX_VALUE))
    }

    @Test
    fun `a first copy no import follows goes after the wait`() {
        firsts.early("u1", Change.RAISED, 0)
        assertEquals(emptyList(), firsts.due(1_999))
        assertEquals(listOf("u1"), firsts.due(2_000))
        assertEquals(emptyList(), firsts.due(Long.MAX_VALUE))
        assertEquals(Change.IGNORED, firsts.imported("u1", Change.IGNORED), "the import after the wait is nothing new")
    }

    @Test
    fun `only a new report waits`() {
        for (change in listOf(Change.SILENT, Change.IGNORED, Change.ESCALATED)) {
            assertEquals(change, firsts.early("u1", change, 0))
        }
        assertEquals(emptyList(), firsts.due(Long.MAX_VALUE))
    }

    @Test
    fun `an import that changed it again keeps its own change`() {
        firsts.early("u1", Change.RAISED, 0)
        assertEquals(Change.ESCALATED, firsts.imported("u1", Change.ESCALATED))
        assertEquals(emptyList(), firsts.due(Long.MAX_VALUE))
    }

    @Test
    fun `past the cap a first copy alerts at once`() {
        val small = FirstCopies(cap = 1)
        assertEquals(Change.SILENT, small.early("a", Change.RAISED, 0))
        assertEquals(Change.RAISED, small.early("b", Change.RAISED, 0))
        assertEquals(Change.SILENT, small.early("a", Change.RAISED, 1), "a held uid is held again, not counted twice")
    }
}
