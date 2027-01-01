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
    fun `a feed's server is up when a connected one is at its host, or any when the uid shows none`() {
        assertTrue(obs.serverUp(listOf("tak.example.org:8089:ssl")))
        assertTrue(obs.serverUp(listOf("other.example.org:8089:ssl", "tak.example.org:8089:ssl")), "one of two")
        assertFalse(obs.serverUp(listOf("other.example.org:8089:ssl")), "another server's being up says nothing of this one")
        assertFalse(obs.serverUp(emptyList()), "none connected")
        assertTrue(Feed("opaque", "OBS").serverUp(listOf("any:8089:ssl")), "no host to compare")
        assertFalse(Feed("opaque", "OBS").serverUp(emptyList()))
    }

    @Test
    fun `a server's host is its connect string without the port and protocol, whatever its case`() {
        val v6 = Feed("fd00::1-8443-ssl-OBS", "OBS")
        assertEquals("fd00::1", v6.host)
        assertTrue(v6.serverUp(listOf("fd00::1:8089:ssl")), "an IPv6 address holds colons")
        assertTrue(v6.matches("fd00::1:8089:ssl", "OBS"))
        assertFalse(v6.serverUp(listOf("fd00::2:8089:ssl")), "another address")
        assertFalse(v6.serverUp(listOf("fd00:8089:ssl")), "the cut is two fields, not the first colon")
        assertTrue(obs.serverUp(listOf("TAK.Example.ORG:8089:ssl")), "host names have no case")
        assertTrue(obs.matches("TAK.EXAMPLE.ORG:8089:ssl", "OBS"))
        assertTrue(Feed("TAK.example.org-8443-ssl-OBS", "OBS").serverUp(listOf("tak.example.org:8089:ssl")), "either way round")
        assertFalse(obs.matches("TAK.EXAMPLE.ORG:8089:ssl", "obs"), "the name stays exact")
    }

    @Test
    fun `a name picks the feeds named exactly so, else those named so but for case`() {
        val lower = Feed("tak.example.org-8443-ssl-fires", "fires")
        val upper = Feed("tak.example.org-8443-ssl-FIRES", "FIRES")
        val title = Feed("tak.example.org-8443-ssl-Fires", "Fires")
        val other = Feed("other.example.org-8443-ssl-FIRES", "FIRES")
        assertEquals(listOf(lower), Feed.named("FIRES", listOf(obs, lower)), "Data Sync lower-cases what it creates")
        assertEquals(listOf(upper), Feed.named("FIRES", listOf(lower, upper)), "exact first, the other case is left")
        assertEquals(listOf(upper, other), Feed.named("FIRES", listOf(upper, lower, other)), "exact on two servers is two")
        assertEquals(listOf(lower, title), Feed.named("FIRES", listOf(lower, obs, title)), "two cases and no exact one is two")
        assertEquals(listOf(lower), Feed.named("fires", listOf(lower, upper, title)), "exact, whichever case is wanted")
        assertEquals(emptyList(), Feed.named("FIRES", listOf(obs)))
        assertEquals(emptyList(), Feed.named("FIRES", emptyList()))
    }

    @Test
    fun `a letter that only looks like another in some locale or table is no case of it`() {
        val dotless = Feed("tak-8443-ssl-f\u0131res", "f\u0131res")
        val longS = Feed("tak-8443-ssl-fire\u017F", "fire\u017F")
        val dotted = Feed("tak-8443-ssl-F\u0130RES", "F\u0130RES")
        assertEquals(emptyList(), Feed.named("FIRES", listOf(dotless, longS, dotted)))
        assertEquals(listOf(obs), Feed.named("obs", listOf(obs, dotted)))
    }

    @Test
    fun `the Kelvin and Angstrom signs are no case of k and a-ring, but o-umlaut has its cases`() {
        val kelvin = Feed("tak-8443-ssl-\u212Anow", "\u212Anow")
        val angstrom = Feed("tak-8443-ssl-\u212Bs", "\u212Bs")
        assertEquals(emptyList(), Feed.named("know", listOf(kelvin)))
        assertEquals(emptyList(), Feed.named("KNOW", listOf(kelvin)))
        assertEquals(emptyList(), Feed.named("\u00E5s", listOf(angstrom)))
        assertEquals(emptyList(), Feed.named("\u00C5S", listOf(angstrom)))
        assertEquals(listOf(kelvin), Feed.named("\u212Anow", listOf(kelvin)), "exact still finds it")
        val work = Feed("tak-8443-ssl-ty\u00F6", "ty\u00F6")
        assertEquals(listOf(work), Feed.named("TY\u00D6", listOf(kelvin, work)))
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
