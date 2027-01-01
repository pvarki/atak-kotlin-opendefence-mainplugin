package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.relevance.LabelStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FeedTagsTest {
    private fun change(
        feed: String,
        vararg uids: String,
        kind: ContentKind = ContentKind.ADDED,
    ) = FeedChange(feed, null, uids.map { ContentChange(kind, it, "ANDROID-1", null, null) })

    @Test
    fun `each item is tagged with the feed of its latest notice`() {
        val tags = FeedTags()
        tags.note(change("RECON", "odmain-1", "odmain-2"), 10)
        tags.note(change("OBS", "odmain-1"), 20)
        assertEquals(FeedTag("OBS", 20, "ANDROID-1", false), tags["odmain-1"])
        assertEquals(FeedTag("RECON", 10, "ANDROID-1", false), tags["odmain-2"])
        tags.note(change("OBS", "odmain-1", kind = ContentKind.REMOVED), 30)
        assertEquals(FeedTag("OBS", 30, "ANDROID-1", true), tags["odmain-1"])
        assertNull(tags["odmain-3"])
        assertEquals(listOf("OBS", "RECON"), tags.feeds(20))
        assertEquals(listOf("OBS"), tags.feeds(1))
    }

    @Test
    fun `someone's item is in its feed while a notice has it there, else LOCAL`() {
        val tags = FeedTags()
        assertEquals(LabelStatus.Local, tags.status("odmain-1"))
        tags.note(change("RECON", "odmain-1"), 10)
        assertEquals(LabelStatus.InFeed("RECON"), tags.status("odmain-1"))
        tags.note(change("RECON", "odmain-1", kind = ContentKind.REMOVED), 20)
        assertEquals(LabelStatus.Local, tags.status("odmain-1"), "left the feed")
        assertEquals("RECON", tags.rowFeed("odmain-1"), "the feed it left, for a row gone from the map")
        assertNull(tags.rowFeed("odmain-2"))
    }

    @Test
    fun `what Data Sync caught up is in a feed it does not name, unless a later notice took it out`() {
        val tags = FeedTags()
        tags.caughtUp("odmain-1", 10)
        assertEquals(LabelStatus.InFeed(null), tags.status("odmain-1"))
        tags.note(change("RECON", "odmain-1"), 20)
        assertEquals(LabelStatus.InFeed("RECON"), tags.status("odmain-1"), "the notice names it")
        tags.note(change("RECON", "odmain-1", kind = ContentKind.REMOVED), 30)
        assertEquals(LabelStatus.Local, tags.status("odmain-1"))
        tags.caughtUp("odmain-1", 40)
        assertEquals(LabelStatus.InFeed(null), tags.status("odmain-1"), "fetched again since")
        tags.caughtUp("odmain-1", 30)
        assertEquals(LabelStatus.Local, tags.status("odmain-1"), "not after the removal")
    }

    private fun row(
        uid: String,
        at: Long,
        kind: ContentKind = ContentKind.ADDED,
    ) = HistoryRow(ContentChange(kind, uid, "ANDROID-1", null, null), at)

    @Test
    fun `my feeds' history puts an item in its feed by its newest row, and never tags an Inbox row`() {
        val tags = FeedTags()
        tags.listed("RECON", listOf(row("odmain-1", 20, ContentKind.REMOVED), row("odmain-1", 10), row("odmain-2", 10)), 100)
        assertEquals(LabelStatus.Local, tags.status("odmain-1"), "removed since")
        assertEquals(LabelStatus.InFeed("RECON"), tags.status("odmain-2"))
        assertNull(tags["odmain-2"], "the notices' alone")
        assertEquals("RECON", tags.rowFeed("odmain-2"), "as its label says")
        tags.listed("OBS", listOf(row("odmain-1", 15)), 110)
        assertEquals(LabelStatus.InFeed("OBS"), tags.status("odmain-1"), "added to another feed")
        tags.listed("RECON", listOf(row("odmain-1", 30, ContentKind.REMOVED)), 120)
        assertEquals(LabelStatus.InFeed("OBS"), tags.status("odmain-1"), "a removal from another feed leaves it in its own")
        tags.listed("OBS", listOf(row("odmain-1", 40, ContentKind.REMOVED)), 130)
        assertEquals(LabelStatus.Local, tags.status("odmain-1"), "removed from its own")
        tags.note(change("RECON", "odmain-2", kind = ContentKind.REMOVED), 140)
        assertEquals(LabelStatus.Local, tags.status("odmain-2"), "a newer notice took it out")
        tags.listed("OBS", listOf(row("odmain-2", 50)), 150)
        assertEquals(LabelStatus.InFeed("OBS"), tags.status("odmain-2"))
        tags.note(change("RECON", "odmain-2", kind = ContentKind.REMOVED), 160)
        assertEquals(LabelStatus.InFeed("OBS"), tags.status("odmain-2"), "nor a notice of a removal from another feed")
    }

    @Test
    fun `history gives what my feeds' history last said of an item, as of its read`() {
        val tags = FeedTags()
        assertNull(tags.history("odmain-1"))
        tags.listed("RECON", listOf(row("odmain-1", 20, ContentKind.REMOVED), row("odmain-1", 10), row("odmain-2", 10)), 100)
        assertEquals(FeedTag("RECON", 100, "ANDROID-1", true), tags.history("odmain-1"), "the newest row's")
        assertEquals(FeedTag("RECON", 100, "ANDROID-1", false), tags.history("odmain-2"))
        assertNull(tags["odmain-1"], "the notices' alone")
        tags.note(change("OBS", "odmain-3"), 110)
        assertNull(tags.history("odmain-3"), "a notice is no history")
    }

    @Test
    fun `notice and history weigh on the phone's clock, whatever the server's says`() {
        val tags = FeedTags()
        tags.note(change("RECON", "odmain-1"), 1_000)
        tags.listed("RECON", listOf(row("odmain-1", 500, ContentKind.REMOVED)), 2_000)
        assertEquals(LabelStatus.Local, tags.status("odmain-1"), "the server's clock behind")
        tags.listed("RECON", listOf(row("odmain-2", 9_000)), 3_000)
        tags.note(change("RECON", "odmain-2", kind = ContentKind.REMOVED), 4_000)
        assertEquals(LabelStatus.Local, tags.status("odmain-2"), "the server's clock ahead")
    }

    @Test
    fun `over the cap the least recently used history goes`() {
        val tags = FeedTags(cap = 2)
        tags.listed("RECON", listOf(row("odmain-1", 1), row("odmain-2", 1)), 1)
        tags.status("odmain-1")
        tags.listed("RECON", listOf(row("odmain-3", 2)), 2)
        assertEquals(LabelStatus.Local, tags.status("odmain-2"))
        assertEquals(LabelStatus.InFeed("RECON"), tags.status("odmain-1"))
    }

    @Test
    fun `someone's item sent to a feed here is in it for Send to, while its label waits for TAK's notice`() {
        val tags = FeedTags(cap = 1)
        assertNull(tags.feedOf("odmain-1"))
        tags.caughtUp("odmain-2", 10)
        assertEquals(LabelStatus.InFeed(null), tags.feedOf("odmain-2"), "as its label says")
        tags.sent("odmain-1", "RECON")
        assertEquals(LabelStatus.InFeed("RECON"), tags.feedOf("odmain-1"))
        assertEquals(LabelStatus.Local, tags.status("odmain-1"), "the label waits")
        tags.note(change("RECON", "odmain-1", kind = ContentKind.REMOVED), 20)
        assertNull(tags.feedOf("odmain-1"), "a later notice has the last word")
        tags.sent("odmain-1", "OBS")
        tags.sent("odmain-3", "OBS")
        assertNull(tags.feedOf("odmain-1"), "over the cap the least recently used send goes")
        assertEquals(LabelStatus.InFeed("OBS"), tags.feedOf("odmain-3"))
    }

    @Test
    fun `over the cap the least recently used catch-up goes`() {
        val tags = FeedTags(cap = 2)
        tags.caughtUp("odmain-1", 1)
        tags.caughtUp("odmain-2", 2)
        tags.status("odmain-1")
        tags.caughtUp("odmain-3", 3)
        assertEquals(LabelStatus.Local, tags.status("odmain-2"))
        assertEquals(LabelStatus.InFeed(null), tags.status("odmain-1"))
        assertEquals(LabelStatus.InFeed(null), tags.status("odmain-3"))
    }

    @Test
    fun `over the cap the least recently used goes`() {
        val tags = FeedTags(cap = 2)
        tags.note(change("A", "odmain-1"), 1)
        tags.note(change("A", "odmain-2"), 2)
        tags["odmain-1"]
        tags.note(change("A", "odmain-3"), 3)
        assertEquals(2, tags.size)
        assertNull(tags["odmain-2"])
        assertEquals("A", tags["odmain-1"]?.feed)
    }
}
