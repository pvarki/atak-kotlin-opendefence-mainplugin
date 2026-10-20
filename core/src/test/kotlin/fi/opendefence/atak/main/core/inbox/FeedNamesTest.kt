package fi.opendefence.atak.main.core.inbox

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FeedNamesTest {
    private var admin = listOf("RECON")
    private var writable = listOf("OBS", "recon")
    private var reads = 0
    private val audits = mutableListOf<String>()
    private val mixed = "${Char(0x041E)}${Char(0x0412)}S"

    private val names =
        FeedNames(
            {
                reads++
                admin
            },
            { writable },
            { audits += it },
        )

    @Test
    fun `a name NetText lets show is shown, a refused one is not`() {
        assertEquals("RECON", names.shown("RECON", 0))
        assertEquals("OBS", names.shown("OBS", 0))
        assertEquals("PLAN", names.shown("PLAN", 0), "a feed only a notice named")
        assertNull(names.shown(null, 0))
        assertNull(names.shown("recon", 0), "Data Sync's lookalike of the admin's feed")
        assertNull(names.shown(" OBS", 0), "a lookalike of Data Sync's feed")
        assertNull(names.shown(mixed, 0), "mixed scripts")
        assertNull(names.shown("A${Char(0x2028)}B", 0))
        assertNull(names.shown("Direct", 0), "ODMain's own source word")
        assertEquals(emptyList(), audits.filter { "RECON" in it || "OBS" in it }, "never the name")
    }

    @Test
    fun `each refused name is counted once, up to the cap`() {
        names.shown(mixed, 0)
        names.shown(mixed, 1)
        names.shown("recon", 2)
        names.shown("recon", 3)
        assertEquals(listOf("inbox refused 1 feed names so far", "inbox refused 2 feed names so far"), audits)
        audits.clear()
        (3..FeedNames.MAX_REFUSED + 5).forEach { names.shown("x$it|", it.toLong()) }
        assertEquals(FeedNames.MAX_REFUSED - 2, audits.size)
        assertEquals("inbox refused at least ${FeedNames.MAX_REFUSED} feed names so far", audits.last(), "said once at the cap")
        assertEquals("inbox refused ${FeedNames.MAX_REFUSED - 1} feed names so far", audits[audits.size - 2])
    }

    @Test
    fun `the known feeds are read again only after five seconds`() {
        names.shown("RECON", 1_000)
        names.shown("OBS", 1_000 + FeedNames.KNOWN_MS - 1)
        assertEquals(1, reads)
        admin = listOf("PLAN")
        assertEquals("Plan", names.shown("Plan", 1_000 + FeedNames.KNOWN_MS - 1), "not read yet")
        assertNull(names.shown("plan", 1_000 + FeedNames.KNOWN_MS), "read again: a lookalike of the new admin feed")
        assertEquals(2, reads)
        assertEquals("recon", names.shown("recon", 1_000 + FeedNames.KNOWN_MS + 1), "no longer a lookalike")
        names.shown("RECON", 0)
        assertEquals(3, reads, "a clock that went back reads again")
    }
}
