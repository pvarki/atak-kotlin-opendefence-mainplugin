package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.item.NetText
import fi.opendefence.atak.main.core.item.Remarks
import fi.opendefence.atak.main.core.send.ContentChange
import fi.opendefence.atak.main.core.send.ContentKind
import fi.opendefence.atak.main.core.send.HistoryRow
import fi.opendefence.atak.main.core.send.ListedFeed
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ItemCardTest {
    private val t0 = 1_800_000_000_000L
    private val recon = ListedFeed("tak:8089:ssl", "RECON", "00000000-0000-0000-0000-000000000001")
    private val plan = ListedFeed("tak:8089:ssl", "PLAN", "00000000-0000-0000-0000-000000000002")

    private fun change(
        uid: String,
        at: Long,
        kind: ContentKind = ContentKind.ADDED,
    ) = HistoryRow(ContentChange(kind, uid, "ANDROID-alfa", "a-h-G", "BMP"), at)

    private fun state(
        feed: ListedFeed,
        vararg rows: HistoryRow,
    ) = FeedState(feed, FeedTimeline(rows.sortedByDescending { it.serverTime }, emptySet(), t0, t0 - 86_400_000L))

    @Test
    fun `the DTG line, then the lines with text, plain`() {
        val d = ItemCard.description("171305OCT26\n2 BMP dug in.\n\n  \nCrew outside.", null)
        assertEquals(CardDescription("171305OCT26", "2 BMP dug in.\nCrew outside."), d)
        assertEquals(CardDescription(null, "No DTG first: all text"), ItemCard.description("No DTG first: all text", null))
        assertEquals(CardDescription("171305OCT26", null), ItemCard.description("171305OCT26", null), "a DTG alone")
        assertEquals(CardDescription("171305BOCT2026", "2 BMP dug in."), ItemCard.description("171305BOCT2026\n2 BMP dug in.", null))
        assertEquals(CardDescription(null, "a\nb"), ItemCard.description("a\u2028b", null), "other line breaks are lines")
        assertEquals(CardDescription(null, "<a href='x'>y</a>"), ItemCard.description("<a href='x'>y</a>", null), "markup is text")
    }

    @Test
    fun `without a DTG in its remarks, the stamp an older mark's title starts with`() {
        assertEquals(CardDescription("161605OCT26", "Seen"), ItemCard.description("Seen", "161605OCT26-PANSSARI"))
        assertEquals(CardDescription("171305OCT26", null), ItemCard.description("171305OCT26", "161605OCT26-PANSSARI"), "remarks first")
        assertEquals(CardDescription("161605OCT26", null), ItemCard.description(null, "161605OCT26-PANSSARI"))
        assertNull(ItemCard.description(null, "PANSSARI"))
        assertNull(ItemCard.description("  \n ", null), "blank")
    }

    @Test
    fun `NetText refuses the text whole when it refuses a line, keeps the DTG and says so`() {
        val stacked = "e" + "\u0301".repeat(NetText.MAX_MARKS + 1)
        assertEquals(CardDescription("171305OCT26", null, refused = true), ItemCard.description("171305OCT26\nfine\n$stacked", null))
        assertEquals(CardDescription(null, null, refused = true), ItemCard.description("ok\n\uE000", null), "private use")
        assertEquals(CardDescription(null, null, refused = true), ItemCard.description("A|B", null), "a bar, as every NetText text")
        assertEquals(CardDescription(null, null, refused = true), ItemCard.description("Seen \uD83D\uDE00", null), "an emoji")
    }

    @Test
    fun `at most the remarks' cap, so a tap shows all of it`() {
        val text = ItemCard.description("x".repeat(Remarks.MAX + 100), null)?.text
        assertEquals(Remarks.MAX, text?.length)
    }

    @Test
    fun `the history row opens the feed its row names, else the one that changed it last, from two changes`() {
        val feeds =
            listOf(
                state(recon, change("x", t0 - 3_000), change("x", t0 - 2_000), change("y", t0)),
                state(plan, change("x", t0 - 1_500), change("x", t0 - 1_000, ContentKind.REMOVED), change("x", t0 - 500)),
            )
        val (named, count) = ItemCard.history("x", feeds, "RECON") ?: error("RECON")
        assertEquals(recon, named.feed)
        assertEquals(2, count)
        assertEquals(plan to 3, ItemCard.history("x", feeds, null)?.let { it.first.feed to it.second }, "PLAN changed it last")
        assertEquals(plan, ItemCard.history("x", feeds, "OBS")?.first?.feed, "a feed not mine")
        assertNull(ItemCard.history("y", feeds, "RECON"), "one change only")
        assertNull(ItemCard.history("z", feeds, null))
        assertNull(ItemCard.history("x", listOf(FeedState(recon)), null), "nothing read yet")
    }

    @Test
    fun `a description never logs its text`() {
        val text = ItemCard.description("171305OCT26\nsecret", null).toString()
        assertTrue("secret" !in text && "171305" !in text, text)
    }

    @Test
    fun `a caption short of room gives up whole lines, its last too where the row needs it`() {
        assertEquals(3, ItemCard.captionLines(3, 0, 53))
        assertEquals(3, ItemCard.captionLines(3, -40, 53))
        assertEquals(2, ItemCard.captionLines(3, 1, 53), "a pixel over costs a whole line")
        assertEquals(2, ItemCard.captionLines(3, 53, 53))
        assertEquals(1, ItemCard.captionLines(3, 54, 53))
        assertEquals(1, ItemCard.captionLines(3, 106, 53))
        assertEquals(0, ItemCard.captionLines(3, 107, 53), "the last too, so the name and who wrote it show")
        assertEquals(0, ItemCard.captionLines(3, 500, 53))
        assertEquals(3, ItemCard.captionLines(3, 20, 0))
    }

    @Test
    fun `a card's title may break just after its date-time group`() {
        assertEquals("162308OCT26-\u200BTUKIKOHTA\u00A01K", ItemCard.title("162308OCT26-TUKIKOHTA 1K"))
        assertEquals("162308BOCT2026-\u200BTUKIKOHTA\u00A01K", ItemCard.title("162308BOCT2026-TUKIKOHTA 1K"), "a 14-character stamp")
        assertEquals("161605oct26 \u200BPANSSARI", ItemCard.title("161605oct26 PANSSARI"), "its space is the stamp's")
        assertEquals("TUKIKOHTA\u00A01K", ItemCard.title("TUKIKOHTA 1K"))
        assertEquals("MSR ORANSSI", ItemCard.title("MSR ORANSSI"), "a long last word may break from the one before")
        assertEquals("162308OCT26", ItemCard.title("162308OCT26"), "a stamp alone stays whole")
        assertEquals("1K", ItemCard.title("1K"))
        assertEquals("162244OCT26 \u200BTA", ItemCard.title("162244OCT26 TA"), "the stamp's space is never glued")
    }
}
