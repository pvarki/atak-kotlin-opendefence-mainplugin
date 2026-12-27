package fi.opendefence.atak.main.core.send

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FeedReadsTest {
    private val server = "tak.localhost:8089:ssl"
    private val probe = "2a8951a5-54bc-4ea0-91f1-0fb62c5f59fe"
    private val patrol = "5ecc37dc-c31b-46a3-a631-4653ed3b63b0"
    private val recon = "e2a7764e-4be7-464f-b3d6-2793e85e3ca0"
    private val readOnlyRole = "MISSION_READONLY_SUBSCRIBER"

    // An open feed list from TAK Server 5.8, as FeedAnswers in `:app` reads it.
    private val listed =
        listOf(
            FeedFacts("ODMAIN-PROBE-20261018T080841Z", probe, "public", false),
            FeedFacts("PATROL-NORTH", patrol, "public", false),
            FeedFacts("RECON", recon, "public", false),
        )

    private fun directory(
        vararg facts: FeedFacts,
        known: Set<String> = setOf("RECON"),
    ) = FeedDirectory.of(server, facts.toList(), facts.size, known)

    @Test
    fun `TAK's open feeds are listed with their names and guids, in its order`() {
        val d = FeedDirectory.of(server, listed, 3, setOf("RECON"))
        assertEquals(listOf("ODMAIN-PROBE-20261018T080841Z", "PATROL-NORTH", "RECON"), d.feeds.map { it.name })
        assertEquals(listOf(probe, patrol, recon), d.feeds.map { it.guid })
        assertEquals(setOf(server), d.feeds.mapTo(HashSet()) { it.server })
        assertEquals(0 to 0, d.refused to d.notRead)
        assertEquals("ListedFeed", d.feeds.first().toString(), "never its name or guid")
    }

    @Test
    fun `an entry is refused for a guid not canonical, a name NetText refuses, or a feed not open and public`() {
        val ok = listed[1]
        listOf(
            ok.copy(guid = patrol.uppercase()),
            ok.copy(guid = "1-1-1-1-1"),
            ok.copy(guid = "{$patrol}"),
            ok.copy(guid = patrol.drop(1)),
            ok.copy(guid = patrol + "0"),
            ok.copy(guid = " $patrol"),
            ok.copy(guid = patrol.replace('5', '٥')),
            ok.copy(guid = null),
            ok.copy(name = null),
            ok.copy(name = "rec on"),
            ok.copy(name = "ОВS"),
            ok.copy(name = "PATROL‮"),
            ok.copy(tool = "vbm"),
            ok.copy(tool = null),
            ok.copy(passwordProtected = true),
            ok.copy(passwordProtected = null),
        ).forEach { facts ->
            val d = directory(facts)
            assertTrue(d.feeds.isEmpty(), facts.toString())
            assertEquals(1, d.refused)
        }
    }

    @Test
    fun `a guid or a name given twice drops every copy, and a refused entry drops none`() {
        val twice = directory(listed[1], listed[2].copy(guid = patrol), listed[0])
        assertEquals(listOf(probe), twice.feeds.map { it.guid })
        assertEquals(2, twice.refused)
        val alike = directory(listed[1], listed[0].copy(name = "patrol-north"), listed[2], known = emptySet())
        assertEquals(listOf("RECON"), alike.feeds.map { it.name }, "names that fold alike")
        val lookalike = directory(listed[2], listed[0].copy(name = "recon"))
        assertEquals(listOf("RECON"), lookalike.feeds.map { it.name }, "a lookalike of a known feed is refused, the feed stays")
    }

    @Test
    fun `only the first 256 entries are read`() {
        val many = List(300) { FeedFacts("F$it", "00000000-0000-0000-0000-%012d".format(it), "public", false) }
        val d = FeedDirectory.of(server, many, 1_000, emptySet())
        assertEquals(FeedDirectory.MAX_READ, d.feeds.size)
        assertEquals(1_000 - FeedDirectory.MAX_READ, d.notRead)
    }

    @Test
    fun `a feed whose default role is read-only is marked so, and one with any other role or none is not`() {
        val d = directory(listed[0].copy(defaultRole = readOnlyRole), listed[1].copy(defaultRole = "MISSION_SUBSCRIBER"), listed[2])
        assertEquals(listOf(true, false, false), d.feeds.map { it.readOnly })
        listOf("mission_readonly_subscriber", "$readOnlyRole ", "MISSION_OWNER", "").forEach {
            assertFalse(directory(listed[1].copy(defaultRole = it)).feeds.single().readOnly, it)
        }
    }

    @Test
    fun `the list tells an open feed, a read-only one, one only an invitation lets in, and one it cannot tell`() {
        val whole = directory(listed[1], listed[2].copy(defaultRole = readOnlyRole), known = emptySet())
        assertEquals(FeedAccess.OPEN, whole.access("PATROL-NORTH"))
        assertEquals(FeedAccess.READ_ONLY, whole.access("RECON"))
        assertEquals(FeedAccess.INVITE_ONLY, whole.access("1K CMD"), "not on a list read whole, none refused")
        assertEquals(FeedAccess.UNKNOWN, whole.access("recon"), "a lookalike of a listed feed")
        val part = FeedDirectory.of(server, listOf(listed[1]), 300, emptySet())
        assertEquals(FeedAccess.OPEN, part.access("PATROL-NORTH"))
        assertEquals(FeedAccess.UNKNOWN, part.access("1K CMD"), "a list not read whole may hold it")
        val refused = directory(listed[1], listed[2].copy(tool = "vbm"), known = emptySet())
        assertEquals(FeedAccess.UNKNOWN, refused.access("1K CMD"), "a refused entry may be it")
    }

    @Test
    fun `my feeds are those I subscribe to, the admin names, Data Sync writes or a notice named`() {
        val d = FeedDirectory.of(server, listed, 3, emptySet())

        fun mine(
            subscribed: Set<String> = emptySet(),
            setup: List<String> = emptyList(),
            writable: List<Feed> = emptyList(),
            noticed: Set<String> = emptySet(),
        ) = d.mine(subscribed, setup, writable, noticed).map { it.name }
        assertEquals(emptyList(), mine(), "readable is not mine, an admin's phone too")
        assertEquals(listOf("PATROL-NORTH"), mine(subscribed = setOf(patrol)))
        assertEquals(listOf("RECON"), mine(setup = listOf("recon")), "the admin's names, regardless of case")
        assertEquals(listOf("RECON"), mine(writable = listOf(Feed("tak.localhost-8089-ssl-RECON", "RECON"))))
        assertEquals(emptyList(), mine(writable = listOf(Feed("other-8089-ssl-RECON", "RECON"))), "Data Sync's feed on another host")
        assertEquals(listOf("RECON"), mine(noticed = setOf("RECON")))
        assertEquals(emptyList(), mine(noticed = setOf("recon")), "a notice names a feed exactly")
    }

    @Test
    fun `TAK's status says how a read went, and only a missing server or answer stops a round`() {
        val body = byteArrayOf(1)
        assertEquals(ReadOutcome.OK, ReadOutcome.of(200, body))
        assertEquals(ReadOutcome.MALFORMED, ReadOutcome.of(200, null), "TAK's controller failed")
        assertEquals(ReadOutcome.MALFORMED, ReadOutcome.of(200, ByteArray(0)))
        assertEquals(ReadOutcome.OVER_CAP, ReadOutcome.of(-1, null))
        assertEquals(listOf(ReadOutcome.REFUSED, ReadOutcome.REFUSED), listOf(401, 403).map { ReadOutcome.of(it, body) })
        assertEquals(ReadOutcome.NOT_FOUND, ReadOutcome.of(404, null))
        assertEquals(ReadOutcome.GONE, ReadOutcome.of(410, null))
        assertEquals(ReadOutcome.FAILED, ReadOutcome.of(500, body))
        assertEquals(setOf(ReadOutcome.NO_SERVER, ReadOutcome.NO_ANSWER), ReadOutcome.entries.filter { it.stopsRound }.toSet())
        assertEquals(setOf(ReadOutcome.NOT_FOUND, ReadOutcome.GONE), ReadOutcome.entries.filter { it.feedGone }.toSet())
    }

    @Test
    fun `the subscriber list finds this device exactly, and refuses a list not as TAK writes it`() {
        val subscribers = listOf("ODMAINADM-probe", "ODMAINB-probe", "ODMAINC-probe")
        assertEquals(true, FeedSubscribers.has(subscribers, 3, "ODMAINB-probe"))
        assertEquals(false, FeedSubscribers.has(subscribers, 3, "odmainb-probe"), "as TAK compares")
        assertEquals(false, FeedSubscribers.has(emptyList(), 0, "ODMAINB-probe"))
        assertNull(FeedSubscribers.has(subscribers + null, 4, "ODMAINB-probe"), "an entry not a string")
        assertNull(FeedSubscribers.has(listOf("x".repeat(129)), 1, "x"))
        assertNull(FeedSubscribers.has(subscribers, FeedSubscribers.MAX + 1, "ODMAINB-probe"))
        assertFalse(FeedSubscribers.has(listOf("x".repeat(128)), 1, "y")!!)
    }
}
