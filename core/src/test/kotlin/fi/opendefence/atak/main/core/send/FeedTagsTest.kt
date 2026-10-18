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
