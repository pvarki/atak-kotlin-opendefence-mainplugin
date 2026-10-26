package fi.opendefence.atak.main.core.item

import fi.opendefence.atak.main.core.relevance.Freshness
import fi.opendefence.atak.main.core.relevance.freshness
import fi.opendefence.atak.main.core.relevance.lifetimeMs
import fi.opendefence.atak.main.core.send.Roles
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

/** Fixtures for the `<__odmain>` detail in the wire contract, `contract/README.md`. */
class OdmainDetailTest {
    private val full = Observation(count = 12, activity = Activity.DIGGING_IN, heading = 270, owner = "OMEGA", unit = "coy2-p1")

    @Test
    fun `encodes the wire contract`() =
        assertEquals(
            mapOf("v" to "1", "k" to "obs", "n" to "12", "a" to "dig", "h" to "270", "o" to "OMEGA", "u" to "coy2-p1"),
            OdmainDetail.encode(full),
        )

    @Test
    fun `an empty observation carries only version and kind`() =
        assertEquals(mapOf("v" to "1", "k" to "obs"), OdmainDetail.encode(Observation()))

    @Test
    fun `round-trips every activity and the range limits`() {
        Activity.entries.forEach { activity ->
            listOf(Observation(1, activity, 0), Observation(999, activity, 359), Observation()).forEach {
                assertEquals(it, OdmainDetail.decodeObservation(OdmainDetail.encode(it)))
            }
        }
    }

    @Test
    fun `the observation keys are exactly what encode writes and decode reads`() {
        val encoded = OdmainDetail.encode(full)
        assertEquals(OdmainDetail.OBSERVATION_KEYS, encoded.keys.toList())
        OdmainDetail.OBSERVATION_KEYS.forEach { assertNotEquals(full, OdmainDetail.decodeObservation(encoded - it), it) }
        assertEquals(OdmainDetail.OBSERVATION, encoded["k"])
    }

    @Test
    fun `ignores unknown keys`() = assertEquals(full, OdmainDetail.decodeObservation(OdmainDetail.encode(full) + ("future" to "x")))

    @Test
    fun `a request or an answer is told apart, to be ignored quietly`() {
        listOf(mapOf("k" to "req"), mapOf("v" to "1", "k" to "ans", "id" to "a")).forEach {
            assertEquals(true, OdmainDetail.isRequestOrAnswer(it), "$it")
            assertNull(OdmainDetail.decodeObservation(it))
        }
        listOf(OdmainDetail.encode(full), mapOf("k" to "REQ"), mapOf("v" to "1"), emptyMap()).forEach {
            assertEquals(false, OdmainDetail.isRequestOrAnswer(it), "$it")
        }
    }

    @Test
    fun `rejects malformed details`() {
        val good = OdmainDetail.encode(full)
        val bad =
            listOf(
                good - "v",
                good + ("v" to "2"),
                good + ("k" to "req"),
                good - "k",
                good + ("n" to "0"),
                good + ("n" to "1000"),
                good + ("n" to "-1"),
                good + ("n" to "+5"),
                good + ("n" to " 5"),
                good + ("n" to "5e1"),
                good + ("n" to ""),
                good + ("a" to "MOV"),
                good + ("a" to "attack"),
                good + ("h" to "360"),
                good + ("h" to "1.5"),
                good + ("h" to "٣"), // a non-ASCII digit
                good + ("o" to ""),
                good + ("o" to "x".repeat(25)),
                good + ("o" to "bad\u202Eowner"), // bidi override
                good + ("u" to "has space"),
                good + ("u" to ""),
                good + ("x" to "y".repeat(65)),
                good + (1..12).associate { "extra$it" to "x" },
            )
        bad.forEach { assertNull(OdmainDetail.decodeObservation(it), it.toString()) }
    }

    @Test
    fun `observations refuse out-of-range values`() {
        assertFailsWith<IllegalArgumentException> { Observation(count = 0) }
        assertFailsWith<IllegalArgumentException> { Observation(heading = 360) }
        assertFailsWith<IllegalArgumentException> { Observation(owner = "bell\u0007") }
        assertFailsWith<IllegalArgumentException> { Observation(unit = "no/slash") }
    }

    @Test
    fun `r names the roles a copy was sent to, comma-separated, each once`() {
        assertEquals("HQ", OdmainDetail.encodeRoles(listOf("HQ")))
        assertEquals("HQ,Team Lead", OdmainDetail.encodeRoles(listOf("HQ", "Team Lead")))
        assertEquals(listOf("HQ", "Medic"), OdmainDetail.decodeRoles("HQ,Medic"))
        assertEquals(Roles.ATAK, OdmainDetail.decodeRoles(OdmainDetail.encodeRoles(Roles.ATAK)))
        assertEquals(full, OdmainDetail.decodeObservation(OdmainDetail.encode(full) + ("r" to "HQ,Forward Observer")), "not the mark's own")
    }

