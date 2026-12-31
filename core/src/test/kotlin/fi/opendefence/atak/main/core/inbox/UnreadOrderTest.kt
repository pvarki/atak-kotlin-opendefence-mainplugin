package fi.opendefence.atak.main.core.inbox

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class UnreadOrderTest : InboxFixture() {
    private val feeds = FeedInbox()
    private val source = "fi.opendefence.atak.example"

    // A row of Received, as `:app` hands it in, changed [ago] milliseconds ago.
    private fun arrived(
        key: String,
        ago: Long,
        unread: Boolean = true,
        edit: FeedEdit = FeedEdit.ADDED,
    ) = ReceivedRow(key, ReceivedKind.FRIENDLY, null, Author(Author.How.NONE), "RECON", false, edit, now - ago, unread)

    private fun forYou(
        uid: String,
        ago: Long,
    ) = feeds.note(MineNotice(MineKind.CHANGED, uid, "OP", "RECON", null, at = now - ago))

    private fun post(
        id: String,
        kind: PostKind,
        ago: Long,
    ) = inbox.post(Post(source, id, kind, "Tehtävä"), now - ago)

    // One of each kind, the close enemy the oldest of all.
    private fun everyKind(): List<ReceivedRow> {
        observe(enemy("bmp", time = now - 30 * minute))
        observe(enemy("near", north = 1_500.0, time = now - 5 * minute))
        post("p1", PostKind.NEEDS, 2 * minute)
        post("p2", PostKind.INFO, 4 * minute)
        forYou("mine-1", 3 * minute)
        return listOf(arrived("odmain-1", minute), arrived("bmp", 0), arrived("odmain-2", 0, unread = false))
    }

    private fun keys(list: List<Unread>) = list.map { it.key }

    // A strip of [tiles], the fold's tile while [fold] and '+[more]', standing for [of], the fold [unseen] as last taken.
    private fun strip(
        tiles: List<Unread>,
        fold: Boolean,
        more: Int,
        of: List<Unread> = tiles,
        unseen: Boolean = fold,
    ) = Strip(tiles, fold, more, keys(of).toSet(), unseen)

    // [n] unread rows of Received, the newest first, and the list as filled with them.
    private fun unread(n: Int) = (1..n).map { Unread.Received(arrived("odmain-$it", it * minute)) }

    private fun filledWith(rows: List<Unread>) = UnreadOrder.filled(inbox, feeds, rows.map { (it as Unread.Received).row })

    private val new = Unread.Received(arrived("odmain-new", 0))

    @Test
    fun `close enemies first, then the newest of every kind, each key once`() {
        val received = everyKind()
        val badged = UnreadOrder.badged(inbox, feeds, received)
        assertEquals(listOf("bmp", "odmain-1", "$source:p1", "mine-1", "near"), keys(badged), "never information or a read row")
        assertTrue(badged[0].close && badged.drop(1).none { it.close })
        assertIs<Unread.Listed>(badged[0])
        assertIs<Unread.Received>(badged[1])
        assertIs<Unread.ForYou>(badged[3])
        assertEquals(BadgeCount.count(inbox, feeds, received), badged.size, "the badge counts what the strip shows")
    }

    @Test
    fun `Next and the pill take every unread item, information too, but not what needs me once read`() {
        val received = everyKind()
        assertEquals(
            listOf("bmp", "odmain-1", "$source:p1", "mine-1", "$source:p2", "near"),
            keys(UnreadOrder.unread(inbox, feeds, received)),
        )
        inbox.markRead(listOf("$source:p1", "bmp"))
        feeds.markRead(listOf("mine-1"))
        assertEquals(listOf("odmain-1", "$source:p2", "near"), keys(UnreadOrder.unread(inbox, feeds, received)))
        assertEquals(
            listOf("odmain-1", "$source:p1", "near"),
            keys(UnreadOrder.badged(inbox, feeds, received)),
            "until its source clears it",
        )
    }

    @Test
    fun `a moment's ties keep the Inbox's order, then Received's`() {
        val received = listOf(arrived("odmain-1", minute), arrived("odmain-2", minute))
        post("p1", PostKind.NEEDS, minute)
        assertEquals(listOf("$source:p1", "odmain-1", "odmain-2"), keys(UnreadOrder.badged(inbox, feeds, received)))
    }

    @Test
    fun `the strip shows all that fits, the fold's tile last, else three and '+n' for the rest`() {
        val rows = unread(120)
        val two = UnreadOrder.strip(rows.take(2), fold = true)
        assertEquals(strip(rows.take(2), true, 0), two)
        assertEquals(3, two.count, "its number counts the fold's tile")
        assertEquals(3, two.moreAt, "'+n' would come after the fold's tile")
        assertEquals(strip(rows.take(3), true, 0), UnreadOrder.strip(rows.take(3), fold = true))
        assertEquals(strip(rows.take(4), false, 0), UnreadOrder.strip(rows.take(4), fold = false))
        val behind = UnreadOrder.strip(rows.take(4), fold = true)
        assertEquals(strip(rows.take(3), false, 2, rows.take(4), unseen = true), behind, "the fold goes behind '+n'")
        assertEquals(5, behind.count)
        assertEquals(3, behind.moreAt, "'+n' in the last place")
        val all = UnreadOrder.strip(rows, fold = false)
        assertEquals(strip(rows.take(3), false, BadgeCount.MAX - 3, rows), all)
        assertEquals(BadgeCount.MAX, all.count, "the badge's number as it opens")
        assertEquals(0, UnreadOrder.strip(emptyList(), fold = false).count, "nothing unread: no strip")
    }

    @Test
    fun `an item is found read or not, a band's row before Received's`() {
        val received = everyKind()
        inbox.markRead(listOf("bmp"))
        assertIs<Unread.Listed>(UnreadOrder.find("bmp", inbox, feeds, received))
        assertIs<Unread.Received>(UnreadOrder.find("odmain-2", inbox, feeds, received))
        assertIs<Unread.ForYou>(UnreadOrder.find("mine-1", inbox, feeds, received))
        assertNull(UnreadOrder.find("elsewhere", inbox, feeds, received))
        assertTrue(UnreadOrder.find("bmp", inbox, feeds, received)?.removed == false)
        inbox.remove("bmp", now)
        assertTrue(UnreadOrder.find("bmp", inbox, feeds, received)?.removed == true, "a removed report")
        val gone = listOf(arrived("odmain-1", minute, edit = FeedEdit.REMOVED))
        assertTrue(UnreadOrder.find("odmain-1", inbox, feeds, gone)?.removed == true, "a removed row of Received")
        assertTrue(UnreadOrder.find("mine-1", inbox, feeds, gone)?.removed == false)
    }

    @Test
    fun `the pill counts what came or changed since the list was filled, never an undone read`() {
        val received = everyKind()
        val filled = UnreadOrder.filled(inbox, feeds, received)
        assertTrue(UnreadOrder.fresh(UnreadOrder.unread(inbox, feeds, received), filled).isEmpty())
        feeds.markRead(listOf("mine-1"))
        val later = received + arrived("odmain-3", 0) + arrived("odmain-2", 0) // read when filled: Undo brings it back
        now += minute
        observe(enemy("bmp-2"))
        observe(enemy("near", north = 1_400.0, time = now)) // moved 100 m since its first sighting
        val fresh = UnreadOrder.fresh(UnreadOrder.unread(inbox, feeds, later), filled)
        assertEquals(listOf("bmp-2", "near", "odmain-3"), keys(fresh))
        assertEquals(1, fresh.count { it.close })
    }

    @Test
    fun `an item that only moves between lists is neither new nor found as another kind`() {
        observe(enemy("old", north = 1_000.0, time = now - 25 * hour)) // stale on arrival: Older only
        observe(enemy("bmp"))
        val received = listOf(arrived("old", minute), arrived("bmp", 0))
        val filled = UnreadOrder.filled(inbox, feeds, received)
        assertEquals(listOf("bmp"), keys(UnreadOrder.unread(inbox, feeds, received)), "Older's copy of Received is no news")
        assertTrue(UnreadOrder.fresh(UnreadOrder.unread(inbox, feeds, received), filled).isEmpty())
        assertIs<Unread.Listed>(UnreadOrder.find("old", inbox, feeds, received), "Older's row, not its copy of Received")
        assertIs<Unread.Listed>(UnreadOrder.find("old", inbox, feeds, emptyList()))
        now += 25 * hour
        inbox.tick(at()) // the band's report goes stale into Older, and its copy of Received with it
        val later = UnreadOrder.unread(inbox, feeds, received)
        assertEquals(emptyList(), keys(later))
        assertTrue(UnreadOrder.fresh(later, filled).isEmpty())
    }

    @Test
    fun `a mark already stale when it came is off the strip, Next and the badge, whatever Received holds`() {
        observe(enemy("old", north = 1_000.0, time = now - 25 * hour))
        val received = listOf(arrived("old", minute))
        assertEquals(emptyList(), keys(UnreadOrder.badged(inbox, feeds, received)))
        assertEquals(emptyList(), keys(UnreadOrder.unread(inbox, feeds, received)))
        assertEquals(0, BadgeCount.count(inbox, feeds, received))
    }

    @Test
    fun `Mark all read also reads the copy of an Older report, which has no dot on the Inbox`() {
        observe(enemy("old", north = 1_000.0, time = now - 25 * hour))
        observe(enemy("bmp"))
        val received =
            listOf(arrived("old", minute), arrived("bmp", 0), arrived("other", 0), arrived("seen", 0, unread = false))
        assertEquals(setOf("old"), UnreadOrder.olderCopies(inbox, received), "not a band's copy, nor one with no report")
        assertEquals(emptySet(), UnreadOrder.olderCopies(inbox, received.filter { it.key != "old" }))
    }

    @Test
    fun `Mark read in All received reads an Older report's copy, and never a band's`() {
        observe(enemy("old", north = 1_000.0, time = now - 25 * hour))
        observe(enemy("bmp"))
        val received = listOf(arrived("old", minute), arrived("bmp", 0), arrived("other", 0))
        val marked = Received.toMark(received, inbox.listedOutsideOlder()) { it.unread }
        assertEquals(listOf("old", "other"), keys(marked.map { Unread.Received(it) }))
    }

    @Test
    fun `a band's report that goes stale into Older is a stale tile, a post and a fresh report are not`() {
        observe(enemy("bmp"))
        val fresh = assertIs<Unread.Listed>(UnreadOrder.find("bmp", inbox, feeds, emptyList()))
        assertFalse(fresh.stale)
        now += 25 * hour
        inbox.tick(at())
        post("need", PostKind.NEEDS, 0)
        assertTrue(assertIs<Unread.Listed>(UnreadOrder.find("bmp", inbox, feeds, emptyList())).stale, "its row is muted, so its tile")
        assertFalse(assertIs<Unread.Listed>(UnreadOrder.find("$source:need", inbox, feeds, emptyList())).stale)
    }

    @Test
    fun `reading changes neither the strip nor its number`() {
        val rows = unread(6)
        val strip = UnreadOrder.strip(rows, fold = true)
        assertEquals(strip(rows.take(3), false, 4, rows, unseen = true), strip)
        assertEquals(7, strip.count)
        val left = rows.filterIndexed { i, _ -> i != 0 && i != 4 } // a tile's item and one behind '+n' read
        assertSame(strip, UnreadOrder.arrive(strip, left, true, filledWith(rows)))
        assertSame(strip, UnreadOrder.arrive(strip, emptyList(), true, filledWith(rows)), "all read: still 'New (7)'")
        val opened = UnreadOrder.arrive(strip, emptyList(), false, filledWith(rows))
        assertEquals(strip.copy(foldUnseen = false), opened, "the fold opened: still 'New (7)'")
    }

    @Test
    fun `what arrives goes behind '+n' with the number, and no tile moves`() {
        val rows = unread(6)
        val filled = filledWith(rows)
        val strip = UnreadOrder.strip(rows, fold = false)
        val grown = UnreadOrder.arrive(strip, listOf(new) + rows.drop(2), false, filled)
        assertEquals(strip(rows.take(3), false, 4, rows + new), grown)
        assertEquals(7, grown.count)
        assertSame(grown, UnreadOrder.arrive(grown, listOf(new) + rows, false, filled), "counted once")
        val small = UnreadOrder.strip(rows.take(2), fold = false)
        val next = UnreadOrder.arrive(small, listOf(new), false, filled)
        assertEquals(strip(rows.take(2), false, 1, rows.take(2) + new), next, "'+n' takes the next free place")
        assertEquals(3, next.count)
        assertEquals(2, next.moreAt)
        val caught = UnreadOrder.arrive(UnreadOrder.strip(rows.take(2), fold = true), listOf(new), true, filled)
        assertEquals(strip(rows.take(2), true, 1, rows.take(2) + new), caught, "after the fold's tile, which stays")
        assertEquals(3, caught.moreAt)
        assertEquals(4, caught.count)
    }

    @Test
    fun `with every place taken, '+n' takes the last, its tile behind it`() {
        val rows = unread(4)
        val filled = filledWith(rows)
        val full = UnreadOrder.arrive(UnreadOrder.strip(rows, fold = false), listOf(new), false, filled)
        assertEquals(strip(rows.take(3), false, 2, rows + new), full)
        assertEquals(5, full.count)
        assertEquals(3, full.moreAt)
        val two = listOf(new, Unread.Received(arrived("odmain-new-2", 0)))
        val both = UnreadOrder.arrive(UnreadOrder.strip(rows, fold = false), two, false, filled)
        assertEquals(strip(rows.take(3), false, 3, rows + two), both, "its tile and both behind '+n'")
        assertEquals(6, both.count)
        val folded = UnreadOrder.arrive(UnreadOrder.strip(rows.take(3), fold = true), listOf(new), true, filled)
        assertEquals(strip(rows.take(3), false, 2, rows.take(3) + new, unseen = true), folded, "the fold's tile too")
        assertEquals(5, folded.count)
    }

    @Test
    fun `an undone read or a change to what it stands for is no arrival`() {
        val rows = unread(6)
        val read = arrived("odmain-7", 7 * minute, unread = false)
        val filled = UnreadOrder.filled(inbox, feeds, rows.map { (it as Unread.Received).row } + read)
        val strip = UnreadOrder.strip(rows, fold = false)
        val undone = Unread.Received(arrived("odmain-7", 7 * minute))
        val changed = Unread.Received(arrived("odmain-5", 0)) // behind '+n', changed materially since
        assertSame(strip, UnreadOrder.arrive(strip, rows.take(4) + changed + undone, false, filled))
    }

    @Test
    fun `a catch-up that turns the fold unseen while open is one arrival, each time`() {
        val rows = unread(2)
        val filled = filledWith(rows)
        val strip = UnreadOrder.strip(rows, fold = false)
        val caught = UnreadOrder.arrive(strip, rows, true, filled)
        assertEquals(strip(rows, false, 1, unseen = true), caught, "'+1' in the next free place, as on the badge")
        assertEquals(3, caught.count)
        assertSame(caught, UnreadOrder.arrive(caught, rows, true, filled), "counted once")
        val opened = UnreadOrder.arrive(caught, rows, false, filled)
        assertEquals(3, opened.count, "opening the fold lowers the badge only")
        val again = UnreadOrder.arrive(opened, listOf(new) + rows, true, filled)
        assertEquals(strip(rows, false, 3, rows + new, unseen = true), again, "another catch-up and a report")
        val shown = UnreadOrder.strip(rows, fold = true)
        assertSame(shown, UnreadOrder.arrive(shown, rows, true, filled), "the fold it opened with is no arrival")
        val three = unread(3)
        val full = UnreadOrder.arrive(UnreadOrder.strip(three, fold = true), three, false, filledWith(three))
        val behind = UnreadOrder.arrive(full, three, true, filledWith(three))
        assertEquals(strip(three, false, 2, unseen = true), behind, "on a full strip, the fold's tile goes behind '+2'")
        assertEquals(5, behind.count)
    }

    @Test
    fun `its number stays at most the badge's cap`() {
        val rows = unread(120)
        val all = UnreadOrder.strip(rows, fold = false)
        val grown = UnreadOrder.arrive(all, listOf(new) + rows, false, filledWith(rows))
        assertEquals(strip(rows.take(3), false, BadgeCount.MAX - 3, rows + new), grown)
    }

    @Test
    fun `filled again, a strip with nothing in it is taken afresh, any other kept`() {
        val rows = unread(5)
        val none = UnreadOrder.strip(emptyList(), fold = false)
        assertSame(none, UnreadOrder.arrive(none, rows, true, filledWith(emptyList())), "no place on the list to grow in")
        assertEquals(UnreadOrder.strip(rows, fold = true), UnreadOrder.refill(none, rows, fold = true))
        assertEquals(UnreadOrder.strip(rows, fold = true), UnreadOrder.refill(null, rows, fold = true), "as it opens")
        val kept = UnreadOrder.strip(rows.take(2), fold = false)
        assertSame(kept, UnreadOrder.refill(kept, rows, fold = true))
    }

    @Test
    fun `memory only, no uid or name in its words`() {
        val received = everyKind()
        UnreadOrder.unread(inbox, feeds, received).forEach { u -> assertFalse(u.key in u.toString(), u.toString()) }
        val strip = UnreadOrder.strip(UnreadOrder.badged(inbox, feeds, received), fold = false).toString()
        received.forEach { assertFalse(it.key in strip, strip) }
    }
}
