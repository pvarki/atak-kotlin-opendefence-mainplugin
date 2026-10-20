package fi.opendefence.atak.main.core.inbox

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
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
        val rows = (1..120).map { Unread.Received(arrived("odmain-$it", it * minute)) }
        val two = UnreadOrder.strip(rows.take(2), fold = true)
        assertEquals(Strip(3, rows.take(2), true, 0), two)
        assertEquals(Strip(4, rows.take(3), true, 0), UnreadOrder.strip(rows.take(3), fold = true))
        assertEquals(Strip(4, rows.take(4), false, 0), UnreadOrder.strip(rows.take(4), fold = false))
        assertEquals(Strip(5, rows.take(3), false, 2), UnreadOrder.strip(rows.take(4), fold = true), "the fold goes behind '+n'")
        assertEquals(Strip(BadgeCount.MAX, rows.take(3), false, BadgeCount.MAX - 3), UnreadOrder.strip(rows, fold = false))
        assertEquals(Strip(0, emptyList(), false, 0), UnreadOrder.strip(emptyList(), fold = false), "nothing unread: no strip")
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
        observe(enemy("near", north = 1_400.0, time = now)) // seen again, over RESEEN_MS after its first sighting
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
        assertEquals(listOf("bmp", "old"), keys(UnreadOrder.unread(inbox, feeds, received)))
        assertTrue(UnreadOrder.fresh(UnreadOrder.unread(inbox, feeds, received), filled).isEmpty())
        assertIs<Unread.Received>(UnreadOrder.find("old", inbox, feeds, received), "as the strip and Next take it")
        assertIs<Unread.Listed>(UnreadOrder.find("old", inbox, feeds, emptyList()), "Older's row still found")
        now += 25 * hour
        inbox.tick(at()) // the band's report goes stale into Older, its row of Received stays
        val later = UnreadOrder.unread(inbox, feeds, received)
        assertIs<Unread.Received>(later.single { it.key == "bmp" })
        assertTrue(UnreadOrder.fresh(later, filled).isEmpty())
    }

    @Test
    fun `while the list is open, the strip's number follows the badge and '+n' what no tile shows`() {
        val rows = (1..6).map { Unread.Received(arrived("odmain-$it", it * minute)) }
        val strip = UnreadOrder.strip(rows, fold = true)
        assertEquals(Strip(7, rows.take(3), false, 4), strip)
        val left = rows.filterIndexed { i, _ -> i != 0 && i != 4 } // a tile's item and one behind '+n' read
        assertEquals(Strip(5, rows.take(3), false, 3), UnreadOrder.recount(strip, left, fold = true))
        assertEquals(Strip(0, rows.take(3), false, 0), UnreadOrder.recount(strip, emptyList(), fold = false), "tiles stay")
        val small = UnreadOrder.strip(rows.take(2), fold = false)
        assertEquals(Strip(5, rows.take(2), false, 0), UnreadOrder.recount(small, rows.take(5), fold = false), "no '+n' appears")
    }

    @Test
    fun `memory only, no uid or name in its words`() {
        val received = everyKind()
        UnreadOrder.unread(inbox, feeds, received).forEach { u -> assertFalse(u.key in u.toString(), u.toString()) }
    }
}
