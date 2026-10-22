package fi.opendefence.atak.main.core.send

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class FollowCheckTest {
    private val server = "tak.localhost:8089:ssl"

    private fun guid(name: String) = "00000000-0000-0000-0000-%012d".format(name.hashCode().toLong() and 0xFFFFFFFF)

    private fun list(
        vararg names: String,
        total: Int = names.size,
    ) = FeedDirectory.of(server, names.map { FeedFacts(it, guid(it), "public", false) }, total, emptySet())

    private fun followed(vararg names: String) = names.map { FollowedFeed(it, null, false) }

    private fun states(check: FollowCheck) = check.rows.map { it.state }

    @Test
    fun `a feed is subscribed when Data Sync lists it, or TAK says this device is in it`() {
        val feeds = followed("OBS", "RECON", "1K INT", "1K CMD")
        val directory = list("OBS", "RECON", "1K INT")
        val writable = listOf(Feed("tak.localhost-8089-ssl-OBS", "OBS"))
        val check = FollowCheck(feeds, directory, writable, true, mapOf(guid("RECON") to true, guid("1K INT") to false))
        assertEquals(listOf(Following.SUBSCRIBED, Following.SUBSCRIBED, Following.NOT_SUBSCRIBED, Following.INVITE_ONLY), states(check))
        assertEquals(1, check.missing)
        assertEquals(FeedsNudge.NOT_SUBSCRIBED, check.nudge)
        assertEquals(feeds, check.rows.map { it.feed })
        val stale = FollowCheck(feeds, directory, writable, true, mapOf(guid("1K INT") to true))
        assertEquals(Following.SUBSCRIBED, stale.rows[2].state, "TAK's word, even after a leave in Data Sync")
    }

    @Test
    fun `what is not known yet is never called missing`() {
        val feeds = followed("OBS", "RECON", "1K CMD")
        val writable = listOf(Feed("tak.localhost-8089-ssl-OBS", "OBS"))
        val before = FollowCheck(feeds, null, writable, true, emptyMap())
        assertEquals(listOf(Following.SUBSCRIBED, Following.UNKNOWN, Following.UNKNOWN), states(before), "no feed list yet")
        assertNull(before.nudge)
        val unchecked = FollowCheck(feeds, list("OBS", "RECON"), emptyList(), true, emptyMap())
        assertEquals(listOf(Following.UNKNOWN, Following.UNKNOWN, Following.INVITE_ONLY), states(unchecked), "no subscription answer yet")
        assertEquals(0, unchecked.missing)
        assertNull(unchecked.nudge, "an invitation-only feed is no reason for the line")
        val part = FollowCheck(feeds, list("OBS", "RECON", total = 300), emptyList(), true, emptyMap())
        assertEquals(Following.UNKNOWN, part.rows[2].state, "a list not read whole may hold it")
    }

    @Test
    fun `a feed the list refused may be open, so it is not invitation-only`() {
        val feeds = followed("OBS", "RECON")
        val pair = list("OBS", "Obs", "RECON")
        assertEquals(2, pair.refused)
        val check = FollowCheck(feeds, pair, emptyList(), true, mapOf(guid("RECON") to false))
        assertEquals(listOf(Following.UNKNOWN, Following.NOT_SUBSCRIBED), states(check), "a lookalike pair on the server")
        val closed = FeedDirectory.of(server, listOf(FeedFacts("OBS", guid("OBS"), "public", true)), 1, emptySet())
        assertEquals(Following.UNKNOWN, FollowCheck(feeds, closed, emptyList(), true, emptyMap()).rows[0].state, "one with a password")
        val alike = FollowCheck(followed("recon"), list("RECON"), emptyList(), true, emptyMap())
        assertEquals(Following.UNKNOWN, alike.rows[0].state, "a lookalike listed, so not invitation-only for that")
    }

    @Test
    fun `names compare exactly, on the server the list came from`() {
        val feeds = followed("OBS", "RECON")
        val directory = list("OBS", "recon")
        val other = listOf(Feed("tak.other-8089-ssl-OBS", "OBS"), Feed("tak.localhost-8089-ssl-RECON", "RECON"))
        val check = FollowCheck(feeds, directory, other, true, mapOf(guid("OBS") to false, guid("recon") to true))
        assertEquals(
            listOf(Following.NOT_SUBSCRIBED, Following.SUBSCRIBED),
            states(check),
            "another server's OBS; RECON unlisted, but written",
        )
        val looks = listOf(Feed("tak.localhost-8089-ssl-\u041E\u0412\u0405", "\u041E\u0412\u0405"), Feed("obs", "obs"))
        assertEquals(Following.NOT_SUBSCRIBED, FollowCheck(feeds, directory, looks, true, mapOf(guid("OBS") to false)).rows[0].state)
        val bare = listOf(Feed("OBS", "OBS"))
        assertEquals(Following.SUBSCRIBED, FollowCheck(feeds, directory, bare, true, emptyMap()).rows[0].state, "no host shown")
    }

    @Test
    fun `with Data Sync off the line says so, once a list was read, for a unit with feeds`() {
        val feeds = followed("RECON")
        val directory = list("RECON")
        assertEquals(FeedsNudge.DATA_SYNC_OFF, FollowCheck(feeds, directory, emptyList(), false, mapOf(guid("RECON") to true)).nudge)
        val before = FollowCheck(feeds, null, emptyList(), false, emptyMap())
        assertNull(before.nudge, "no list yet")
        assertFalse(before.dataSync, "the sheet says so all the same")
        assertNull(FollowCheck(emptyList(), directory, emptyList(), false, emptyMap()).nudge, "no feeds to follow")
        assertNull(FollowCheck(feeds, directory, emptyList(), true, mapOf(guid("RECON") to true)).nudge, "all subscribed")
    }

    @Test
    fun `a check and its rows show counts only`() {
        val check = FollowCheck(followed("1K INT", "1K CMD"), list("1K INT"), emptyList(), true, mapOf(guid("1K INT") to false))
        assertEquals("FollowCheck(2 feeds: 0 subscribed, 1 not_subscribed, 1 invite_only, 0 unknown; NOT_SUBSCRIBED)", check.toString())
        assertFalse("1K" in check.toString())
        assertEquals(listOf("FollowRow(NOT_SUBSCRIBED)", "FollowRow(INVITE_ONLY)"), check.rows.map { it.toString() })
    }
}
