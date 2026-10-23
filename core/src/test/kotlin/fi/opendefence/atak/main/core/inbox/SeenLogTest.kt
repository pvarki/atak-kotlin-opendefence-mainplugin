package fi.opendefence.atak.main.core.inbox

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SeenLogTest {
    private val t0 = 1_800_000_000_000L
    private val minute = 60_000L

    private fun SeenLog.seen(
        uid: String,
        now: Long,
        kind: SeenKind = SeenKind.NEW,
        title: String? = "T-72",
        author: String? = "CP-1",
        unread: Boolean = true,
        cotType: String? = "a-h-G",
    ) = arrived(kind, uid, cotType, title, author, unread, now)

    @Test
    fun `a direct arrival keeps its type, its title after the stamp and its author, each as NetText lets it show`() {
        val log = SeenLog()
        assertEquals(
            SeenEntry(t0, SeenKind.NEW, "u1", "a-h-G", "T-72", "CP-1", read = false),
            log.seen("u1", t0, title = "171242OCT26-T-72"),
        )
        val bad = log.seen("u2", t0, title = "T‮72", author = "A".repeat(25), cotType = "a h")
        assertEquals(SeenEntry(t0, SeenKind.NEW, "u2", read = false), bad, "refused text and type are left out")
        assertNull(log.seen("not a uid", t0))
        assertEquals("ABCDEFGHIJKLMNOPQRSTUVWX", log.seen("u3", t0, title = "ABCDEFGHIJKLMNOPQRSTUVWX")?.title, "24 is kept")
        assertEquals(3, log.entries.size)
    }

    @Test
    fun `a longer title is cut to 24 with an ellipsis, but a refused one is never cut into shape`() {
        val log = SeenLog()
        val long = log.seen("u1", t0, title = "171242OCT26-ENEMY PLATOON NEAR THE BRIDGE", author = null)
        assertEquals("ENEMY PLATOON NEAR THE \u2026", long?.title)
        assertEquals(SeenLog.MAX_LABEL, long?.title?.length)
        assertNull(log.seen("u2", t0, title = "ENEMY PLATOON NEAR THE BRIDGE\u202E")?.title, "refused past the cut")
        assertNull(log.seen("u3", t0, title = "A".repeat(Display.MAX_TAKEN + 1))?.title, "over the longest taken")
    }

    @Test
    fun `a removal is always read, and an arrival is read when the Inbox says so`() {
        val log = SeenLog()
        assertTrue(log.seen("u1", t0, SeenKind.REMOVED)!!.read)
        assertTrue(log.seen("u2", t0, unread = false)!!.read)
        assertFailsWith<IllegalArgumentException> { SeenEntry(t0, SeenKind.REMOVED, "u1", read = false) }
        log.seen("u3", t0)
        log.seen("u3", t0, SeenKind.CHANGED)
        log.seen("u4", t0)
        log.seen("u3", t0, SeenKind.REMOVED)
        assertEquals(listOf("u4"), log.entries.filter { !it.read }.map { it.uid }, "a removal reads its mark's entries")
        log.forget("u3")
        assertEquals(listOf("u1", "u2", "u4"), log.entries.map { it.uid }, "a mark found in a feed is forgotten")
    }

    @Test
    fun `changes of a uid and kind within 10 min merge into its latest entry, moved to the newest`() {
        val log = SeenLog()
        log.seen("u1", t0, SeenKind.CHANGED, unread = false)
        log.seen("u2", t0 + minute)
        val merged = log.seen("u1", t0 + 9 * minute, SeenKind.CHANGED, title = null)!!
        assertEquals(SeenEntry(t0 + 9 * minute, SeenKind.CHANGED, "u1", "a-h-G", "T-72", "CP-1", read = false, count = 2), merged)
        assertEquals(listOf("u2", "u1"), log.entries.map { it.uid })
        log.seen("u1", t0 + 18 * minute, SeenKind.CHANGED)
        assertEquals(3, log.entries.last().count, "within 10 min of the latest")
        log.seen("u1", t0 + 29 * minute, SeenKind.CHANGED)
        log.seen("u1", t0 + 30 * minute, SeenKind.REMOVED)
        assertEquals(listOf(3, 1, 1), log.entries.filter { it.uid == "u1" }.map { it.count }, "later, or another kind")
    }

    @Test
    fun `a clock set back never reorders the log`() {
        val log = SeenLog()
        log.seen("u1", t0)
        assertEquals(t0, log.seen("u2", t0 - 3_600_000)?.at)
        assertEquals(listOf("u1", "u2"), log.entries.map { it.uid })
    }

    @Test
    fun `entries are read by uid, and out after 7 days`() {
        val log = SeenLog()
        log.seen("u1", t0)
        log.seen("u2", t0 + 1)
        assertTrue(log.markRead(setOf("u1")))
        assertFalse(log.markRead(setOf("u1")), "already read")
        assertEquals(listOf(true, false), log.entries.map { it.read })
        log.tick(t0 + SeenLog.KEEP_MS)
        assertEquals(2, log.entries.size)
        log.tick(t0 + SeenLog.KEEP_MS + 1)
        assertEquals(listOf("u2"), log.entries.map { it.uid })
    }

    @Test
    fun `a gap is kept when a minute or longer, at most 64, until it ended over 7 days ago`() {
        val log = SeenLog(t0)
        assertEquals(t0, log.since)
        assertEquals(0L, SeenLog().since)
        log.gap(t0, t0 + minute - 1, GapKind.ATAK_OFF)
        log.gap(-minute, t0, GapKind.OFFLINE)
        assertEquals(emptyList(), log.gaps, "a reload, or a link lost for a tick, is none")
        repeat(SeenLog.MAX_GAPS + 1) { log.gap(t0 + 2 * it * minute, t0 + (2 * it + 1) * minute, GapKind.OFFLINE) }
        assertEquals(SeenLog.MAX_GAPS, log.gaps.size)
        assertEquals(SeenGap(t0 + 2 * minute, t0 + 3 * minute, GapKind.OFFLINE), log.gaps.first(), "the oldest out first")
        log.tick(t0 + 3 * minute + SeenLog.KEEP_MS)
        assertEquals(SeenLog.MAX_GAPS, log.gaps.size, "ended 7 days ago: kept")
        log.tick(t0 + 3 * minute + SeenLog.KEEP_MS + 1)
        assertEquals(t0 + 4 * minute, log.gaps.first().from)
        assertFailsWith<IllegalArgumentException> { SeenGap(t0, t0, GapKind.OFFLINE) }
    }

    @Test
    fun `an Undo makes a uid's newest entry unread again, never a removal`() {
        val log = SeenLog()
        log.seen("u1", t0)
        log.seen("u1", t0 + minute, SeenKind.CHANGED)
        log.seen("u2", t0)
        log.seen("u2", t0 + 1, SeenKind.REMOVED, unread = false)
        log.markRead(setOf("u1", "u2"))
        log.markUnread("u1")
        log.markUnread("u2")
        log.markUnread("u3")
        assertEquals(listOf(true, false, true, true), log.entries.map { it.read })
    }

    @Test
    fun `a flood of 2,500 marks a second keeps the newest 2,000`() {
        val log = SeenLog()
        repeat(2_500) { log.seen("u$it", t0 + it * 400L / 1_000) }
        assertEquals(SeenLog.MAX_ENTRIES, log.entries.size)
        assertEquals("u500", log.entries.first().uid)
        assertEquals("u2499", log.entries.last().uid)
        repeat(SeenLog.MAX_COUNT + 1) { log.seen("u2499", t0 + 1_000) }
        assertEquals(SeenLog.MAX_COUNT, log.entries.last().count, "×n stops at its cap")
    }

    @Test
    fun `an entry names no uid or name when logged`() {
        assertEquals("SeenEntry(kind=NEW, count=1, read=true)", SeenEntry(t0, SeenKind.NEW, "u1", title = "T-72").toString())
    }
}
