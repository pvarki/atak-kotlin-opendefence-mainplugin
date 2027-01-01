package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.relevance.lifetimeMs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AlertRoutingTest : InboxFixture() {
    private val feeds = FeedInbox()
    private val lifetime = lifetimeMs(24)

    private fun bands(
        changes: Map<String, Change>,
        caughtUp: Boolean = false,
    ) = AlertRouting.route(inbox, feeds, changes, feed = false, caughtUp = caughtUp, now = now, lifetime = lifetime)

    private fun received(changes: Map<String, Change>) =
        AlertRouting.route(inbox, feeds, changes, feed = true, caughtUp = false, now = now, lifetime = lifetime)

    private fun readStale(changes: Map<String, Change>) = AlertRouting.readStaleArrivals(inbox, feeds, changes, lifetime)

    @Test
    fun `nothing changed is nothing to do, not even a key set`() {
        observe(enemy())
        assertNull(bands(emptyMap()))
        assertNull(bands(mapOf("u1" to Change.IGNORED, "u2" to Change.IGNORED)))
        assertNull(received(emptyMap()))
        assertNull(received(mapOf("u1" to Change.IGNORED)))
    }

    @Test
    fun `a change with no alert still reports the key set`() {
        observe(enemy())
        val routed = assertNotNull(bands(mapOf("u1" to Change.SILENT, "u2" to Change.IGNORED)))
        assertEquals(emptyList(), routed.alerts)
        assertEquals(emptyMap(), routed.tally)
        assertEquals(setOf("u1"), routed.known)
    }

    @Test
    fun `the bands' alerts come in the order of the changes, counted by band in the bands' order`() {
        observe(enemy("near", north = 1_500.0))
        observe(enemy("close-1"))
        observe(enemy("close-2", north = 300.0))
        val changes = linkedMapOf("near" to Change.RAISED, "close-1" to Change.RAISED, "close-2" to Change.ESCALATED, "x" to Change.IGNORED)
        val routed = assertNotNull(bands(changes))
        assertEquals(
            listOf(Raised("near", Level.NEAR), Raised("close-1", Level.CLOSE), Raised("close-2", Level.CLOSE)),
            routed.alerts,
        )
        assertEquals(listOf(Band.CLOSE to 2, Band.NEAR to 1), routed.tally.toList(), "close first, whatever came first")
    }

    @Test
    fun `what Data Sync caught up after offline time alerts only for a close enemy`() {
        observe(enemy("near", north = 1_500.0))
        observe(enemy("close"))
        val routed = assertNotNull(bands(linkedMapOf("near" to Change.RAISED, "close" to Change.RAISED), caughtUp = true))
        assertEquals(listOf(Raised("close", Level.CLOSE)), routed.alerts)
        assertEquals(mapOf(Band.CLOSE to 1), routed.tally)
    }

    @Test
    fun `an urgent request alerts but is no report, so the tally leaves it out`() {
        val urgent = Post("fi.opendefence.atak.example", "p1", PostKind.NEEDS, "Tehtävä", urgent = true)
        val calm = Post("fi.opendefence.atak.example", "p2", PostKind.NEEDS, "Toinen")
        val changes = linkedMapOf(urgent.key to inbox.post(urgent, now), calm.key to inbox.post(calm, now))
        val routed = assertNotNull(bands(changes))
        assertEquals(listOf(Raised(urgent.key, Level.URGENT)), routed.alerts)
        assertEquals(emptyMap(), routed.tally)
        assertEquals(emptySet(), routed.known, "posts are no pictured report and no Received row")
    }

    @Test
    fun `a change to Received's rows alerts as the feeds say, and the bands' count and caught-up rule are not theirs`() {
        feeds.seen(enemy("a"), "2 BMP", tagged = true, catchUp = false, now = now)
        val routed = assertNotNull(AlertRouting.route(inbox, feeds, mapOf("a" to Change.RAISED), true, true, now, lifetime))
        assertEquals(listOf(Raised("a", Level.FEED)), routed.alerts, "caught up is the bands' rule alone")
        assertEquals(emptyMap(), routed.tally, "the log counts the bands' alerts only")
        assertEquals(emptyList(), assertNotNull(received(mapOf("a" to Change.SILENT))).alerts)
    }

    @Test
    fun `Received does not alert for a change a band alerted for`() {
        observe(enemy("a"))
        val band = assertNotNull(bands(mapOf("a" to Change.RAISED)))
        assertEquals(listOf(Raised("a", Level.CLOSE)), band.alerts)
        feeds.seen(enemy("a"), null, tagged = true, catchUp = false, now = now)
        val feed = assertNotNull(received(mapOf("a" to Change.RAISED)))
        assertEquals(emptyList(), feed.alerts, "one alert per change")
        feeds.seen(enemy("b"), null, tagged = true, catchUp = false, now = now)
        assertEquals(listOf(Raised("b", Level.FEED)), assertNotNull(received(mapOf("b" to Change.RAISED))).alerts, "no band, no hold-back")
    }

    @Test
    fun `the copy in Received of a stale arrival is read as it comes, and no other`() {
        val old = enemy("old", north = 1_000.0, time = now - 25 * hour)
        observe(old)
        observe(enemy("bmp"))
        feeds.seen(old, null, tagged = true, catchUp = false, now = now)
        feeds.seen(enemy("bmp"), null, tagged = true, catchUp = false, now = now)
        feeds.seen(enemy("other"), null, tagged = true, catchUp = false, now = now)
        val changes = linkedMapOf("old" to Change.RAISED, "bmp" to Change.RAISED, "other" to Change.RAISED)
        assertTrue(readStale(changes))
        assertEquals(listOf("old" to false, "bmp" to true, "other" to true), listOf("old", "bmp", "other").map { it to feeds[it]?.unread })
        assertFalse(readStale(changes), "once: nothing more to read")
    }

    @Test
    fun `a stale arrival beyond every band is read in Received too, though no row lists it`() {
        val far = enemy("far", north = 9_000.0, time = now - 25 * hour)
        observe(far)
        feeds.seen(far, null, tagged = true, catchUp = false, now = now)
        assertFalse("far" in inbox.listed(), "no row of the Inbox lists it")
        assertTrue(readStale(mapOf("far" to Change.RAISED)))
        assertEquals(false, feeds["far"]?.unread, "read, so not new in Received, on the strip or on the badge")
    }

    @Test
    fun `a mark that came fresh and went stale unread stays unread in Received after a restart`() {
        val bmp = enemy("bmp", north = 1_000.0)
        feeds.seen(bmp, null, tagged = true, catchUp = false, now = now)
        now += 25 * hour
        observe(bmp) // the Inbox is rebuilt from the map at start: stale, it takes the mark as read
        assertEquals(setOf("bmp"), inbox.staleReports())
        assertFalse(readStale(mapOf("bmp" to Change.SILENT)), "it came fresh: no stale arrival")
        assertEquals(true, feeds["bmp"]?.unread)
        assertEquals(false, inbox.reports().single().unread, "the Inbox's dot is gone, as it is after any restart")
    }

    @Test
    fun `a copy is a stale arrival from the moment its observation is as old as the lifetime`() {
        val edge = enemy("edge", north = 1_000.0, time = now - lifetime)
        val early = enemy("early", north = 1_000.0, time = now - lifetime + 1)
        observe(edge)
        observe(early)
        feeds.seen(edge, null, tagged = true, catchUp = false, now = now)
        feeds.seen(early, null, tagged = true, catchUp = false, now = now)
        assertEquals(setOf("edge"), inbox.staleReports())
        assertTrue(readStale(mapOf("edge" to Change.RAISED, "early" to Change.RAISED)))
        assertEquals(listOf(false, true), listOf("edge", "early").map { feeds[it]?.unread })
    }

    @Test
    fun `a stale arrival's copy is read only when its change is not ignored`() {
        val old = enemy("old", north = 1_000.0, time = now - 25 * hour)
        observe(old)
        feeds.seen(old, null, tagged = true, catchUp = false, now = now)
        assertFalse(readStale(mapOf("old" to Change.IGNORED, "x" to Change.RAISED)))
        assertEquals(true, feeds["old"]?.unread)
        assertFalse(readStale(emptyMap()))
        assertTrue(readStale(mapOf("old" to Change.SILENT)))
        assertEquals(false, feeds["old"]?.unread)
    }

    @Test
    fun `a stale arrival's later material edit stays read in Received as it does in the Inbox`() {
        val old = enemy("old", north = 1_000.0, time = now - 25 * hour)
        observe(old)
        feeds.seen(old, null, tagged = true, catchUp = false, now = now)
        readStale(mapOf("old" to Change.RAISED))
        val moved = enemy("old", north = 1_200.0, time = now - 25 * hour)
        observe(moved)
        val change = feeds.seen(moved, null, tagged = false, catchUp = false, now = now + 1)
        assertEquals(Change.ESCALATED, change)
        assertEquals(true, feeds["old"]?.unread, "a material edit is unread again")
        assertTrue(readStale(mapOf("old" to change)))
        assertEquals(false, feeds["old"]?.unread)
    }

    @Test
    fun `a stale arrival's copy stays read over a material edit after its Older row was read`() {
        val old = enemy("old", north = 1_000.0, time = now - 25 * hour)
        observe(old)
        feeds.seen(old, null, tagged = true, catchUp = false, now = now)
        readStale(mapOf("old" to Change.RAISED))
        inbox.markRead(listOf("old"))
        val moved = enemy("old", north = 1_200.0, time = now - 25 * hour)
        observe(moved)
        val change = feeds.seen(moved, null, tagged = false, catchUp = false, now = now + 1)
        assertTrue(readStale(mapOf("old" to change)))
        assertEquals(false, feeds["old"]?.unread)
    }

    @Test
    fun `a catch-up copy that came fresh is no stale arrival when a live change makes its row after it went stale`() {
        val time = now
        feeds.seen(enemy("a", north = 1_000.0, time = time), null, tagged = false, catchUp = true, now = now)
        now += 25 * hour
        val moved = enemy("a", north = 1_200.0, time = time)
        observe(moved)
        val change = feeds.seen(moved, null, tagged = false, catchUp = false, now = now)
        assertEquals(Change.ESCALATED, change)
        assertEquals(setOf("a"), inbox.staleReports())
        assertFalse(readStale(mapOf("a" to change)))
        assertEquals(true, feeds["a"]?.unread)
    }

    @Test
    fun `a second copy while the first waits for its notice keeps the first one's age`() {
        val mark = enemy("a", north = 1_000.0, time = now)
        feeds.seen(mark, null, tagged = false, catchUp = false, now = now)
        now += 25 * hour
        feeds.seen(mark, null, tagged = false, catchUp = false, now = now)
        observe(mark)
        val change = feeds.tagged("a", now)
        assertEquals(Change.RAISED, change)
        assertFalse(readStale(mapOf("a" to change)))
        assertEquals(true, feeds["a"]?.unread)
    }

    @Test
    fun `a read direct row that came fresh and last changed stale is no stale arrival after a restart`() {
        val time = now
        val log = SeenLog()
        log.arrived(SeenKind.NEW, "a", "a-h-G", null, null, unread = false, now = time)
        log.arrived(SeenKind.CHANGED, "a", "a-h-G", null, null, unread = false, now = time + 25 * hour)
        now += 26 * hour
        val back = FeedInbox(log)
        back.restored(enemy("a", north = 1_000.0, time = time), null)
        val moved = enemy("a", north = 1_200.0, time = time)
        observe(moved)
        val change = back.seen(moved, null, tagged = false, catchUp = false, now = now)
        assertEquals(Change.ESCALATED, change)
        assertFalse(AlertRouting.readStaleArrivals(inbox, back, mapOf("a" to change), lifetime))
        assertEquals(true, back["a"]?.unread)
    }

    @Test
    fun `a mark sent again after its removal and read stale is a stale arrival after a restart`() {
        val time = now
        val log = SeenLog()
        log.arrived(SeenKind.NEW, "a", "a-h-G", null, null, unread = false, now = time - 48 * hour)
        log.arrived(SeenKind.REMOVED, "a", "a-h-G", null, null, unread = false, now = time - 47 * hour)
        log.arrived(SeenKind.NEW, "a", "a-h-G", null, null, unread = false, now = time + 25 * hour)
        now += 26 * hour
        val back = FeedInbox(log)
        back.restored(enemy("a", north = 1_000.0, time = time), null)
        val moved = enemy("a", north = 1_200.0, time = time)
        observe(moved)
        val change = back.seen(moved, null, tagged = false, catchUp = false, now = now)
        assertEquals(Change.ESCALATED, change)
        assertTrue(AlertRouting.readStaleArrivals(inbox, back, mapOf("a" to change), lifetime))
        assertEquals(false, back["a"]?.unread)
    }

    @Test
    fun `an observation already stale by the lifetime never alerts in Received`() {
        feeds.seen(enemy("a", time = now), null, tagged = true, catchUp = false, now = now)
        val changes = mapOf("a" to Change.RAISED)
        val late = assertNotNull(AlertRouting.route(inbox, feeds, changes, true, false, now + lifetime, lifetime))
        assertEquals(emptyList(), late.alerts)
        val early = assertNotNull(AlertRouting.route(inbox, feeds, changes, true, false, now + lifetime - 1, lifetime))
        assertEquals(listOf(Raised("a", Level.FEED)), early.alerts)
    }

    @Test
    fun `the key set holds every picture and every Received row, caught up or not, as a copy`() {
        observe(enemy("band"))
        observe(enemy("mine", mine = true))
        feeds.seen(enemy("row"), null, tagged = true, catchUp = false, now = now)
        feeds.seen(enemy("fold"), null, tagged = false, catchUp = true, now = now)
        feeds.seen(enemy("waiting"), null, tagged = false, catchUp = false, now = now)
        feeds.seen(enemy("catching"), null, tagged = false, catchUp = true, now = now)
        feeds.settle(now + 1, { true }, mapOf("fold" to false))
        inbox.remove("band", now)
        val routed = assertNotNull(received(mapOf("row" to Change.SILENT)))
        val sorted = inbox.pictured().map { it.key }.toSet() + (feeds.rows(emptySet()) + feeds.caughtUp()).map { it.key }
        assertEquals(setOf("band", "mine", "row", "fold"), routed.known, "a copy still waiting for its notice or the history is not held")
        assertEquals(sorted, routed.known, "what the sorted lists gave")
        observe(enemy("later"))
        assertTrue("later" !in routed.known, "a copy, replaced whole at the next change")
        assertEquals(setOf("band", "mine", "row", "fold", "later"), assertNotNull(bands(mapOf("later" to Change.RAISED))).known)
    }

    @Test
    fun `a copy that came fresh stays unread over a stale change and a restart`() {
        val stale = enemy("old", north = 1_000.0, time = now - 25 * hour)
        // What a restart keeps: unread, at the time of a change made when the observation was stale already.
        val kept = UnreadSet("tak").apply { add("old", now - minute) }
        val restarted = FeedInbox(back = kept)
        observe(stale)
        restarted.restored(stale, null)
        assertFalse(AlertRouting.readStaleArrivals(inbox, restarted, mapOf("old" to Change.SILENT), lifetime))
        assertEquals(true, restarted["old"]?.unread)
        val moved = enemy("old", north = 1_200.0, time = now - 25 * hour)
        restarted.seen(moved, null, tagged = true, catchUp = false, now = now)
        assertFalse(AlertRouting.readStaleArrivals(inbox, restarted, mapOf("old" to Change.ESCALATED), lifetime))
        assertEquals(true, restarted["old"]?.unread)
    }
}
