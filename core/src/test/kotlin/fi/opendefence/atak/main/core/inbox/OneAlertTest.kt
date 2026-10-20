package fi.opendefence.atak.main.core.inbox

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * One alert per change (B1): a Direct copy of an enemy goes to the bands, then to Received, as ATAK and `:app` hand it
 * on. Each change alerts once: by its band if the band alerts for it, else by Received; a re-send or a stale arrival
 * never.
 */
class OneAlertTest : InboxFixture() {
    private val feeds = FeedInbox()
    private val alerts = mutableListOf<Pair<String, Level>>()
    private val wait = FeedInbox.PENDING_MS

    // A Direct copy [s] comes now. ATAK adds it to the map, which the bands take, and imports it a moment later, which
    // the bands see again and Received takes, where a new one waits for its notice. A [stock] mark, with no ODMain
    // detail, is timed by when ATAK took it in, so its import copy may differ.
    private fun arrive(
        s: Sighting,
        stock: Boolean = false,
    ) {
        band(s.uid, observe(s))
        now += 5
        band(s.uid, observe(s.copy(observedAt = if (stock) now else s.observedAt, receivedAt = now)))
        received(s.uid, feeds.seen(s, null, tagged = false, catchUp = false, now = now))
    }

    // The tick [ms] later: the bands first, then the copies whose wait ran out, direct.
    private fun tick(ms: Long) {
        now += ms
        inbox.tick(at()).forEach { (key, change) -> band(key, change) }
        feeds.tick(now, { true }, { false }).forEach { (key, change) -> received(key, change) }
    }

    private fun band(
        key: String,
        change: Change,
    ) {
        inbox.alert(key, change)?.let { alerts += key to it }
    }

    private fun received(
        key: String,
        change: Change,
    ) {
        feeds.alert(key, change, now, at().lifetime, inbox.alerted(key))?.let { alerts += key to it }
    }

    @Test
    fun `a close enemy's arrival alerts once, by its band`() {
        arrive(enemy("e"))
        tick(wait)
        assertEquals(listOf("e" to Level.CLOSE), alerts)
        assertTrue(feeds["e"]?.let { it.direct && it.unread } == true, "in Received too, unread")
    }

    @Test
    fun `a stock mark's arrival alerts once, though its import copy differs`() {
        arrive(enemy("e"), stock = true)
        tick(wait)
        assertEquals(listOf("e" to Level.CLOSE), alerts)
    }

    @Test
    fun `a copy Received takes long after its band alerted alerts by Received too`() {
        band("e", observe(enemy("e"))) // from a mission package, or on the map at start
        val t0 = now
        now += minute
        arrive(enemy("e", time = t0))
        tick(wait)
        assertEquals(listOf("e" to Level.CLOSE, "e" to Level.FEED), alerts)
    }

    @Test
    fun `a removed close enemy back 70 m away alerts once, by its band`() {
        arrive(enemy("e"))
        tick(wait)
        inbox.remove("e", now)
        feeds.removed("e", now)
        now += minute
        arrive(enemy("e", north = 350.0))
        assertEquals(listOf("e" to Level.CLOSE, "e" to Level.CLOSE), alerts)
    }

    @Test
    fun `a material move in close alerts once, by Received`() {
        arrive(enemy("e"))
        tick(wait)
        now += minute
        arrive(enemy("e", north = 350.0))
        assertEquals(listOf("e" to Level.CLOSE, "e" to Level.FEED), alerts, "70 m: 'changed · Direct'")
    }

    @Test
    fun `entering near during the wait alerts once, by Received, and entering close, by its band`() {
        listOf("near", "close").forEach { arrive(enemy(it, north = 3_000.0)) }
        now += 10_000
        arrive(enemy("near", north = 1_500.0))
        arrive(enemy("close"))
        tick(wait - 10_000)
        assertEquals(listOf("close" to Level.CLOSE, "near" to Level.FEED), alerts)
    }

    @Test
    fun `a change during the wait is part of the arrival, alerted once`() {
        area = UnitArea(listOf(square(5_000.0, 5_000.0, 2_000.0)), emptyList())
        arrive(enemy("close"))
        arrive(enemy("area", north = 6_000.0, east = 6_000.0))
        now += 10_000
        arrive(enemy("close", north = 350.0)) // moved 70 m: unread again, no band alert
        radius = 9_000 // the area report comes into NEAR: no band alert
        tick(wait - 10_000)
        assertEquals(listOf("close" to Level.CLOSE, "area" to Level.NEAR), alerts)
    }

    @Test
    fun `a plain re-send alerts never`() {
        arrive(enemy("e"))
        tick(wait)
        now += minute
        arrive(enemy("e"))
        tick(wait)
        assertEquals(listOf("e" to Level.CLOSE), alerts)
    }

    @Test
    fun `a stale arrival alerts never`() {
        arrive(enemy("e", time = now - 25 * hour))
        tick(wait)
        assertEquals(emptyList(), alerts)
        assertTrue(feeds["e"]?.unread == true, "listed, unread")
    }
}
