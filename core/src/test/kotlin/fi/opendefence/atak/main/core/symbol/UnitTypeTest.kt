package fi.opendefence.atak.main.core.symbol

import fi.opendefence.atak.main.core.config.ConfigText
import fi.opendefence.atak.main.core.symbol.UnitType.AIR_DEFENCE
import fi.opendefence.atak.main.core.symbol.UnitType.ANTI_ARMOUR
import fi.opendefence.atak.main.core.symbol.UnitType.ENGINEER
import fi.opendefence.atak.main.core.symbol.UnitType.FIRE_OBSERVER
import fi.opendefence.atak.main.core.symbol.UnitType.HEADQUARTERS
import fi.opendefence.atak.main.core.symbol.UnitType.INFANTRY
import fi.opendefence.atak.main.core.symbol.UnitType.MAINTENANCE
import fi.opendefence.atak.main.core.symbol.UnitType.MECHANISED_INFANTRY
import fi.opendefence.atak.main.core.symbol.UnitType.MEDICAL
import fi.opendefence.atak.main.core.symbol.UnitType.MORTAR
import fi.opendefence.atak.main.core.symbol.UnitType.MOTORISED_INFANTRY
import fi.opendefence.atak.main.core.symbol.UnitType.QUARTERMASTER
import fi.opendefence.atak.main.core.symbol.UnitType.RECONNAISSANCE
import fi.opendefence.atak.main.core.symbol.UnitType.SIGNAL
import fi.opendefence.atak.main.core.symbol.UnitType.SUPPLY
import fi.opendefence.atak.main.core.symbol.UnitType.SUSTAINMENT
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class UnitTypeTest {
    @Test
    fun `twelve common types come first`() =
        assertEquals(
            listOf(
                INFANTRY,
                RECONNAISSANCE,
                ANTI_ARMOUR,
                ENGINEER,
                SIGNAL,
                HEADQUARTERS,
                MORTAR,
                MEDICAL,
                MAINTENANCE,
                SUPPLY,
                MECHANISED_INFANTRY,
                FIRE_OBSERVER,
            ),
            UnitType.COMMON,
        )

    @Test
    fun `every type is a friendly land unit ODMain draws, once, with a label in English and Finnish`() {
        val codes = UnitType.entries.map { it.entity }
        assertEquals(codes.size, codes.toSet().size)
        UnitType.entries.forEach {
            assertEquals(it.symbol(Echelon.NONE), parseSidc(it.symbol(Echelon.NONE).sidc), it.name)
            assertTrue(ConfigText.isLabel(it.label) && ConfigText.isLabel(it.finnishLabel), it.name)
        }
        assertEquals(MilSymbol(Identity.FRIEND, SymbolSet.LAND_UNIT, "130800", Echelon.PLATOON), MORTAR.symbol(Echelon.PLATOON))
        assertEquals("Command" to "Johto", HEADQUARTERS.label to HEADQUARTERS.finnishLabel, "the tile says what the unit does")
    }

    // Each code was checked in ATAK's 2525D table (msd.txt, symbol set 10); a change needs the same check.
    @Test
    fun `the codes are pinned`() =
        assertEquals(
            "121100 121300 120400 140700 111000 110000 130800 161300 161100 161700 121102 130400 130100 130300 120500 121104 " +
                "121500 121900 160600 162900 161800 160400 163600 130900 141200 141700 140100 140800 150500",
            UnitType.entries.joinToString(" ") { it.entity },
        )

    @Test
    fun `Finnish words find their types`() {
        val pinned =
            mapOf(
                "jalkaväki" to INFANTRY,
                "jääkäri" to INFANTRY,
                "jääk" to INFANTRY,
                "jaak" to INFANTRY,
                "kranaatinheitin" to MORTAR,
                "krh" to MORTAR,
                "tiedustelu" to RECONNAISSANCE,
                "tied" to RECONNAISSANCE,
                "panssarintorjunta" to ANTI_ARMOUR,
                "pst" to ANTI_ARMOUR,
                "viesti" to SIGNAL,
                "vies" to SIGNAL,
                "tulenjohto" to FIRE_OBSERVER,
                "lääkintä" to MEDICAL,
                "lääk" to MEDICAL,
                "korjaus" to MAINTENANCE,
                "korj" to MAINTENANCE,
                "pioneeri" to ENGINEER,
                "pion" to ENGINEER,
                "ilmatorjunta" to AIR_DEFENCE,
                "esik" to HEADQUARTERS,
                "johto" to HEADQUARTERS,
            )
        pinned.forEach { (query, type) -> assertEquals(listOf(type), UnitType.search(query), query) }
        assertEquals(listOf(SUPPLY, SUSTAINMENT, QUARTERMASTER), UnitType.search("huolto"), "supply, sustainment, then huoltopalvelu")
    }

    @Test
    fun `English words find their types, whatever the case and punctuation`() {
        assertEquals(listOf(RECONNAISSANCE), UnitType.search("recon"))
        assertEquals(listOf(INFANTRY, MECHANISED_INFANTRY, MOTORISED_INFANTRY), UnitType.search("inf"))
        assertEquals(listOf(MECHANISED_INFANTRY), UnitType.search("Mech. inf"))
        assertEquals(listOf(ENGINEER), UnitType.search("  ENGINEER "))
        assertEquals(listOf(ANTI_ARMOUR), UnitType.search("anti-tank"))
    }

    @Test
    fun `a query too short, too long or matching nothing finds none`() {
        listOf("j", " i ", "", "x".repeat(41), "zzz", "inf zzz", "..").forEach {
            assertEquals(emptyList(), UnitType.search(it), it)
        }
    }
}
