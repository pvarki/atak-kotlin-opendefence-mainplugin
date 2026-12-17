package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.relevance.lifetimeMs
import kotlin.test.Test
import kotlin.test.assertEquals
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
}