    @Test
    fun `r with anything but known roles, each once, is dropped alone, never the mark`() {
        val bad = listOf("", "hq", "HQ,", ",HQ", "HQ,HQ", " HQ", "HQ, Medic", "HQ;Medic", "Team Member", "Commander", "HQ\u202E")
        bad.forEach {
            assertNull(OdmainDetail.decodeRoles(it), it)
            assertEquals(full, OdmainDetail.decodeObservation(OdmainDetail.encode(full) + ("r" to it)), it)
        }
        assertFailsWith<IllegalArgumentException> { OdmainDetail.encodeRoles(emptyList()) }
        assertFailsWith<IllegalArgumentException> { OdmainDetail.encodeRoles(listOf("HQ", "HQ")) }
        assertFailsWith<IllegalArgumentException> { OdmainDetail.encodeRoles(listOf("Team Member")) }
    }

    // A copy's CoT time, 2026-10-20T10:00:00Z, and the placing times its `t` may give.
    private val time = 1_792_490_400_000L

    @Test
    fun `t carries the placing time in whole epoch seconds`() {
        assertEquals("1792490400", OdmainDetail.encodePlaced(time))
        assertEquals("1792490400", OdmainDetail.encodePlaced(time + 999))
        assertEquals(time - 1_200_000, OdmainDetail.decodePlaced("1792489200", time), "20 min before the send")
        assertEquals(full, OdmainDetail.decodeObservation(OdmainDetail.encode(full) + ("t" to "1792489200")), "not the mark's own")
        assertFailsWith<IllegalArgumentException> { OdmainDetail.encodePlaced(-1) }
    }

    @Test
    fun `t is valid from 30 days before the CoT time to 60 s after it`() {
        listOf("1792490400", "1789898400", "1792490460", "01792490400").forEach {
            assertEquals(it.toLong() * 1000, OdmainDetail.decodePlaced(it, time), it)
        }
    }

    @Test
    fun `t with anything else is dropped alone, never the mark`() {
        val bad =
            listOf(
                "",
                "1789898399", // 30 days and 1 s before
                "1792490461", // 61 s after
                "1792490400000", // milliseconds
                "-1792490400",
                "+1792490400",
                " 1792490400",
                "1792490400 ",
                "1792490400.0",
                "1.79249e9",
                "0x6AD73BA0",
                "١٧٩٢٤٩٠٤٠٠", // non-ASCII digits
                "2026-10-20T10:00:00Z",
                "9".repeat(64),
            )
        bad.forEach {
            assertNull(OdmainDetail.decodePlaced(it, time), it)
            assertEquals(full, OdmainDetail.decodeObservation(OdmainDetail.encode(full) + ("t" to it)), it)
        }
    }

    @Test
    fun `t near the ends of time is dropped, never thrown`() {
        assertNull(OdmainDetail.decodePlaced("1", Long.MIN_VALUE))
        assertNull(OdmainDetail.decodePlaced("999999999999", Long.MAX_VALUE))
        assertNull(OdmainDetail.carried("1", Long.MIN_VALUE))
    }

    @Test
    fun `a copy carries the kept t, never later than its CoT time`() {
        assertEquals(time - 1_200_000, OdmainDetail.carried("1792489200", time))
        assertEquals(time, OdmainDetail.carried("1792490999", time), "a clock that ran ahead")
        listOf("", "abc", "-1", "1792490400000").forEach { assertNull(OdmainDetail.carried(it, time), it) }
    }

    @Test
    fun `a t kept past 30 days goes out a minute inside the window, so it still reads stale`() {
        val day = 86_400_000L
        val carried = OdmainDetail.carried("1789812000", time) // 31 days before
        assertEquals(time - 30 * day + 60_000, carried)
        val sent = OdmainDetail.encodePlaced(carried!!)
        assertEquals(carried, OdmainDetail.decodePlaced(sent, time + 59_000), "a relay stamped its CoT time 59 s later")
        assertEquals(Freshness.STALE, freshness(carried, time, lifetimeMs(168)), "the admin's longest choice")
    }

    @Test
    fun `a copy is seen at its t, never after its CoT time, else at its start or time`() {
        assertEquals(time - 1_200_000, OdmainDetail.seen(time - 1_200_000, time, time))
        assertEquals(time, OdmainDetail.seen(time + 60_000, time, time), "a sender's clock ahead never makes it newer")
        assertEquals(time - 5, OdmainDetail.seen(null, time - 5, time))
        assertEquals(time, OdmainDetail.seen(null, null, time))
        assertNull(OdmainDetail.seen(null, null, null))
    }
}
