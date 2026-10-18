package fi.opendefence.atak.main.core.item

import fi.opendefence.atak.main.core.send.Roles
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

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
    fun `ignores unknown keys`() = assertEquals(full, OdmainDetail.decodeObservation(OdmainDetail.encode(full) + ("future" to "x")))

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
}
