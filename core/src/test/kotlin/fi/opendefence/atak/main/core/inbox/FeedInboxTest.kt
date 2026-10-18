package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.item.Remarks
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.Status
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FeedInboxTest {
    private val feeds = FeedInbox()
    private val t0 = 1_800_000_000_000L

    private fun copy(
        uid: String = "odmain-1",
        lat: Double = 60.0,
        identity: Identity? = Identity.FRIEND,
        status: Status = Status.PRESENT,
        cotType: String = "a-f-G",
    ) = Sighting(uid, identity, cotType = cotType, points = listOf(Point(lat, 25.0)), observedAt = t0, receivedAt = t0, status = status)

    @Test
    fun `a tagged item is a new unread row, and a copy before its notice waits for it`() {
        assertEquals(Change.RAISED, feeds.seen(copy(), "2 BMP", tagged = true, catchUp = false, now = t0))
        assertEquals(listOf("odmain-1"), feeds.rows(emptySet()).map { it.key })
        assertEquals(FeedEdit.ADDED, feeds.rows(emptySet()).single().edit)
        assertEquals(Level.FEED, feeds.alert("odmain-1", Change.RAISED))
        assertEquals(Change.IGNORED, feeds.seen(copy("odmain-2"), null, tagged = false, catchUp = false, now = t0))
        assertEquals(1, feeds.rows(emptySet()).size, "not from a feed, as far as known")
        assertEquals(Change.RAISED, feeds.tagged("odmain-2", t0 + FeedInbox.PENDING_MS - 1))
        assertEquals(listOf("odmain-2", "odmain-1"), feeds.rows(emptySet()).map { it.key }, "newest first")
        assertEquals(Change.IGNORED, feeds.tagged("odmain-2", t0), "no longer waiting")
        feeds.seen(copy("odmain-3"), null, tagged = false, catchUp = false, now = t0)
        assertEquals(Change.IGNORED, feeds.tagged("odmain-3", t0 + FeedInbox.PENDING_MS), "its notice came too late")
        feeds.seen(copy("odmain-4"), null, tagged = false, catchUp = false, now = t0)
        feeds.tick(t0 + FeedInbox.PENDING_MS)
        assertEquals(Change.IGNORED, feeds.tagged("odmain-4", t0 + 1), "the tick forgot it")
        assertEquals(Change.IGNORED, feeds.seen(copy("bad uid"), null, tagged = true, catchUp = false, now = t0))
        assertEquals(Change.IGNORED, feeds.seen(copy(lat = 91.0), null, tagged = true, catchUp = false, now = t0))
    }

    @Test
    fun `only a material edit brings a row back unread`() {
        feeds.seen(copy(), "text", tagged = true, catchUp = false, now = t0)
        feeds.markRead(listOf("odmain-1"))
        assertEquals(Change.SILENT, feeds.seen(copy(lat = 60.0003), "text", tagged = false, catchUp = false, now = t0 + 1), "33 m")
        assertFalse(feeds.rows(emptySet()).single().unread)
        assertEquals(Change.ESCALATED, feeds.seen(copy(lat = 60.0006), "text", tagged = false, catchUp = false, now = t0 + 2))
        val row = feeds.rows(emptySet()).single()
        assertEquals(FeedEdit.CHANGED, row.edit)
        assertTrue(row.unread)
        assertEquals(t0 + 2, row.since)
        val base = copy(lat = 60.0006)
        listOf(
            Triple(copy(lat = 60.0006, cotType = "a-f-G-U"), "text", "another type"),
            Triple(copy(lat = 60.0006, identity = Identity.HOSTILE), "text", "another identity"),
            Triple(copy(lat = 60.0006, status = Status.DESTROYED), "text", "another state"),
            Triple(base, "other text", "another description"),
        ).forEach { (s, text, why) -> assertTrue(FeedInbox.material(base, "text", s, text), why) }
        assertFalse(FeedInbox.material(base, "text", base.copy(title = "renamed"), " text\n"), "a title, and blanks")
    }

    @Test
    fun `the description is the text after the DTG, whole`() {
        val long = "x".repeat(Remarks.MAX)
        feeds.seen(copy(), "181423OCT26\n$long", tagged = true, catchUp = false, now = t0)
        assertEquals(long, feeds.rows(emptySet()).single().remarks)
        feeds.markRead(listOf("odmain-1"))
        assertEquals(
            Change.SILENT,
            feeds.seen(copy(), "181500OCT26\n$long", tagged = false, catchUp = false, now = t0 + 1),
            "the DTG alone",
        )
        val last = "181423OCT26\n${long.dropLast(1)}y"
        assertEquals(Change.ESCALATED, feeds.seen(copy(), last, tagged = false, catchUp = false, now = t0 + 2), "its last character")
    }

    @Test
    fun `catch-up folds into one quiet line until a live change`() {
        assertEquals(Change.SILENT, feeds.seen(copy(), null, tagged = false, catchUp = true, now = t0))
        assertEquals(emptyList(), feeds.rows(emptySet()))
        assertEquals(listOf("odmain-1"), feeds.caughtUp().map { it.key })
        assertFalse(feeds.caughtUp().single().unread)
        assertNull(feeds.alert("odmain-1", Change.SILENT))
        assertEquals(Change.SILENT, feeds.seen(copy(lat = 61.0), null, tagged = false, catchUp = true, now = t0 + 1))
        assertEquals(1, feeds.caughtUp().size, "still caught up")
        assertEquals(Change.ESCALATED, feeds.seen(copy(lat = 62.0), null, tagged = true, catchUp = false, now = t0 + 2))
        assertEquals(emptyList(), feeds.caughtUp())
        assertTrue(feeds.rows(emptySet()).single().unread)
    }

    @Test
    fun `a removal greys the row for ten minutes, and enemies listed in a band stay there`() {
        feeds.seen(copy(), null, tagged = true, catchUp = false, now = t0)
        feeds.seen(copy("odmain-2", identity = Identity.HOSTILE), null, tagged = true, catchUp = false, now = t0)
        assertEquals(listOf("odmain-1"), feeds.rows(setOf("odmain-2")).map { it.key })
        assertEquals(Change.REMOVED, feeds.removed("odmain-1", t0 + 1))
        assertEquals(Change.IGNORED, feeds.removed("odmain-1", t0 + 2))
        val gone = feeds.rows(emptySet()).first { it.key == "odmain-1" }
        assertEquals(FeedEdit.REMOVED, gone.edit)
        assertFalse(gone.unread)
        assertNull(feeds.alert("odmain-1", Change.RAISED))
        feeds.tick(t0 + FeedInbox.KEEP_GONE_MS)
        assertEquals(1, feeds.rows(setOf("odmain-2")).size)
        feeds.tick(t0 + 1 + FeedInbox.KEEP_GONE_MS)
        assertEquals(listOf("odmain-2"), feeds.rows(emptySet()).map { it.key })
        assertEquals(Change.IGNORED, feeds.seen(copy(), null, tagged = false, catchUp = false, now = t0), "back, untagged")
        assertEquals(Change.IGNORED, feeds.removed("odmain-1", t0), "a waiting copy goes")
        assertEquals(Change.IGNORED, feeds.tagged("odmain-1", t0))
    }

    @Test
    fun `FOR YOU keeps one notice per mark, the latest, for a day`() {
        val changed = MineNotice(MineKind.CHANGED, "odmain-1", "171242OCT26-T-72", "OBS", "ANDROID-2", at = t0)
        assertEquals(Change.RAISED, feeds.note(changed))
        val removed = changed.copy(kind = MineKind.REMOVED, at = t0 + 1)
        feeds.note(removed)
        feeds.note(MineNotice(MineKind.REMOVED_HERE_ONLY, "odmain-2", null, null, null, listOf("HQ"), at = t0 + 2))
        assertEquals(listOf("odmain-2", "odmain-1"), feeds.mine().map { it.uid })
        assertEquals(removed, feeds.mine().last())
        assertTrue(feeds.markRead(listOf("odmain-1")))
        assertFalse(feeds.markRead(listOf("odmain-1", "nobody")))
        assertFalse(feeds.mine().last().unread)
        feeds.tick(t0 + 1 + FeedInbox.MINE_MS)
        assertEquals(listOf("odmain-2"), feeds.mine().map { it.uid })
        assertFailsWith<IllegalArgumentException> { changed.copy(uid = "bad uid") }
        assertFailsWith<IllegalArgumentException> { changed.copy(by = "bad uid") }
        assertFailsWith<IllegalArgumentException> { changed.copy(title = "T\u202E72") }
        assertFailsWith<IllegalArgumentException> { changed.copy(feed = "A|B") }
    }

    @Test
    fun `caps keep removed and read rows least, and the newest notices`() {
        repeat(FeedInbox.MAX_ROWS) { feeds.seen(copy("odmain-$it"), null, tagged = true, catchUp = false, now = t0 + it) }
        feeds.markRead(listOf("odmain-5"))
        feeds.removed("odmain-9", t0)
        feeds.seen(copy("odmain-new"), null, tagged = true, catchUp = false, now = t0 + 999)
        feeds.seen(copy("odmain-new2"), null, tagged = true, catchUp = false, now = t0 + 999)
        val keys = feeds.rows(emptySet()).map { it.key }
        assertEquals(FeedInbox.MAX_ROWS, keys.size)
        assertTrue("odmain-9" !in keys && "odmain-5" !in keys && "odmain-0" in keys)
        repeat(FeedInbox.MAX_MINE + 1) { feeds.note(MineNotice(MineKind.CHANGED, "odmain-$it", null, null, null, at = t0 + it)) }
        assertEquals(FeedInbox.MAX_MINE, feeds.mine().size)
        assertTrue(feeds.mine().none { it.uid == "odmain-0" })
        repeat(FeedInbox.MAX_PENDING + 1) { feeds.seen(copy("odmain-p$it"), null, tagged = false, catchUp = false, now = t0) }
        assertEquals(Change.IGNORED, feeds.tagged("odmain-p0", t0), "the oldest waiting copy is forgotten")
        assertEquals(Change.RAISED, feeds.tagged("odmain-p64", t0))
    }
}
