package fi.opendefence.atak.main.core.send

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
