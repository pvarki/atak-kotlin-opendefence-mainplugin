package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.item.Remarks
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.Status
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FeedInboxTest {
    private val feeds = FeedInbox()
    private val t0 = 1_800_000_000_000L
    private val day = 24 * 60 * 60_000L

    private fun copy(
        uid: String = "odmain-1",
        lat: Double = 60.0,
        identity: Identity? = Identity.FRIEND,
        status: Status = Status.PRESENT,
        cotType: String = "a-f-G",
    ) = Sighting(uid, identity, cotType = cotType, points = listOf(Point(lat, 25.0)), observedAt = t0, receivedAt = t0, status = status)

    // The tick at [now], with every uid still a mark on the map unless not [marks], and [inFeeds] in a feed by its label.
    private fun tick(
        now: Long,
        marks: Boolean = true,
        inFeeds: Set<String> = emptySet(),
    ) = feeds.tick(now, { marks }, { it in inFeeds })

    // The catch-up copies settled at [now]: [own] says for each uid whether every add of it in my feeds' history names this
    // device, absent where none is read; every uid still a mark on the map unless not [marks].
    private fun settle(
        now: Long,
        own: Map<String, Boolean> = emptyMap(),
        marks: Boolean = true,
    ) = feeds.settle(now, { marks }, own)

    private fun catchUp(
        uid: String = "odmain-1",
        now: Long = t0,
        lat: Double = 60.0,
    ) = feeds.seen(copy(uid, lat = lat), null, tagged = false, catchUp = true, now = now)

    @Test
    fun `a tagged item is a new unread row, and a copy before its notice waits for it`() {
        assertEquals(Change.RAISED, feeds.seen(copy(), "2 BMP", tagged = true, catchUp = false, now = t0))
        assertEquals(listOf("odmain-1"), feeds.rows(emptySet()).map { it.key })
        assertEquals(FeedEdit.ADDED, feeds.rows(emptySet()).single().edit)
        assertEquals(Level.FEED, feeds.alert("odmain-1", Change.RAISED, t0, day))
        assertEquals(Change.IGNORED, feeds.seen(copy("odmain-2"), null, tagged = false, catchUp = false, now = t0))
        assertEquals(1, feeds.rows(emptySet()).size, "not from a feed, as far as known")
        assertEquals(Change.IGNORED, feeds.seen(copy("odmain-2"), null, tagged = false, catchUp = false, now = t0 + 10_000), "sent again")
        assertEquals(Change.RAISED, feeds.tagged("odmain-2", t0 + FeedInbox.PENDING_MS - 1))
        assertNull(feeds.alert("odmain-2", Change.RAISED, t0 + FeedInbox.PENDING_MS - 1, day, bandAlert = t0), "it waited from t0")
        assertEquals(listOf("odmain-2", "odmain-1"), feeds.rows(emptySet()).map { it.key }, "newest first")
        assertEquals(Change.IGNORED, feeds.tagged("odmain-2", t0), "no longer waiting")
        feeds.seen(copy("odmain-3"), null, tagged = false, catchUp = false, now = t0)
        assertEquals(Change.RAISED, feeds.tagged("odmain-3", t0 + FeedInbox.PENDING_MS), "late, but before the tick ended its wait")
        feeds.seen(copy("odmain-4"), null, tagged = false, catchUp = false, now = t0)
        tick(t0 + FeedInbox.PENDING_MS, marks = false)
        assertEquals(Change.IGNORED, feeds.tagged("odmain-4", t0 + 1), "no longer a mark on the map: forgotten")
        assertEquals(Change.IGNORED, feeds.seen(copy("bad uid"), null, tagged = true, catchUp = false, now = t0))
        assertEquals(Change.IGNORED, feeds.seen(copy(lat = 91.0), null, tagged = true, catchUp = false, now = t0))
    }

    @Test
    fun `only a material edit brings a row back unread, whatever its time`() {
        feeds.seen(copy(), "text", tagged = true, catchUp = false, now = t0)
        feeds.markRead(listOf("odmain-1"))
        assertEquals(Change.SILENT, feeds.seen(copy(lat = 60.0003), "text", tagged = false, catchUp = false, now = t0 + 1), "33 m")
        assertFalse(feeds.rows(emptySet()).single().unread)
        assertEquals(Change.ESCALATED, feeds.seen(copy(lat = 60.0006), "text", tagged = false, catchUp = false, now = t0 + 2))
        val row = feeds.rows(emptySet()).single()
        assertEquals(FeedEdit.CHANGED, row.edit)
        assertTrue(row.unread)
        assertEquals(t0 + 2, row.since)
        feeds.markRead(listOf("odmain-1"))
        assertEquals(
            Change.SILENT,
            feeds.seen(copy(lat = 60.0006), "other text", tagged = false, catchUp = false, now = t0 + 3),
            "a description",
        )
        val counted = copy(lat = 60.0006).copy(count = 2)
        assertEquals(Change.ESCALATED, feeds.seen(counted, "other text", tagged = false, catchUp = false, now = t0 + 4))
        val base = copy(lat = 60.0006)
        listOf(
            copy(lat = 60.0006, cotType = "a-f-G-U") to "another type",
            base.copy(sidc = "10031000001211000000") to "another code",
            copy(lat = 60.0006, identity = Identity.HOSTILE) to "another identity",
            copy(lat = 60.0006, status = Status.DESTROYED) to "another state",
            base.copy(count = 3) to "another count",
            base.copy(count = 3, observedAt = t0 - day) to "another count, an older time",
        ).forEach { (s, why) -> assertTrue(FeedInbox.material(base, s), why) }
        assertFalse(
            FeedInbox.material(base, base.copy(title = "renamed", observedAt = t0 + day, receivedAt = t0 + day)),
            "a name and a time",
        )
    }

    @Test
    fun `an observation already stale when it comes lists unread, and never alerts`() {
        val hostile = copy(identity = Identity.HOSTILE, cotType = "a-h-G")
        assertEquals(Change.RAISED, feeds.seen(hostile, null, tagged = true, catchUp = false, now = t0 + day))
        assertTrue(feeds.rows(emptySet()).single().unread)
        assertNull(feeds.alert("odmain-1", Change.RAISED, t0 + day, day), "stale: listed only")
        assertEquals(Level.FEED, feeds.alert("odmain-1", Change.RAISED, t0 + day - 1, day), "ageing still alerts")
        val moved = copy(lat = 61.0, identity = Identity.HOSTILE, cotType = "a-h-G")
        assertEquals(Change.ESCALATED, feeds.seen(moved, null, tagged = false, catchUp = false, now = t0 + day + 1))
        assertNull(feeds.alert("odmain-1", Change.ESCALATED, t0 + day + 1, day), "nor when it changes")
        feeds.seen(copy("odmain-3"), null, tagged = true, catchUp = false, now = t0 + day)
        assertEquals(Level.FEED, feeds.alert("odmain-3", Change.RAISED, t0 + day, day), "a friendly mark never ages")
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
        assertEquals(Change.SILENT, feeds.seen(copy(), last, tagged = false, catchUp = false, now = t0 + 2), "a new description stays read")
        assertEquals("${long.dropLast(1)}y", feeds.rows(emptySet()).single().remarks, "and shows")
    }

    @Test
    fun `catch-up folds into one quiet line until a live change`() {
        val folded = t0 + FeedInbox.CATCH_UP_MS
        assertFalse(feeds.foldUnseen)
        assertEquals(Change.IGNORED, catchUp())
        assertEquals(mapOf("odmain-1" to Change.SILENT), settle(folded))
        assertEquals(emptyList(), feeds.rows(emptySet()))
        assertEquals(listOf("odmain-1"), feeds.caughtUp().map { it.key })
        assertFalse(feeds.caughtUp().single().unread)
        assertNull(feeds.alert("odmain-1", Change.SILENT, t0, day))
        assertTrue(feeds.foldUnseen, "the fold holds it unseen")
        assertTrue(feeds.foldOpened())
        assertFalse(feeds.foldOpened(), "seen")
        assertEquals(Change.SILENT, feeds.seen(copy(lat = 60.0), null, tagged = false, catchUp = true, now = folded + 1))
        assertFalse(feeds.foldUnseen, "the same again is nothing new")
        assertEquals(Change.SILENT, feeds.seen(copy(lat = 61.0), null, tagged = false, catchUp = true, now = folded + 1))
        assertEquals(1, feeds.caughtUp().size, "still caught up")
        assertTrue(feeds.foldUnseen, "changed in a later catch-up: unseen again")
        assertEquals(Change.ESCALATED, feeds.seen(copy(lat = 62.0), null, tagged = true, catchUp = false, now = folded + 2))
        assertEquals(emptyList(), feeds.caughtUp())
        assertFalse(feeds.foldUnseen, "an empty fold holds nothing unseen")
        assertTrue(feeds.rows(emptySet()).single().unread)
    }

    @Test
    fun `a catch-up copy waits for the history, with no row and no key, but held, until settled`() {
        val log = SeenLog()
        log.arrived(SeenKind.NEW, "odmain-1", "a-f-G", null, null, unread = true, now = t0)
        val back = FeedInbox(log)
        assertEquals(Change.IGNORED, back.seen(copy(), null, tagged = false, catchUp = true, now = t0))
        assertEquals(emptyList(), back.rows(emptySet()))
        assertEquals(emptyList(), back.caughtUp())
        assertEquals(emptySet(), back.keys(), "the event thread's filter does not know it yet")
        assertNull(back["odmain-1"])
        assertTrue("odmain-1" in back)
        assertEquals(setOf("odmain-1"), back.waiting())
        assertFalse(back.foldUnseen, "nothing folded yet")
        assertEquals(Change.IGNORED, back.restored(copy(), null), "the seen log's entry never makes it a row beside its wait")
        assertEquals(emptyList(), back.rows(emptySet()))
        assertEquals(1, log.entries.size, "nothing written")
        assertEquals(emptySet(), FeedInbox(log).waiting(), "a restart loses what waited, as it loses rows")
    }

    @Test
    fun `a copy this device alone added is dropped, whether the wait is over or not`() {
        val own = mapOf("odmain-1" to true, "odmain-2" to true, "odmain-3" to false)
        listOf("odmain-1", "odmain-2", "odmain-3").forEach { catchUp(it) }
        assertEquals(mapOf("odmain-3" to Change.SILENT), settle(t0 + 1, own))
        assertEquals(emptySet(), feeds.waiting(), "dropped, whether or not any row was made")
        catchUp("odmain-4")
        assertEquals(emptyMap(), settle(t0 + FeedInbox.CATCH_UP_MS + 5, mapOf("odmain-4" to true)), "after the wait, too")
        assertEquals(listOf("odmain-3"), feeds.caughtUp().map { it.key })
        assertEquals(3, feeds.ownLeftOut)
        assertEquals(0, feeds.waitedOut)
        assertFalse("odmain-1" in feeds)
    }

    @Test
    fun `a copy with an add by another device or by none in the history folds, though this device added it too`() {
        // true: every add names this device; false: another's, or none's, is among them, whichever came first.
        catchUp("own-and-other")
        catchUp("own-and-nameless")
        catchUp("own-only")
        val own = mapOf("own-and-other" to false, "own-and-nameless" to false, "own-only" to true)
        assertEquals(setOf("own-and-other", "own-and-nameless"), settle(t0 + 1, own).keys)
        assertEquals(setOf("own-and-other", "own-and-nameless"), feeds.caughtUp().map { it.key }.toSet())
        assertEquals(emptySet(), feeds.waiting())
        assertEquals(1, feeds.ownLeftOut)
        assertEquals(0, feeds.waitedOut, "the history held an add of each")
    }

    @Test
    fun `a copy another device added is a read caught-up row at the time it came, with the fold's unit`() {
        catchUp(now = t0)
        assertEquals(mapOf("odmain-1" to Change.SILENT), settle(t0 + 5_000, mapOf("odmain-1" to false)))
        val row = feeds.caughtUp().single()
        assertTrue(row.caughtUp && !row.unread && !row.direct)
        assertEquals(FeedEdit.ADDED, row.edit)
        assertEquals(t0, row.since, "when it came")
        assertNull(feeds.alert("odmain-1", Change.SILENT, t0 + 5_000, day))
        assertTrue(feeds.foldUnseen)
        assertEquals(setOf("odmain-1"), feeds.keys())
        assertEquals(emptySet(), feeds.waiting())
        assertEquals(0, feeds.waitedOut, "the history held an add")
        assertEquals(emptyMap(), settle(t0 + 6_000), "nothing left to settle")
    }

    @Test
    fun `with no add read, a copy waits out its time, then folds`() {
        val wait = FeedInbox.CATCH_UP_MS
        assertEquals(3 * 60_000L, wait)
        listOf("odmain-1", "odmain-2", "odmain-3").forEach { catchUp(it) }
        val own = mapOf("odmain-2" to false, "odmain-3" to true)
        assertEquals(setOf("odmain-2"), settle(t0 + wait - 1, own).keys, "an add by another folds at once")
        assertEquals(setOf("odmain-1"), feeds.waiting(), "no add of it is read")
        assertEquals(mapOf("odmain-1" to Change.SILENT), settle(t0 + wait, own))
        assertEquals(1, feeds.waitedOut, "folded for want of an add")
        assertEquals(1, feeds.ownLeftOut)
        assertEquals(listOf(t0, t0), feeds.caughtUp().map { it.since })
        catchUp("odmain-5", now = t0 + wait)
        assertEquals(setOf("odmain-5"), settle(t0 + wait - 1).keys, "a clock set back ends the wait")
        assertEquals(2, feeds.waitedOut)
    }

    @Test
    fun `a copy of an item that has a row is applied at once, whoever added it`() {
        feeds.seen(copy(), null, tagged = true, catchUp = false, now = t0)
        assertEquals(Change.SILENT, catchUp(now = t0 + 1, lat = 60.0003), "a live row")
        feeds.removed("odmain-1", t0 + 2)
        assertEquals(Change.SILENT, catchUp(now = t0 + 3), "greyed: back as it was")
        assertEquals(FeedEdit.ADDED, feeds["odmain-1"]?.edit)
        feeds.seen(copy("odmain-2"), null, tagged = false, catchUp = false, now = t0)
        tick(t0 + FeedInbox.PENDING_MS)
        assertEquals(Change.SILENT, catchUp("odmain-2", now = t0 + FeedInbox.PENDING_MS + 1), "a direct row moves to its feed")
        assertEquals(emptySet(), feeds.waiting())
    }

    @Test
    fun `a newer catch-up copy replaces the waiting one and keeps its start, and a live one that changed nothing does too`() {
        assertEquals(Change.IGNORED, catchUp(now = t0, lat = 60.0))
        assertEquals(Change.IGNORED, catchUp(now = t0 + 10_000, lat = 61.0))
        assertEquals(Change.IGNORED, feeds.seen(copy(lat = 61.0003), "text", tagged = false, catchUp = false, now = t0 + 20_000))
        assertEquals(
            Change.IGNORED,
            feeds.seen(copy(lat = 61.0003), "text", tagged = true, catchUp = false, now = t0 + 25_000),
            "a notice's",
        )
        assertEquals(emptyMap(), settle(t0 + FeedInbox.CATCH_UP_MS - 1))
        assertEquals(setOf("odmain-1"), feeds.waiting(), "not pending, and not a row")
        assertEquals(mapOf("odmain-1" to Change.SILENT), settle(t0 + FeedInbox.CATCH_UP_MS))
        val row = feeds.caughtUp().single()
        assertEquals(
            61.0003,
            row.sighting.points
                .first()
                .lat,
            "the newest copy",
        )
        assertEquals("text", row.remarks)
        assertEquals(t0, row.since, "the first came at t0")
    }

    @Test
    fun `a live copy that changed materially makes the live row it would beside a row, and alerts`() {
        catchUp(now = t0, lat = 60.0)
        assertEquals(Change.ESCALATED, feeds.seen(copy(lat = 60.0006), null, tagged = false, catchUp = false, now = t0 + 1))
        assertEquals(emptySet(), feeds.waiting())
        val row = feeds.rows(emptySet()).single()
        assertTrue(row.unread && !row.caughtUp && !row.direct)
        assertEquals(FeedEdit.CHANGED, row.edit)
        assertEquals(t0 + 1, row.since)
        assertEquals(Level.FEED, feeds.alert("odmain-1", Change.ESCALATED, t0 + 1, day))
        assertFalse(feeds.foldUnseen)
        assertEquals(emptyMap(), settle(t0 + FeedInbox.CATCH_UP_MS, mapOf("odmain-1" to false)), "nothing waits any more")
        catchUp("odmain-2", lat = 60.0)
        assertEquals(Change.IGNORED, catchUp("odmain-2", lat = 61.0, now = t0 + 1), "a later catch-up is no live change")
        assertEquals(setOf("odmain-2"), feeds.waiting())
    }

    @Test
    fun `a notice for a copy waiting for the history is nothing, and counts no orphan`() {
        catchUp()
        assertEquals(Change.IGNORED, feeds.tagged("odmain-1", t0 + 1))
        tick(t0 + 2 * FeedInbox.PENDING_MS)
        assertEquals(0, feeds.orphans)
        assertEquals(setOf("odmain-1"), feeds.waiting())
        assertEquals(Change.IGNORED, catchUp(now = t0 + 3), "the copy after the notice waits as before")
    }

    @Test
    fun `a removal drops a waiting copy, and an item no longer a mark at settle makes no row`() {
        catchUp("odmain-1")
        catchUp("odmain-2")
        assertEquals(Change.IGNORED, feeds.removed("odmain-1", t0 + 1))
        assertFalse("odmain-1" in feeds)
        assertEquals(emptyMap(), settle(t0 + 2, mapOf("odmain-2" to false), marks = false))
        assertEquals(emptySet(), feeds.waiting())
        assertEquals(emptyList(), feeds.caughtUp())
        catchUp("odmain-3")
        assertEquals(emptyMap(), settle(t0 + FeedInbox.CATCH_UP_MS, marks = false))
        assertEquals(0, feeds.waitedOut, "no row, nothing folded")
    }

    @Test
    fun `at most 200 copies wait, and one more folds the oldest at once, counted`() {
        repeat(FeedInbox.MAX_ROWS) { assertEquals(Change.IGNORED, catchUp("odmain-$it", now = t0 + it)) }
        assertEquals(emptyList(), feeds.caughtUp())
        assertEquals(Change.SILENT, catchUp("odmain-over", now = t0 + 999), "something folded")
        assertEquals(listOf("odmain-0"), feeds.caughtUp().map { it.key })
        assertEquals(t0, feeds.caughtUp().single().since)
        assertTrue(feeds.foldUnseen)
        assertEquals(FeedInbox.MAX_ROWS, feeds.waiting().size)
        assertTrue("odmain-over" in feeds.waiting() && "odmain-0" !in feeds.waiting())
        assertEquals(1, feeds.waitedOut)
        assertEquals(Change.IGNORED, catchUp("odmain-1", now = t0 + 1000), "a copy already waiting is no more")
    }

    @Test
    fun `the cap folds the oldest waiting copy only while it is still a mark on the map`() {
        repeat(FeedInbox.MAX_ROWS) { catchUp("odmain-$it", now = t0 + it) }
        val over = copy("odmain-over")
        val left = { uid: String -> uid != "odmain-0" }
        assertEquals(Change.IGNORED, feeds.seen(over, null, tagged = false, catchUp = true, now = t0 + 999, isMark = left), "no row")
        assertEquals(emptyList(), feeds.caughtUp())
        assertFalse("odmain-0" in feeds, "dropped, not folded")
        assertEquals(FeedInbox.MAX_ROWS, feeds.waiting().size)
        assertEquals(0, feeds.waitedOut, "nothing folded")
        assertFalse(feeds.foldUnseen)
        val next = copy("odmain-next")
        assertEquals(Change.SILENT, feeds.seen(next, null, tagged = false, catchUp = true, now = t0 + 1000, isMark = left), "a mark")
        assertEquals(listOf("odmain-1"), feeds.caughtUp().map { it.key })
        assertEquals(1, feeds.waitedOut)
    }

    @Test
    fun `a notice about an item with no row, copied or caught up, waits for the history as a catch-up does`() {
        assertEquals(Change.IGNORED, feeds.seen(copy(), null, tagged = true, catchUp = true, now = t0))
        assertEquals(setOf("odmain-1"), feeds.waiting())
        assertEquals(emptyList(), feeds.rows(emptySet()))
        assertEquals(emptyList(), feeds.caughtUp())
        assertEquals(0, feeds.orphans)
        assertEquals(mapOf("odmain-1" to Change.SILENT), settle(t0 + 1, mapOf("odmain-1" to false)))
        val row = feeds.caughtUp().single()
        assertTrue(row.caughtUp && !row.unread && !row.direct)
        assertEquals(t0, row.since)
        assertEquals(emptyList(), feeds.rows(emptySet()))
        assertEquals(Change.IGNORED, feeds.seen(copy("odmain-2"), null, tagged = true, catchUp = true, now = t0))
        assertEquals(emptyMap(), settle(t0 + 1, mapOf("odmain-2" to true)), "this device's own: no row")
        assertEquals(1, feeds.ownLeftOut)
        assertFalse("odmain-2" in feeds)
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
        assertNull(feeds.alert("odmain-1", Change.RAISED, t0, day))
        tick(t0 + FeedInbox.KEEP_GONE_MS)
        assertEquals(1, feeds.rows(setOf("odmain-2")).size)
        tick(t0 + 1 + FeedInbox.KEEP_GONE_MS)
        assertEquals(listOf("odmain-2"), feeds.rows(emptySet()).map { it.key })
        assertEquals(Change.IGNORED, feeds.seen(copy(), null, tagged = false, catchUp = false, now = t0), "back, untagged")
        assertEquals(Change.IGNORED, feeds.removed("odmain-1", t0), "a waiting copy goes")
        assertEquals(Change.IGNORED, feeds.tagged("odmain-1", t0))
    }

    @Test
    fun `a rename here refreshes a live row quietly`() {
        feeds.seen(copy(), null, tagged = true, catchUp = false, now = t0)
        val before = assertNotNull(feeds["odmain-1"])
        val renamed = copy().copy(title = "renamed", sidc = "10061000001211000000")
        assertEquals(Change.SILENT, feeds.local(renamed))
        val row = assertNotNull(feeds["odmain-1"])
        assertEquals("renamed", row.sighting.title)
        assertEquals("10061000001211000000", row.sighting.sidc)
        assertEquals(before.unread to before.since, row.unread to row.since, "read or unread as it was")
        assertEquals(before.baseline, row.baseline, "measured against what came")
        assertEquals(Change.IGNORED, feeds.local(renamed), "nothing new")
        feeds.markRead(listOf("odmain-1"))
        assertEquals(Change.SILENT, feeds.local(renamed.copy(title = "again")))
        assertFalse(assertNotNull(feeds["odmain-1"]).unread, "read stays read")
        feeds.removed("odmain-1", t0 + 1)
        assertEquals(Change.IGNORED, feeds.local(renamed.copy(title = "after")), "a removed row is not live")
        assertEquals(Change.IGNORED, feeds.local(copy("odmain-9")), "an unknown uid")
    }

    @Test
    fun `back after its removal, a row is new again only when it changed materially`() {
        listOf("odmain-1", "odmain-2").forEach { feeds.seen(copy(it), null, tagged = true, catchUp = false, now = t0) }
        feeds.markRead(listOf("odmain-2"))
        listOf("odmain-1", "odmain-2").forEach { feeds.removed(it, t0 + 1) }
        assertEquals(Change.SILENT, feeds.seen(copy(), null, tagged = false, catchUp = false, now = t0 + 2), "unchanged: no alert")
        assertEquals(Change.SILENT, feeds.seen(copy("odmain-2", lat = 60.0003), null, tagged = false, catchUp = false, now = t0 + 2))
        val back = feeds.rows(emptySet())
        assertEquals(listOf("odmain-1", "odmain-2"), back.map { it.key }.sorted())
        assertTrue(back.all { it.edit == FeedEdit.ADDED && it.since == t0 && it.goneAt == null }, "as it was")
        assertEquals(listOf(true, false), back.sortedBy { it.key }.map { it.unread }, "read or not")
        feeds.removed("odmain-2", t0 + 3)
        val moved = copy("odmain-2", lat = 60.0006)
        assertEquals(Change.ESCALATED, feeds.seen(moved, null, tagged = false, catchUp = false, now = t0 + 4), "66 m from its baseline")
        assertEquals(FeedEdit.CHANGED to true, feeds["odmain-2"]?.let { it.edit to it.unread })
        assertEquals(Level.FEED, feeds.alert("odmain-2", Change.ESCALATED, t0 + 4, day))
        feeds.removed("odmain-1", t0 + 5)
        assertTrue(feeds.markRead(listOf("odmain-1")), "its card, opened while it was gone")
        feeds.seen(copy(), null, tagged = false, catchUp = false, now = t0 + 6)
        assertFalse(feeds["odmain-1"]?.unread ?: true, "read stays read")
    }

    @Test
    fun `a direct row back unchanged after its removal is in the seen log again, as it was`() {
        feeds.seen(copy(), null, tagged = false, catchUp = false, now = t0)
        tick(t0 + FeedInbox.PENDING_MS)
        feeds.removed("odmain-1", t0 + FeedInbox.PENDING_MS + 1)
        assertEquals(Change.SILENT, feeds.seen(copy(), null, tagged = false, catchUp = false, now = t0 + FeedInbox.PENDING_MS + 2))
        assertTrue(feeds["odmain-1"]?.let { it.direct && it.unread } == true)
        val log = feeds.seen.entries
        assertEquals(listOf(SeenKind.NEW, SeenKind.REMOVED, SeenKind.NEW), log.map { it.kind })
        assertFalse(log.last().read, "unread as its row")
        val restart = FeedInbox(feeds.seen)
        assertEquals(Change.SILENT, restart.restored(copy(), null), "a restart brings it back quietly")
    }

    @Test
    fun `a copy no notice names in 30 s came directly, and a later notice moves it to its feed`() {
        val facts = AuthorFacts(point = true, parentUid = "ANDROID-b", parentCallsign = "BRAVO-1")
        assertEquals(Change.IGNORED, feeds.seen(copy(), null, tagged = false, catchUp = false, now = t0, facts = facts))
        feeds.seen(copy(lat = 60.1), null, tagged = false, catchUp = false, now = t0 + 10_000)
        assertEquals(emptyMap(), tick(t0 + FeedInbox.PENDING_MS - 1), "a copy again waits no longer")
        assertEquals(mapOf("odmain-1" to Change.RAISED), tick(t0 + FeedInbox.PENDING_MS), "the wait ran out")
        val row = feeds.rows(emptySet()).single()
        assertTrue(row.direct && row.unread)
        assertEquals(t0 + 10_000, row.since, "when its last copy came")
        assertEquals(Author(Author.How.BY, Who("BRAVO-1")), row.author)
        assertEquals(Level.FEED, feeds.alert("odmain-1", Change.RAISED, t0, day), "after its wait, as Direct is set")
        val end = t0 + FeedInbox.PENDING_MS
        assertNull(feeds.alert("odmain-1", Change.RAISED, end, day, bandAlert = t0), "a band alerted for its first copy")
        val added = t0 - FeedInbox.IMPORT_LAG_MS
        assertNull(feeds.alert("odmain-1", Change.RAISED, end, day, bandAlert = added), "as ATAK added it, before importing it")
        assertEquals(Level.FEED, feeds.alert("odmain-1", Change.RAISED, end, day, bandAlert = added - 1), "for an earlier change")
        assertEquals(Level.FEED, feeds.alert("odmain-1", Change.RAISED, end, day, bandAlert = end + 1), "the clock went back")
        assertEquals(row, feeds["odmain-1"])
        assertNull(feeds["odmain-2"])
        assertEquals(Change.SILENT, feeds.tagged("odmain-1", t0 + 40_000))
        val moved = feeds.rows(emptySet()).single()
        assertFalse(moved.direct)
        assertEquals(Author(Author.How.PUBLISHED_BY, Who("BRAVO-1")), moved.author, "a feed point by who published it")
        assertEquals(Level.FEED, feeds.alert("odmain-1", Change.ESCALATED, t0, day))
        assertEquals(Change.IGNORED, feeds.tagged("odmain-1", t0 + 41_000), "already in its feed")
        assertEquals(Author(Author.How.NONE), FeedItem(copy(), null, FeedEdit.ADDED, true, t0, false).author, "nothing known")
    }

    @Test
    fun `a copy its map label puts in a feed is that feed's, after its wait or later`() {
        listOf("odmain-1", "odmain-2").forEach { feeds.seen(copy(it), null, tagged = false, catchUp = false, now = t0) }
        val made = tick(t0 + FeedInbox.PENDING_MS, inFeeds = setOf("odmain-1"))
        assertEquals(mapOf("odmain-1" to Change.RAISED, "odmain-2" to Change.RAISED), made)
        assertEquals(listOf(false, true), feeds.rows(emptySet()).sortedBy { it.key }.map { it.direct })
        assertEquals(listOf("odmain-2"), feeds.seen.entries.map { it.uid }, "only what came directly")
        tick(t0 + FeedInbox.PENDING_MS + 1, inFeeds = setOf("odmain-1", "odmain-2"))
        assertTrue(feeds.rows(emptySet()).none { it.direct }, "its label names a feed now")
        assertEquals(emptyList(), feeds.seen.entries, "the feed's history is the server's")
    }

    @Test
    fun `a direct row moves to its feed when a notice tags its copy, or Data Sync catches it up`() {
        listOf("odmain-1", "odmain-2").forEach { feeds.seen(copy(it), null, tagged = false, catchUp = false, now = t0) }
        tick(t0 + FeedInbox.PENDING_MS)
        assertEquals(2, feeds.seen.entries.size)
        assertEquals(Change.SILENT, feeds.seen(copy("odmain-1"), null, tagged = true, catchUp = false, now = t0 + 40_000))
        assertEquals(Change.SILENT, feeds.seen(copy("odmain-2", lat = 61.0), null, tagged = false, catchUp = true, now = t0 + 40_000))
        assertTrue(feeds.rows(emptySet()).none { it.direct })
        assertEquals(emptyList(), feeds.seen.entries, "no longer direct: not in the seen log")
    }

    @Test
    fun `after a start, a direct row comes back as the seen log left it, quietly, once its copy is found`() {
        val log = SeenLog()
        log.arrived(SeenKind.NEW, "odmain-1", "a-f-G", "KOIVU", "BRAVO-1", unread = true, now = t0)
        log.arrived(SeenKind.NEW, "odmain-2", "a-f-G", null, null, unread = false, now = t0)
        log.arrived(SeenKind.CHANGED, "odmain-2", "a-f-G", null, null, unread = false, now = t0 + 1)
        log.arrived(SeenKind.NEW, "odmain-3", "a-f-G", null, null, unread = true, now = t0 + 2)
        log.arrived(SeenKind.REMOVED, "odmain-3", null, null, null, unread = false, now = t0 + 3)
        val back = FeedInbox(log)
        val facts = AuthorFacts(point = true, parentUid = "ANDROID-b", contacts = mapOf("ANDROID-b" to "BRAVO-1"))
        assertEquals(Change.SILENT, back.restored(copy("odmain-1"), "181423OCT26\nBMP", facts))
        assertEquals(Change.SILENT, back.restored(copy("odmain-2"), null))
        assertEquals(Change.IGNORED, back.restored(copy("odmain-3"), null), "its newest entry is its removal")
        assertEquals(Change.IGNORED, back.restored(copy("odmain-4"), null), "never in the log")
        assertEquals(Change.IGNORED, back.restored(copy("odmain-1", lat = 61.0), null), "a row holds it")
        val rows = back.rows(emptySet())
        assertEquals(listOf("odmain-2" to FeedEdit.CHANGED, "odmain-1" to FeedEdit.ADDED), rows.map { it.key to it.edit })
        assertEquals(listOf(false, true), rows.map { it.unread }, "read as the log says")
        assertEquals(listOf(t0 + 1, t0), rows.map { it.since })
        assertTrue(rows.all { it.direct })
        assertEquals("BMP", rows.last().remarks)
        assertEquals(Author(Author.How.BY, Who("BRAVO-1")), rows.last().author)
        assertNull(back.alert("odmain-1", Change.SILENT, t0, day), "it came before ODMain started")
        assertEquals(5, log.entries.size, "the log is not written to")
        back.markRead(listOf("odmain-1"))
        assertTrue(log.entries.all { it.read }, "row and log read alike")
    }

    @Test
    fun `a copy that comes before the map is read again is measured against its row back from the log`() {
        val log = SeenLog()
        log.arrived(SeenKind.NEW, "odmain-1", "a-f-G", null, null, unread = false, now = t0)
        val back = FeedInbox(log)
        assertEquals(Change.SILENT, back.restored(copy("odmain-1"), null))
        assertEquals(Change.SILENT, back.seen(copy("odmain-1"), null, tagged = false, catchUp = false, now = t0 + 10))
        assertEquals(listOf(false), back.rows(emptySet()).map { it.unread }, "read, as before the restart")
        assertEquals(1, log.entries.size, "nothing new")
        assertEquals(Change.ESCALATED, back.seen(copy("odmain-1", lat = 61.0), null, tagged = false, catchUp = false, now = t0 + 20))
        assertEquals(listOf(SeenKind.NEW, SeenKind.CHANGED), log.entries.map { it.kind }, "moved since: changed")
    }

    @Test
    fun `a copy waiting for its notice, or a bad one, is not taken back from the seen log`() {
        val log = SeenLog()
        log.arrived(SeenKind.NEW, "odmain-1", "a-f-G", null, null, unread = true, now = t0)
        val back = FeedInbox(log)
        assertEquals(Change.IGNORED, back.restored(copy("odmain-1", lat = 91.0), null))
        assertEquals(Change.IGNORED, back.seen(copy("odmain-1"), null, tagged = false, catchUp = false, now = t0 + 10))
        assertEquals(Change.IGNORED, back.restored(copy("odmain-1"), null), "it came again: new once its wait is over")
        assertEquals(emptyList(), back.rows(emptySet()))
    }

    @Test
    fun `after a start, an unread feed row comes back unread at its time, quietly, once its copy is found`() {
        val unread = UnreadSet("srv").apply { add("odmain-1", t0 + 30_000) }
        val back = FeedInbox(SeenLog(), unread)
        assertEquals(Change.IGNORED, back.restored(copy("odmain-2"), null), "not in the set")
        assertEquals(Change.IGNORED, back.restored(copy("odmain-1", lat = 91.0), null), "a bad shape")
        assertEquals(Change.SILENT, back.restored(copy("odmain-1"), "181423OCT26\nBMP"))
        val row = back.rows(emptySet()).single()
        assertEquals("odmain-1", row.key)
        assertTrue(row.unread)
        assertFalse(row.direct)
        assertFalse(row.caughtUp)
        assertEquals(FeedEdit.ADDED, row.edit)
        assertEquals("BMP", row.remarks)
        assertEquals(t0, row.since, "to the minute")
        assertNull(back.alert("odmain-1", Change.SILENT, t0, day), "it came before ODMain started")
        assertEquals(Change.IGNORED, back.restored(copy("odmain-1"), null), "a row holds it")
        assertNull(unread["odmain-1"], "taken out of the set")
        assertEquals(emptyList(), back.seen.entries, "the seen log is not written to")
    }

    @Test
    fun `a catch-up copy that changed nothing keeps a row back from the unread set unread`() {
        val back = FeedInbox(SeenLog(), UnreadSet("srv").apply { add("odmain-1", t0) })
        assertEquals(Change.SILENT, back.restored(copy(), null))
        assertEquals(Change.SILENT, back.seen(copy(), null, tagged = false, catchUp = true, now = t0 + 1))
        assertTrue(back.rows(emptySet()).single().unread)
        assertEquals(Change.SILENT, back.seen(copy(lat = 61.0), null, tagged = false, catchUp = true, now = t0 + 2))
        val row = back.rows(emptySet()).single()
        assertEquals(FeedEdit.CHANGED, row.edit)
        assertTrue(row.unread, "a material catch-up change leaves it unread too")
        back.markRead(listOf("odmain-1"))
        assertEquals(Change.SILENT, back.seen(copy(lat = 62.0), null, tagged = false, catchUp = true, now = t0 + 3))
        assertFalse(back.rows(emptySet()).single().unread, "a read row stays read")
    }

    @Test
    fun `the unread set holds unread rows from a feed only, and entries not back yet`() {
        val back = UnreadSet("srv")
        back.add("odmain-back", t0)
        back.add("odmain-here", t0 - 60_000)
        back.add("odmain-old", t0 - 120_000)
        val inbox = FeedInbox(SeenLog(), back)
        inbox.seen(copy("odmain-u"), null, tagged = true, catchUp = false, now = t0 + 60_000)
        inbox.seen(copy("odmain-r"), null, tagged = true, catchUp = false, now = t0)
        inbox.markRead(listOf("odmain-r"))
        inbox.seen(copy("odmain-d"), null, tagged = false, catchUp = false, now = t0)
        inbox.tick(t0 + FeedInbox.PENDING_MS, { true }, { false }) // direct: no feed named it
        inbox.seen(copy("odmain-c"), null, tagged = false, catchUp = true, now = t0)
        inbox.settle(t0 + FeedInbox.CATCH_UP_MS, { true }, emptyMap())
        inbox.seen(copy("odmain-here"), null, tagged = true, catchUp = false, now = t0 + 120_000)
        inbox.seen(copy("odmain-old"), null, tagged = true, catchUp = false, now = t0 + 130_000)
        inbox.markRead(listOf("odmain-old"))
        assertEquals(setOf("odmain-d"), inbox.rows(emptySet()).filter { it.direct }.mapTo(HashSet()) { it.key })
        assertEquals(setOf("odmain-c"), inbox.caughtUp().mapTo(HashSet()) { it.key })
        val set = inbox.unread("srv")
        assertEquals("srv", set.server)
        assertEquals(
            setOf("odmain-u", "odmain-back", "odmain-here"),
            set.uids,
            "read, direct and caught up rows are left out, a read one too when its entry was not back yet",
        )
        assertEquals(t0, set["odmain-back"], "an entry with no row yet is kept as it was")
        assertEquals(t0 + 120_000, set["odmain-here"], "one whose row exists follows the row")
        assertEquals(t0 + 60_000, set["odmain-u"])
        assertEquals(emptySet<String>(), inbox.unread("other").uids, "rows that came under one server are not kept for another")
    }

    @Test
    fun `after ODMain is bound to another server, the old server's unread rows are not kept for it`() {
        feeds.seen(copy("odmain-1"), null, tagged = true, catchUp = false, now = t0)
        assertEquals(setOf("odmain-1"), feeds.unread("a").uids)
        assertEquals(emptySet(), feeds.unread("b").uids, "not saved under the new server's name")
        assertEquals(listOf("odmain-1"), feeds.rows(emptySet()).map { it.key }, "it still shows")
        feeds.seen(copy("odmain-2"), null, tagged = true, catchUp = false, now = t0 + 1)
        assertEquals(setOf("odmain-2"), feeds.unread("b").uids, "a row that came after it is the new server's")
    }

    @Test
    fun `the first server bound keeps the rows that came before it`() {
        feeds.seen(copy("odmain-1"), null, tagged = true, catchUp = false, now = t0)
        assertEquals(setOf("odmain-1"), feeds.unread("").uids)
        assertEquals(setOf("odmain-1"), feeds.unread("a").uids, "from none to a server is no switch")
    }

    @Test
    fun `copies waiting when the bound server changed are not kept for the new server once they are rows`() {
        feeds.seen(copy("odmain-p"), null, tagged = false, catchUp = false, now = t0) // waits for its notice
        catchUp("odmain-c") // waits for the history
        assertEquals(emptySet(), feeds.unread("a").uids, "no row yet")
        assertEquals(emptySet(), feeds.unread("b").uids, "bound to another server")
        assertEquals(Change.RAISED, feeds.tagged("odmain-p", t0 + 1))
        val moved = copy("odmain-c", lat = 60.01) // a live material change makes the held catch-up copy a row
        assertEquals(Change.ESCALATED, feeds.seen(moved, null, tagged = false, catchUp = false, now = t0 + 2))
        assertEquals(setOf("odmain-p", "odmain-c"), feeds.rows(emptySet()).mapTo(HashSet()) { it.key }, "both are rows")
        assertEquals(emptySet(), feeds.unread("b").uids, "they came to ODMain under the old server")
        feeds.seen(copy("odmain-n"), null, tagged = true, catchUp = false, now = t0 + 3)
        assertEquals(setOf("odmain-n"), feeds.unread("b").uids, "a row that came after the change is the new server's")
    }

    @Test
    fun `an unread set entry whose mark got a row by a notice is left out once that row goes`() {
        val back = UnreadSet("srv").apply { add("odmain-1", t0) }
        val inbox = FeedInbox(SeenLog(), back)
        assertEquals(Change.RAISED, inbox.seen(copy(), null, tagged = true, catchUp = false, now = t0 + 60_000))
        assertNull(back["odmain-1"], "a row holds its uid")
        inbox.markRead(listOf("odmain-1"))
        assertEquals(emptySet(), inbox.unread("srv").uids, "read")
        assertEquals(Change.REMOVED, inbox.removed("odmain-1", t0 + 120_000))
        inbox.tick(t0 + 120_000 + FeedInbox.KEEP_GONE_MS, { true }, { false })
        assertEquals(emptyList(), inbox.rows(emptySet()), "the row is gone")
        assertEquals(emptySet(), inbox.unread("srv").uids, "and the entry of before the start did not come back")
    }

    @Test
    fun `a seen-log entry wins over the unread set`() {
        val log = SeenLog()
        log.arrived(SeenKind.NEW, "odmain-1", "a-f-G", null, null, unread = false, now = t0)
        log.arrived(SeenKind.NEW, "odmain-2", "a-f-G", null, null, unread = true, now = t0)
        log.arrived(SeenKind.REMOVED, "odmain-2", null, null, null, unread = false, now = t0 + 1)
        val unread = UnreadSet("srv")
        unread.add("odmain-1", t0 + 60_000)
        unread.add("odmain-2", t0 + 60_000)
        val back = FeedInbox(log, unread)
        assertEquals(Change.SILENT, back.restored(copy("odmain-1"), null))
        val row = back.rows(emptySet()).single()
        assertTrue(row.direct)
        assertFalse(row.unread, "read, as the log says")
        assertEquals(t0, row.since)
        assertEquals(Change.IGNORED, back.restored(copy("odmain-2"), null), "its newest log entry is its removal")
    }

    @Test
    fun `a notice needs a real copy, here or within 30 s, and any other is dropped and counted`() {
        assertEquals(Change.IGNORED, feeds.tagged("odmain-1", t0), "no copy yet")
        assertEquals(Change.RAISED, feeds.seen(copy(), null, tagged = false, catchUp = false, now = t0 + FeedInbox.PENDING_MS - 1))
        assertFalse(feeds.rows(emptySet()).single().direct, "its copy came in time: from its feed")
        feeds.tagged("odmain-2", t0)
        assertEquals(Change.IGNORED, feeds.seen(copy("odmain-2"), null, tagged = false, catchUp = false, now = t0 + FeedInbox.PENDING_MS))
        assertEquals(1, feeds.orphans, "its copy came too late: it waits as any other")
        feeds.tagged("odmain-3", t0 + FeedInbox.PENDING_MS)
        tick(t0 + 2 * FeedInbox.PENDING_MS - 1)
        assertEquals(1, feeds.orphans)
        tick(t0 + 2 * FeedInbox.PENDING_MS)
        assertEquals(2, feeds.orphans, "never came")
        assertEquals(listOf("odmain-2", "odmain-1"), feeds.rows(emptySet()).map { it.key })
        assertTrue(feeds.rows(emptySet()).first().direct)
        repeat(FeedInbox.MAX_AWAITED + 1) { feeds.tagged("odmain-a$it", t0 + FeedInbox.PENDING_MS) }
        assertEquals(3, feeds.orphans, "over the cap, the oldest goes")
        assertEquals(Change.IGNORED, feeds.seen(copy("odmain-a0"), null, tagged = false, catchUp = false, now = t0 + FeedInbox.PENDING_MS))
        assertEquals(Change.RAISED, feeds.seen(copy("odmain-a1"), null, tagged = false, catchUp = false, now = t0 + FeedInbox.PENDING_MS))
    }

    @Test
    fun `a notice whose copy is no mark is dropped, and counts no orphan`() {
        feeds.tagged("odmain-ans-1", t0)
        feeds.notMark("odmain-ans-1")
        tick(t0 + FeedInbox.PENDING_MS)
        assertEquals(0, feeds.orphans)
        assertEquals(emptyList(), feeds.rows(emptySet()))
        feeds.tagged("odmain-2", t0 + FeedInbox.PENDING_MS)
        tick(t0 + 2 * FeedInbox.PENDING_MS)
        assertEquals(1, feeds.orphans, "a notice whose copy never came still counts")
    }

    @Test
    fun `what came directly is in the seen log, read as its row is`() {
        val facts = AuthorFacts(point = true, parentUid = "ANDROID-b", contacts = mapOf("ANDROID-b" to "BRAVO-1"))
        val log = feeds.seen
        feeds.seen(copy().copy(title = "181423OCT26-RV KOIVU"), null, tagged = false, catchUp = false, now = t0, facts = facts)
        feeds.seen(copy("odmain-2"), null, tagged = true, catchUp = false, now = t0)
        tick(t0 + FeedInbox.PENDING_MS)
        assertEquals(listOf(SeenEntry(t0, SeenKind.NEW, "odmain-1", "a-f-G", "RV KOIVU", "BRAVO-1", read = false)), log.entries)
        assertTrue(feeds.markRead(listOf("odmain-1")))
        assertFalse(feeds.markRead(listOf("odmain-1")), "read once")
        assertTrue(log.entries.single().read)
        val later = t0 + FeedInbox.PENDING_MS + 1
        assertEquals(Change.ESCALATED, feeds.seen(copy(lat = 61.0), null, tagged = false, catchUp = false, now = later))
        val changed = log.entries.last()
        assertEquals(SeenKind.CHANGED, changed.kind)
        assertFalse(changed.read, "a material edit is unread again in both")
        assertEquals(Change.REMOVED, feeds.removed("odmain-1", later + 1))
        assertEquals(SeenKind.REMOVED, log.entries.last().kind)
        assertTrue(log.entries.all { it.read }, "a removal reads the mark")
        assertEquals(3, log.entries.size, "the feed's row is not kept")
        tick(later + 2 + SeenLog.KEEP_MS)
        assertEquals(emptyList(), log.entries, "7 days")
    }

    @Test
    fun `an Undo of a mark read brings live rows back unread, in the seen log too, and never a removed one`() {
        feeds.seen(copy(), null, tagged = false, catchUp = false, now = t0)
        feeds.seen(copy("odmain-2"), null, tagged = true, catchUp = false, now = t0)
        feeds.seen(copy("odmain-3"), null, tagged = true, catchUp = false, now = t0)
        tick(t0 + FeedInbox.PENDING_MS)
        val keys = listOf("odmain-1", "odmain-2", "odmain-3")
        assertTrue(feeds.markRead(keys))
        feeds.removed("odmain-3", t0 + FeedInbox.PENDING_MS + 1)
        feeds.markUnread(keys + "odmain-unknown")
        assertEquals(listOf(true, true, false), keys.map { feeds[it]?.unread })
        assertFalse(
            feeds.seen.entries
                .single()
                .read,
            "the direct row's entry",
        )
        feeds.markUnread(listOf("odmain-1"))
        assertEquals(1, feeds.seen.entries.size, "already unread: nothing more")
    }

    @Test
    fun `a long author is kept cut in the seen log, never dropped`() {
        val name = "BRAVO-1 RECONNAISSANCE PLATOON"
        val facts = AuthorFacts(point = true, parentUid = "ANDROID-b", contacts = mapOf("ANDROID-b" to name))
        feeds.seen(copy(), null, tagged = false, catchUp = false, now = t0, facts = facts)
        tick(t0 + FeedInbox.PENDING_MS)
        assertEquals(
            "BRAVO-1 RECONNAISSANCE …",
            feeds.seen.entries
                .single()
                .author,
        )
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
        tick(t0 + 1 + FeedInbox.MINE_MS)
        assertEquals(listOf("odmain-2"), feeds.mine().map { it.uid })
        assertFailsWith<IllegalArgumentException> { changed.copy(uid = "bad uid") }
        assertFailsWith<IllegalArgumentException> { changed.copy(by = "bad uid") }
        assertFailsWith<IllegalArgumentException> { changed.copy(title = "T\u202E72") }
        assertFailsWith<IllegalArgumentException> { changed.copy(feed = "A|B") }
    }

    @Test
    fun `a notice is about one mark or more`() {
        val gone = MineNotice(MineKind.FEED_GONE, "odmain-1", null, "OBS", null, at = t0, count = 3)
        assertEquals(3, gone.count)
        assertEquals(1, MineNotice(MineKind.CHANGED, "odmain-1", null, "OBS", null, at = t0).count, "one by default")
        assertFailsWith<IllegalArgumentException> { gone.copy(count = 0) }
        assertFailsWith<IllegalArgumentException> { gone.copy(count = -1) }
    }

    @Test
    fun `it holds every mark a copy came of, waiting, a row, removed or back from the seen log, until it lets go`() {
        assertFalse("odmain-1" in feeds, "a first copy")
        feeds.seen(copy(lat = 91.0), null, tagged = false, catchUp = false, now = t0)
        assertFalse("odmain-1" in feeds, "a copy it refuses")
        feeds.seen(copy(), null, tagged = false, catchUp = false, now = t0)
        assertTrue("odmain-1" in feeds, "waiting for its notice")
        tick(t0 + FeedInbox.PENDING_MS)
        assertTrue("odmain-1" in feeds, "a direct row")
        feeds.removed("odmain-1", t0 + FeedInbox.PENDING_MS)
        assertTrue("odmain-1" in feeds, "greyed")
        tick(t0 + FeedInbox.PENDING_MS + FeedInbox.KEEP_GONE_MS)
        assertFalse("odmain-1" in feeds, "gone")
        feeds.tagged("odmain-2", t0)
        assertFalse("odmain-2" in feeds, "a notice alone is no copy")
        feeds.seen(copy("odmain-3"), null, tagged = false, catchUp = false, now = t0)
        tick(t0 + FeedInbox.PENDING_MS, marks = false)
        assertFalse("odmain-3" in feeds, "a device's position, let go")
        val log = SeenLog()
        log.arrived(SeenKind.NEW, "odmain-4", "a-f-G", null, null, unread = true, now = t0)
        val back = FeedInbox(log)
        back.restored(copy("odmain-4"), null)
        assertTrue("odmain-4" in back, "back from the seen log")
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
        assertEquals(1, feeds.overflowed, "counted")
        assertEquals(Change.IGNORED, feeds.tagged("odmain-p0", t0), "the oldest waiting copy is forgotten")
        assertEquals(Change.RAISED, feeds.tagged("odmain-p64", t0))
    }

    @Test
    fun `an item is fresh for 30 s after ATAK took it in`() {
        assertTrue(FeedInbox.isFresh(1_000, 1_000))
        assertTrue(FeedInbox.isFresh(1_000, 1_000 + FeedInbox.PENDING_MS - 1))
        assertFalse(FeedInbox.isFresh(1_000, 1_000 + FeedInbox.PENDING_MS), "on the map since before")
        assertFalse(FeedInbox.isFresh(1_000, 999), "a clock set back")
        assertFalse(FeedInbox.isFresh(0, 1_800_000_000_000L), "no time taken in")
    }
}
