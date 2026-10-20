package fi.opendefence.atak.main.core.send

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FeedTest {
    private val obs = Feed("tak.example.org-8443-ssl-OBS", "OBS")

    @Test
    fun `a feed's host comes from Data Sync's contact uid, when it has that form`() {
        assertEquals("tak.example.org", obs.host)
        assertEquals("tak-1.example.org", Feed("tak-1.example.org-8443-ssl-PLAN FRAGO3", "PLAN FRAGO3").host)
        assertNull(Feed("some-other-uid", "OBS").host, "not ending in the name")
        assertNull(Feed("8443-ssl-OBS", "OBS").host, "no host before the port")
    }

    @Test
    fun `a change notice matches by name, and by host when the uid shows one`() {
        assertTrue(obs.matches("tak.example.org:8089:ssl", "OBS"))
        assertFalse(obs.matches("other.example.org:8089:ssl", "OBS"), "the same name on another server")
        assertFalse(obs.matches("tak.example.org:8089:ssl", "obs"), "names are exact")
        assertTrue(Feed("opaque", "OBS").matches("any:8089:ssl", "OBS"), "no host to compare")
    }

    @Test
    fun `names and uids with hidden characters or a bar are refused`() {
        listOf("", " ", "OB\u200BS", "OBS\u202E", "A|B", "x".repeat(65), "\uD83D\uDE00").forEach {
            assertFalse(Feed.isName(it), it)
            assertNull(Feed.of("uid", it), it)
        }
        assertNull(Feed.of(null, "OBS"))
        assertNull(Feed.of("uid", null))
        assertNull(Feed.of("u|id", "OBS"))
        assertTrue(Feed.isName("PLAN FRAGO3"))
        assertEquals(obs, Feed.of(obs.contactUid, obs.name))
        assertFailsWith<IllegalArgumentException> { Feed("uid", "A|B") }
    }

    @Test
    fun `Data Sync's timeline opens at the one writable feed that matches, else at every feed`() {
        val server = "tak.example.org:8089:ssl"
        val other = Feed("other.example.org-8443-ssl-OBS", "OBS")
        assertEquals(obs.contactUid, TimelineLink.of("OBS", server, listOf(obs, other), null).mission)
        assertEquals(TimelineLink.ALL, TimelineLink.of("RECON", server, listOf(obs), null).mission, "a feed this user only reads")
        assertEquals(TimelineLink.ALL, TimelineLink.of("OBS", "third.example.org:8089:ssl", listOf(obs), null).mission)
        assertEquals(TimelineLink.ALL, TimelineLink.of("OBS", null, listOf(obs, other), null).mission, "two feeds share the name")
        assertEquals(obs.contactUid, TimelineLink.of("OBS", null, listOf(obs), null).mission, "no server known")
        assertEquals(TimelineLink.ALL, TimelineLink.of("OBS", server, emptyList(), null).mission, "Data Sync lists none")
        val opaque = Feed("opaque", "OBS")
        assertEquals("opaque", TimelineLink.of("OBS", server, listOf(opaque), null).mission, "no host: it matches alone")
        assertEquals(TimelineLink.ALL, TimelineLink.of("OBS", server, listOf(opaque, obs), null).mission, "no host and a host")
    }

    @Test
    fun `the timeline scrolls only to an item named by a uid, and the link is never logged`() {
        assertEquals("odmain-1", TimelineLink.of("OBS", null, listOf(obs), "odmain-1").item)
        listOf("odmain 1", "", "odmain-1‮", "x".repeat(65), "a/b").forEach {
            assertNull(TimelineLink.of("OBS", null, listOf(obs), it).item, it)
        }
        assertNull(TimelineLink.of("OBS", null, listOf(obs), null).item)
        assertEquals("TimelineLink(item=true)", TimelineLink.of("OBS", null, listOf(obs), "odmain-1").toString())
    }

    @Test
    fun `only ATAK's own roles count, all but Team Member`() {
        assertTrue(Roles.isRole("HQ"))
        assertFalse(Roles.isRole("hq"))
        assertFalse(Roles.isRole("Everyone"))
        assertFalse(Roles.isRole("Team Member"), "ATAK's default reaches nearly every phone")
        assertEquals("HQ", Roles.ATAK.first())
    }
}
