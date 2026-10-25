package fi.opendefence.atak.main.core.item

import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.SymbolSet
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class DrawnTest {
    private val tanks = MilSymbol(Identity.HOSTILE, SymbolSet.LAND_EQUIPMENT, "120200", count = 3)
    private val observation = OdmainDetail.encode(Observation(count = 3, heading = 90, owner = "OMEGA"))
    private val fields = UnitModifiers.of(tanks, "T-72").toList() + ("Q" to "90")

    @Test
    fun `an unchanged copy draws the same`() {
        assertEquals(Drawn.of(observation, fields), Drawn.of(observation.toMap(), fields.toList()))
    }

    @Test
    fun `an equipment type changed alone draws anew`() {
        val retyped = UnitModifiers.of(tanks, "T-80").toList() + ("Q" to "90")
        assertEquals(observation, OdmainDetail.encode(Observation(count = 3, heading = 90, owner = "OMEGA")))
        assertNotEquals(Drawn.of(observation, fields), Drawn.of(observation, retyped))
    }

    @Test
    fun `a changed observation, count or direction draws anew`() {
        val moved = OdmainDetail.encode(Observation(count = 3, heading = 180, owner = "OMEGA"))
        assertNotEquals(Drawn.of(observation, fields), Drawn.of(moved, fields))
        assertNotEquals(Drawn.of(observation, fields), Drawn.of(observation, fields.dropLast(1) + ("Q" to "180")))
        assertNotEquals(Drawn.of(observation, fields), Drawn.of(observation, listOf("C" to "4") + fields.drop(1)))
    }

    @Test
    fun `a field another client set counts too`() {
        assertNotEquals(Drawn.of(observation, fields), Drawn.of(observation, fields + ("T" to "A1")))
    }

    @Test
    fun `a field not sent differs from one sent empty`() {
        assertNotEquals(Drawn.of(observation, listOf("V" to null)), Drawn.of(observation, listOf("V" to "")))
        assertNotEquals(Drawn.of(observation, listOf(null to "")), Drawn.of(observation, listOf("" to "")))
        assertNotEquals(Drawn.of(observation, emptyList()), Drawn.of(observation, listOf("V" to null)))
    }

    @Test
    fun `no two lists of fields read alike`() {
        assertNotEquals(Drawn.of(emptyMap(), listOf("H" to "ab", "V" to "c")), Drawn.of(emptyMap(), listOf("H" to "a", "V" to "bc")))
        assertNotEquals(Drawn.of(mapOf("o" to "A|"), emptyList()), Drawn.of(mapOf("o" to "A"), listOf("" to null)))
    }
}
