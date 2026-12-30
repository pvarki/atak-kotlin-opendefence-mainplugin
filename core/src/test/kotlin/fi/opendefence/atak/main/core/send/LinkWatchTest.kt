package fi.opendefence.atak.main.core.send

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LinkWatchTest {
    private val watch = LinkWatch()

    @Test
    fun `the link is up since the first tick that saw a server, and stays so`() {
        assertEquals(Link(1_000, 1_000), watch.at(true, 1_000))
        assertEquals(Link(2_000, 1_000), watch.at(true, 2_000))
        assertEquals(Link(7_000, 1_000), watch.at(true, 7_000), "a tick as late as the gap allows")
    }

    @Test
    fun `no server is no link, and a break starts the link again`() {
        watch.at(true, 1_000)
        assertNull(watch.at(false, 2_000))
        assertEquals(Link(3_000, 3_000), watch.at(true, 3_000))
        assertEquals(Link(4_000, 3_000), watch.at(true, 4_000))
    }

    @Test
    fun `a tick that came too late may have missed a disconnect, and is a break`() {
        watch.at(true, 1_000)
        assertEquals(Link(6_001, 6_001), watch.at(true, 6_001), "past the gap")
        assertEquals(Link(7_000, 6_001), watch.at(true, 7_000))
        assertEquals(Link(60_000, 60_000), watch.at(true, 60_000), "the phone slept")
    }

    @Test
    fun `a clock that ran back is a break`() {
        watch.at(true, 10_000)
        assertEquals(Link(9_000, 9_000), watch.at(true, 9_000))
    }
}
