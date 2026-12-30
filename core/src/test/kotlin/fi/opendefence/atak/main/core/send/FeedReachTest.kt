package fi.opendefence.atak.main.core.send

import kotlin.test.Test
import kotlin.test.assertEquals

class FeedReachTest {
    private val server = "tak.localhost:8443:ssl"
    private val obs = Feed("tak.localhost-8443-ssl-OBS", "OBS")
    private val log = Feed("tak.localhost-8443-ssl-LOG", "LOG")
    private val other = Feed("other.localhost-8443-ssl-OBS", "OBS")
    private var down = emptySet<Feed>() // the feeds whose server is down
    private val reach = FeedReach { it !in down }

    @Test
    fun `no send went unconfirmed, so no feed is left`() {
        assertEquals(emptySet(), reach.left(listOf(obs, log)))
    }

    @Test
    fun `an unconfirmed send marks its feed, and no other`() {
        reach.unconfirmed(obs)
        assertEquals(setOf(obs), reach.left(listOf(obs, log)))
        reach.unconfirmed(log)
        assertEquals(setOf(obs, log), reach.left(listOf(obs, log)))
        reach.unconfirmed(obs)
        assertEquals(setOf(obs, log), reach.left(listOf(obs, log)), "marked again: still one mark")
    }

    @Test
    fun `a send to a feed whose server is down marks nothing, as another server's being up proves nothing`() {
        down = setOf(obs)
        reach.unconfirmed(obs)
        assertEquals(emptySet(), reach.left(listOf(obs, log)))
        reach.unconfirmed(log)
        assertEquals(setOf(log), reach.left(listOf(obs, log)))
    }

    @Test
    fun `any notice from the feed clears it`() {
        reach.unconfirmed(obs)
        reach.unconfirmed(log)
        reach.noticed(server, "OBS")
        assertEquals(setOf(log), reach.left(listOf(obs, log)), "OBS clear, LOG not")
        reach.noticed(server, "LOG")
        assertEquals(emptySet(), reach.left(listOf(obs, log)))
        assertEquals(emptySet(), reach.left(listOf(obs, log)), "stays clear")
    }

    @Test
    fun `a notice from another feed or another server clears nothing`() {
        reach.unconfirmed(obs)
        reach.noticed(server, "RECON")
        reach.noticed(server, "obs")
        reach.noticed("elsewhere.localhost:8443:ssl", "OBS")
        assertEquals(setOf(obs), reach.left(listOf(obs)))
        reach.noticed("other.localhost:8443:ssl", "OBS")
        assertEquals(setOf(obs), reach.left(listOf(obs)), "the same name on another server")
    }

    @Test
    fun `feeds of one name on two servers are told apart`() {
        reach.unconfirmed(obs)
        reach.unconfirmed(other)
        reach.noticed("other.localhost:8443:ssl", "OBS")
        assertEquals(setOf(obs), reach.left(listOf(obs, other)))
    }

    @Test
    fun `a feed no longer among the contacts drops out, and is left again when it comes back`() {
        reach.unconfirmed(obs)
        reach.unconfirmed(log)
        assertEquals(setOf(log), reach.left(listOf(log, other)), "OBS is no contact, other was never marked")
        assertEquals(emptySet(), reach.left(emptyList()))
        assertEquals(setOf(obs, log), reach.left(listOf(obs, log)), "Data Sync lists it again before any notice")
    }

    @Test
    fun `the oldest marks go past the most that are kept`() {
        val feeds = (0..FEEDS).map { Feed("tak.localhost-8443-ssl-F%03d".format(it), "F%03d".format(it)) }
        feeds.forEach(reach::unconfirmed)
        assertEquals(feeds.drop(1).toSet(), reach.left(feeds), "the first, marked longest ago, is forgotten")
        reach.unconfirmed(feeds[1])
        reach.unconfirmed(feeds[0])
        assertEquals(feeds.toSet() - feeds[2], reach.left(feeds), "a mark made again is new")
    }

    private companion object {
        const val FEEDS = 64 // one past what is kept
    }
}
