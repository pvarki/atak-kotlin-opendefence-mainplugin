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
    fun `only ATAK's own roles count, and Send to offers them all but Team Member`() {
        assertTrue(Roles.isRole("HQ"))
        assertFalse(Roles.isRole("hq"))
        assertFalse(Roles.isRole("Everyone"))
        assertEquals("HQ", Roles.ATAK.first())
        assertTrue(Roles.isRole("Team Member"), "an earlier send's record")
        assertFalse(Roles.isOffered("Team Member"), "ATAK's default reaches nearly every phone")
        assertTrue(Roles.isOffered("HQ"))
        assertFalse(Roles.isOffered("Everyone"))
        assertEquals(Roles.ATAK - "Team Member", Roles.OFFERED)
    }
}
