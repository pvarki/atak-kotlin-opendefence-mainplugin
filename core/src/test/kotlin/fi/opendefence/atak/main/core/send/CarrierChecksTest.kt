package fi.opendefence.atak.main.core.send

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CarrierChecksTest {
    private val fires = Feed("tak-8443-ssl-FIRES", "FIRES")
    private val connect = "tak:8443:ssl"
    private val me = "ANDROID-me"
    private val checks = CarrierChecks()
    private val told = mutableListOf<Feed>()

    private fun tick(
        now: Long,
        since: Long = 0,
    ) = checks.tick(Link(now, since)) { told += it }

    private fun added(
        uid: String = "u1",
        creator: String? = me,
        feed: String = "FIRES",
        kind: ContentKind = ContentKind.ADDED,
    ) = FeedChange(feed, creator, listOf(ContentChange(kind, uid, creator, null, null)))

    @Test
    fun `a carrier no notice confirmed in 30 seconds online fails once, and tells its feed`() {
        checks.handed(listOf("u1"), fires, 1_000)
        assertEquals(emptyList(), tick(30_999))
        assertNull(checks.failed("u1"))
        assertEquals(listOf("u1"), tick(31_000))
        assertEquals(listOf(fires), told)
        assertEquals(emptyList(), tick(32_000), "once")
        assertEquals(listOf(fires), told)
        assertEquals(fires, checks.failed("u1"))
    }

    @Test
    fun `a link that came up after the carrier restarts the wait and tells no feed`() {
        checks.handed(listOf("u1"), fires, 1_000)
        assertEquals(emptyList(), tick(31_000, since = 5_000))
        assertEquals(listOf("u1"), tick(35_000, since = 5_000))
        assertEquals(emptyList(), told)
    }

    @Test
    fun `offline time never counts`() {
        checks.handed(listOf("u1"), fires, 1_000)
        assertEquals(emptyList(), checks.tick(null) { told += it })
        assertEquals(emptyList(), checks.tick(null) { told += it })
        assertNull(checks.failed("u1"))
        assertEquals(listOf("u1"), tick(31_000))
    }

    @Test
    fun `more than 5 carriers at once wait 60 seconds, 5 wait 30`() {
        checks.handed((1..6).map { "s$it" }, fires, 0)
        checks.handed((1..5).map { "f$it" }, fires, 0)
        assertEquals((1..5).map { "f$it" }, tick(30_000))
        assertEquals((1..6).map { "s$it" }, tick(60_000))
    }

    @Test
    fun `my own add notice from that feed and server confirms it, and says if it had failed`() {
        checks.handed(listOf("u1", "u2"), fires, 0)
        assertFalse(checks.noticed(added("u1"), connect, me))
        assertNull(checks.failed("u1"))
        tick(30_000)
        assertEquals(fires, checks.failed("u2"))
        assertTrue(checks.noticed(added("u2"), connect, me))
        assertNull(checks.failed("u2"))
        assertEquals(emptyList(), tick(90_000), "nothing left to fail")
    }

    @Test
    fun `no other notice confirms it`() {
        checks.handed(listOf("u1"), fires, 0)
        tick(30_000)
        val others =
            listOf(
                added(creator = "ANDROID-cp") to connect,
                added(creator = null) to connect,
                added(feed = "OTHER") to connect,
                added() to "other:8443:ssl",
                added(kind = ContentKind.REMOVED) to connect,
            )
        others.forEach { (change, server) -> assertFalse(checks.noticed(change, server, me)) }
        assertFalse(checks.noticed(added(), connect, ""), "a device that does not know its uid confirms nothing")
        assertEquals(fires, checks.failed("u1"), "still failed")
        assertTrue(checks.noticed(added(), connect, me))
    }

    @Test
    fun `handed again after a failure clears it, and the wait starts over`() {
        checks.handed(listOf("u1"), fires, 0)
        tick(30_000)
        checks.handed(listOf("u1"), fires, 40_000)
        assertNull(checks.failed("u1"))
        assertEquals(emptyList(), tick(69_999))
        assertEquals(listOf("u1"), tick(70_000))
    }

    @Test
    fun `reached is true only for a failed one, and clears either`() {
        checks.handed(listOf("u1", "u2"), fires, 0)
        assertFalse(checks.reached("u1"), "not failed yet")
        assertEquals(listOf("u2"), tick(30_000))
        assertTrue(checks.reached("u2"))
        assertFalse(checks.reached("u2"), "gone")
        assertFalse(checks.reached("never handed"))
        assertEquals(emptyList(), tick(90_000))
    }

    @Test
    fun `only the newest are checked`() {
        val few = CarrierChecks(cap = 2)
        few.handed(listOf("a"), fires, 0)
        few.handed(listOf("b"), fires, 1)
        few.handed(listOf("c"), fires, 2)
        assertEquals(listOf("b", "c"), few.tick(Link(40_000, 0)))
        assertNull(few.failed("a"))
    }
}
