package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.relevance.Freshness
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.Status
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InboxTickTest : InboxFixture() {
    private fun walk(north: Double) {
        me = Fix(HOME.at(north = north).lat, HOME.lon)
    }

    private fun tick() = inbox.tick(at())

    @Test
    fun `walking towards a known mark raises it into close, once`() {
        observe(enemy(north = 1_500.0))
        inbox.markRead(listOf("u1"))
        walk(900.0)
        assertEquals(emptyMap(), tick(), "600 m away is not yet close")
        walk(1_050.0)
        assertEquals(mapOf("u1" to Change.ESCALATED), tick())
        assertTrue(report().unread)
        assertEquals(Level.CLOSE, inbox.alert("u1", Change.ESCALATED))
        walk(950.0)
        assertEquals(emptyMap(), tick(), "on the margin it stays close")
        assertEquals(Band.CLOSE, report().band)
    }

    @Test
    fun `a walk-in keeps the copy its next move is measured from`() {
        observe(enemy(north = 1_500.0))
        inbox.markRead(listOf("u1"))
        assertEquals(Change.SILENT, observe(enemy(north = 1_540.0)), "40 m")
        walk(1_100.0)
        assertEquals(mapOf("u1" to Change.ESCALATED), tick())
        inbox.markRead(listOf("u1"))
        assertEquals(Change.RESEEN, observe(enemy(north = 1_560.0)), "60 m from its last change")
    }

    @Test
    fun `jitter at the edge never alerts twice`() {
        observe(enemy(north = 480.0))
        val escalations =
            listOf(30.0, -70.0, 50.0, -100.0, 0.0, -110.0).sumOf {
                walk(it)
                tick().size
            }
        assertEquals(0, escalations)
        assertEquals(Band.CLOSE, report().band)
    }

    @Test
    fun `walking away is silent`() {
        observe(enemy(north = 400.0))
        walk(-3_000.0)
        assertEquals(emptyMap(), tick())
        assertEquals(Band.OUT, report().band)
        assertTrue(inbox.rows().isEmpty())
    }

    @Test
    fun `a larger radius applies at once, without an alert`() {
        observe(enemy(north = 3_000.0))
        radius = 5_000
        assertEquals(mapOf("u1" to Change.ESCALATED), tick())
        assertEquals(listOf("u1"), keys(Section.NEAR))
        assertNull(inbox.alert("u1", Change.ESCALATED))
    }

    @Test
    fun `a read report that leaves a band and comes back stays read and where it was`() {
        observe(enemy(north = 1_500.0))
        inbox.markRead(listOf("u1"))
        val since = report().since
        radius = 1_000
        assertEquals(emptyMap(), tick())
        assertEquals(Band.OUT, report().band)
        radius = 2_000
        assertEquals(emptyMap(), tick(), "ENEMY NEAR ME 2, 1, 2 km: not news")
        assertEquals(Band.NEAR, report().band)
        assertFalse(report().unread)
        assertEquals(since, report().since)
        assertEquals(0, inbox.badged().size)
    }

    @Test
    fun `a report read restored from the read set also stays read`() {
        inbox = Inbox(ReadSet().apply { add("u1", now) })
        observe(enemy(north = 1_500.0))
        assertFalse(report().unread)
        walk(-1_000.0)
        tick()
        walk(0.0)
        assertEquals(emptyMap(), tick())
        assertFalse(report().unread)
    }

    @Test
    fun `a walk-in escalation is still unread, and counted, after a restart`() {
        val read = ReadSet()
        inbox = Inbox(read)
        observe(enemy(north = 1_500.0))
        inbox.markRead(listOf("u1"))
        walk(1_050.0)
        assertEquals(mapOf("u1" to Change.ESCALATED), tick())
        assertFalse("u1" in read, "the escalation forgot it, as an update does")
        inbox = Inbox(ReadSet.parse(read.format()).value)
        observe(enemy(north = 1_500.0))
        assertTrue(report().unread)
        assertEquals(Band.CLOSE, report().band)
        assertEquals(1, inbox.unreadClose())
    }

    @Test
    fun `close is news even after reading it, and so is a band closer than any read in`() {
        observe(enemy(north = 400.0))
        inbox.markRead(listOf("u1"))
        walk(-300.0)
        assertEquals(emptyMap(), tick())
        assertEquals(Band.NEAR, report().band)
        walk(0.0)
        assertEquals(mapOf("u1" to Change.ESCALATED), tick(), "walking into a known threat again")
        assertTrue(report().unread)
        area = UnitArea(emptyList(), listOf(point(north = 3_000.0)))
        observe(enemy("u2", north = 3_000.0))
        inbox.markRead(listOf("u2"))
        assertEquals(Band.AREA, report("u2").band)
        walk(1_500.0)
        assertEquals(Change.ESCALATED, tick()["u2"], "read in my unit's area, now near me")
        assertTrue(report("u2").unread)
    }

    @Test
    fun `reports age, then go to Older and off the badge`() {
        observe(enemy())
        now += 12 * hour
        tick()
        assertEquals(Freshness.AGING, report().freshness)
        assertEquals(1, inbox.badged().size)
        now += 12 * hour
        tick()
        assertEquals(listOf("u1"), keys(Section.OLDER))
        assertEquals(0, inbox.badged().size)
        assertTrue(inbox.unread().isEmpty())
    }

    @Test
    fun `a lost fix pauses close, and its return re-measures without a second alert`() {
        observe(enemy())
        me = null
        assertEquals(emptyMap(), tick())
        assertEquals(Band.CLOSE, report().band)
        assertEquals(listOf("u1"), keys(Section.NO_FIX))
        assertNull(report().distance)
        walk(0.0)
        assertEquals(emptyMap(), tick())
        assertEquals(listOf("u1"), keys(Section.CLOSE))
    }

    @Test
    fun `a removed row stays ten minutes off the badge, then goes`() {
        observe(enemy())
        assertEquals(Change.REMOVED, inbox.remove("u1", now))
        assertEquals(Change.IGNORED, inbox.remove("u1", now))
        assertEquals(Change.IGNORED, inbox.remove("nothing", now))
        assertEquals(Standing.REMOVED, report().standing)
        assertEquals(0, inbox.badged().size)
        assertEquals(listOf("u1"), keys(Section.CLOSE))
        now += Inbox.KEEP_GONE_MS - 1
        tick()
        assertTrue(inbox.has("u1"))
        now += 1
        tick()
        assertFalse(inbox.has("u1"))
    }

    @Test
    fun `a turned row goes after ten minutes, or at once when the clock goes back`() {
        observe(enemy())
        observe(enemy("u2"))
        observe(enemy(identity = Identity.FRIEND))
        inbox.remove("u2", now)
        now += Inbox.KEEP_GONE_MS
        tick()
        assertFalse(inbox.has("u1") || inbox.has("u2"))
        observe(enemy("u3"))
        inbox.remove("u3", now)
        now -= hour
        tick()
        assertFalse(inbox.has("u3"))
    }

    @Test
    fun `a removed mark that comes back is new again`() {
        observe(enemy())
        inbox.remove("u1", now)
        assertEquals(Change.RAISED, observe(enemy(north = 300.0)))
        assertEquals(Standing.LIVE, report().standing)
    }

    @Test
    fun `destroyed leaves once stale`() {
        observe(enemy(status = Status.DESTROYED))
        now += 24 * hour
        tick()
        assertFalse(inbox.has("u1"))
    }

    @Test
    fun `at most 200 rows, read ones dropped first, then those outside every band`() {
        repeat(50) { observe(enemy("read$it", north = 1_000.0, time = now - 60 * minute + it)) }
        inbox.markRead((0 until 50).map { "read$it" })
        repeat(150) { observe(enemy("far$it", north = 9_000.0, time = now - 30 * minute + it)) }
        assertEquals(Change.RAISED, observe(enemy("close", time = now - 90 * minute)))
        assertEquals(Inbox.MAX_ROWS, inbox.reports().size)
        assertFalse(inbox.has("read0"), "the oldest read row went first")
        assertTrue(inbox.has("read1") && inbox.has("close"))
        repeat(60) { observe(enemy("near$it", north = 1_500.0)) }
        assertEquals(Inbox.MAX_ROWS, inbox.reports().size)
        assertTrue((0 until 50).none { inbox.has("read$it") })
        assertFalse(inbox.has("far0") || inbox.has("far10"), "then the oldest outside every band")
        assertTrue(inbox.has("far11") && inbox.has("close"))
        assertEquals(61, inbox.dropped)
    }

    @Test
    fun `a full inbox drops a stale arrival rather than an unread report`() {
        repeat(Inbox.MAX_ROWS) { observe(enemy("near$it", north = 1_500.0)) }
        assertEquals(Change.IGNORED, observe(enemy("stale", north = 1_000.0, time = now - 25 * hour)))
        assertFalse(inbox.has("stale"))
        assertEquals(Inbox.MAX_ROWS, inbox.reports().size)
        assertEquals(Inbox.MAX_ROWS, inbox.badged().size, "every unread report still counts")
    }
}
