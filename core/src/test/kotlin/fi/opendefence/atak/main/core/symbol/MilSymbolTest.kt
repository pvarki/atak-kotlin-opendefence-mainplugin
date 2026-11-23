package fi.opendefence.atak.main.core.symbol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MilSymbolTest {
    private val infantry = MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, "121100", Echelon.PLATOON)
    private val tank = MilSymbol(Identity.HOSTILE, SymbolSet.LAND_EQUIPMENT, "120200")

    @Test
    fun `hostile infantry platoon matches the code ATAK drew for it`() {
        assertEquals("10061000141211000000", infantry.sidc)
        assertEquals("a-h-G-U-C-I", infantry.cotType)
    }

    @Test
    fun `status and indicators take digits 7 and 8`() {
        val hq = infantry.copy(status = Status.DESTROYED, indicators = setOf(HqTfDummy.HEADQUARTERS, HqTfDummy.TASK_FORCE))
        assertEquals("10061046141211000000", hq.sidc)
        assertEquals("10061010141211000000", infantry.copy(status = Status.ANTICIPATED).sidc)
    }

    @Test
    fun `cot falls back to the set when the entity is not mapped`() {
        assertEquals("a-u-G", MilSymbol(Identity.UNKNOWN, SymbolSet.LAND_UNIT, "000000").cotType)
        assertEquals("a-h-G-U", MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, "121105").cotType)
        assertEquals("a-h-A-M-F-Q", MilSymbol(Identity.HOSTILE, SymbolSet.AIR, "110300").cotType)
        assertEquals("a-u-A-M-H-Q", MilSymbol(Identity.UNKNOWN, SymbolSet.AIR, "110400").cotType, "a vertical-takeoff UAV")
        assertEquals("a-u-G", MilSymbol(Identity.UNKNOWN, SymbolSet.LAND_CIVILIAN, "110300").cotType)
    }

    @Test
    fun `a type is the symbol with its sector modifiers, without size, indicators or state`() {
        val hq = infantry.copy(status = Status.DESTROYED, indicators = setOf(HqTfDummy.HEADQUARTERS))
        assertEquals(MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, "121100"), hq.type)
        val tracked = hq.copy(sectors = setOf(SectorModifier.TRACKED))
        assertEquals(MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, "121100", sectors = setOf(SectorModifier.TRACKED)), tracked.type)
        val refugees = MilSymbol(Identity.NEUTRAL, SymbolSet.LAND_CIVILIAN, "110400", sectors = setOf(SectorModifier.REFUGEES))
        assertTrue(refugees.type != refugees.copy(sectors = emptySet()).type, "refugees and a civilian group are two favourites")
        assertEquals(tank, tank.copy(count = 3).type, "a count is never part of a type")
    }

    @Test
    fun `the size follows the set, an echelon on units and civilians and a count on equipment and air`() {
        assertEquals(Sizing.ECHELON, SymbolSet.LAND_UNIT.sizing)
        assertEquals(Sizing.ECHELON, SymbolSet.LAND_CIVILIAN.sizing)
        assertEquals(Sizing.COUNT, SymbolSet.LAND_EQUIPMENT.sizing)
        assertEquals(Sizing.COUNT, SymbolSet.AIR.sizing)
        assertEquals(Sizing.NONE, SymbolSet.CONTROL.sizing)
        assertEquals("10041100131104000000", MilSymbol(Identity.NEUTRAL, SymbolSet.LAND_CIVILIAN, "110400", Echelon.SECTION).sidc)
        assertEquals(tank.sidc, tank.copy(count = 999).sidc, "a count is not in the code")
        assertEquals(1, MilSymbol(Identity.HOSTILE, SymbolSet.AIR, "110300", count = 1).count)
        listOf(
            { MilSymbol(Identity.HOSTILE, SymbolSet.AIR, "110300", Echelon.SQUAD) },
            { MilSymbol(Identity.HOSTILE, SymbolSet.LAND_EQUIPMENT, "120200", Echelon.PLATOON) },
            { MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, "12110") },
            { infantry.copy(count = 3) },
            { MilSymbol(Identity.NEUTRAL, SymbolSet.LAND_CIVILIAN, "110400", count = 3) },
            { tank.copy(count = 0) },
            { tank.copy(count = 1000) },
            { tank.copy(indicators = setOf(HqTfDummy.HEADQUARTERS)) },
            { MilSymbol(Identity.NEUTRAL, SymbolSet.LAND_CIVILIAN, "110400", indicators = setOf(HqTfDummy.FEINT_DUMMY)) },
            { infantry.copy(sectors = setOf(SectorModifier.REFUGEES)) },
            { infantry.copy(sectors = setOf(SectorModifier.WHEELED, SectorModifier.TRACKED)) },
        ).forEach { assertFailsWith<IllegalArgumentException> { it() } }
        assertTrue(MilSymbol(Identity.HOSTILE, SymbolSet.AIR, "110300").isAirborne)
    }

    @Test
    fun `another set and entity drops what the new set cannot carry`() {
        val unit = infantry.copy(indicators = HqTfDummy.entries.toSet(), sectors = setOf(SectorModifier.ARMOURED, SectorModifier.TRACKED))
        val car = unit.withEntity(SymbolSet.LAND_EQUIPMENT, "160103")
        assertEquals(MilSymbol(Identity.HOSTILE, SymbolSet.LAND_EQUIPMENT, "160103", indicators = setOf(HqTfDummy.FEINT_DUMMY)), car)
        assertEquals(unit.copy(entity = "120500"), unit.withEntity(SymbolSet.LAND_UNIT, "120500"))
        val group = unit.withEntity(SymbolSet.LAND_CIVILIAN, "110400")
        assertEquals(MilSymbol(Identity.HOSTILE, SymbolSet.LAND_CIVILIAN, "110400", Echelon.PLATOON), group)
        val three = tank.copy(count = 3, sectors = setOf(SectorModifier.TRACKED_VEHICLE))
        assertEquals(MilSymbol(Identity.HOSTILE, SymbolSet.AIR, "110300", count = 3), three.withEntity(SymbolSet.AIR, "110300"))
        assertEquals(MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, "000000"), three.withEntity(SymbolSet.LAND_UNIT, "000000"))
    }

    @Test
    fun `an air symbol's count leads its title, and reads back off it`() {
        val drones = MilSymbol(Identity.HOSTILE, SymbolSet.AIR, "110300", count = 3)
        assertEquals("3× FPV", drones.titled("FPV"))
        assertEquals("FPV", drones.untitled("3× FPV"))
        assertEquals("FPV", drones.untitled("FPV"))
        assertEquals("FPV", drones.untitled("2× FPV"), "a count since changed")
        assertEquals("FPV", drones.copy(count = null).titled("FPV"))
        assertEquals("3× FPV", drones.copy(count = null).untitled("3× FPV"))
        val tanks = tank.copy(count = 3)
        assertEquals("T-72", tanks.titled("T-72"), "ATAK draws equipment's count as field C")
        assertEquals("3× T-72", tanks.untitled("3× T-72"))
    }

    @Test
    fun `a title's count is exactly what withCount writes`() {
        assertEquals("999× FPV", withCount("FPV", 999))
        assertEquals(999, titleCount("999× FPV"))
        assertEquals(1, titleCount("1× 2× FPV"))
        assertEquals("2× FPV", withoutCount("1× 2× FPV"))
        listOf("FPV", "× FPV", "0× FPV", "03× FPV", "+3× FPV", "-1× FPV", "1000× FPV", "3×FPV", "3 × FPV", "3x FPV", "").forEach {
            assertNull(titleCount(it), it)
            assertEquals(it, withoutCount(it))
        }
    }

    @Test
    fun `every symbol round-trips through its code`() {
        for (identity in Identity.entries) {
            for (set in SymbolSet.entries) {
                for (status in Status.entries) {
                    val echelons = if (set.sizing == Sizing.ECHELON) Echelon.entries else listOf(Echelon.NONE)
                    for (echelon in echelons) {
                        val entity = if (set == SymbolSet.CONTROL) "160100" else "121100"
                        val symbol = MilSymbol(identity, set, entity, echelon, status)
                        assertEquals(symbol, parseSidc(symbol.sidc))
                        assertEquals(symbol, parseSidc(toAtakForm(symbol.sidc, 11)), "as ATAK 5.6 keeps it")
                        val all = symbol.copy(indicators = set.indicators)
                        assertEquals(all, parseSidc(all.sidc))
                    }
                }
            }
        }
    }

    @Test
    fun `every allow-listed sector modifier round-trips, alone and with the other sector's`() {
        for (modifier in SectorModifier.entries) {
            val symbol = MilSymbol(Identity.HOSTILE, modifier.set, "110300", sectors = setOf(modifier))
            assertEquals(symbol, parseSidc(symbol.sidc), modifier.name)
            assertEquals(modifier.code, symbol.sidc.substring(modifier.sector.start, modifier.sector.start + 2))
            for (other in SectorModifier.entries.filter { it.set == modifier.set && it.sector != modifier.sector }) {
                val both = symbol.copy(sectors = setOf(modifier, other))
                assertEquals(both, parseSidc(both.sidc), "${modifier.name} ${other.name}")
            }
        }
    }

    @Test
    fun `codes ATAK draws with ODMain's modifiers read back`() {
        val read =
            mapOf(
                "10061501001202000000" to
                    MilSymbol(Identity.HOSTILE, SymbolSet.LAND_EQUIPMENT, "120200", indicators = setOf(HqTfDummy.FEINT_DUMMY)),
                "10061000151211000051" to infantry.copy(echelon = Echelon.COMPANY, sectors = setOf(SectorModifier.WHEELED)),
                "10061002141211000000" to infantry.copy(indicators = setOf(HqTfDummy.HEADQUARTERS)),
                "10061000141211000001" to infantry.copy(sectors = setOf(SectorModifier.AIRBORNE)),
                "10010100001103001800" to
                    MilSymbol(Identity.UNKNOWN, SymbolSet.AIR, "110300", sectors = setOf(SectorModifier.RECONNAISSANCE)),
                "10060100001104001608" to
                    MilSymbol(
                        Identity.HOSTILE,
                        SymbolSet.AIR,
                        "110400",
                        sectors = setOf(SectorModifier.JAMMER, SectorModifier.SHORT_RANGE),
                    ),
                "10041100131104000900" to
                    MilSymbol(
                        Identity.NEUTRAL,
                        SymbolSet.LAND_CIVILIAN,
                        "110400",
                        Echelon.SECTION,
                        sectors = setOf(SectorModifier.REFUGEES),
                    ),
                "10041100001104001401" to
                    MilSymbol(
                        Identity.NEUTRAL,
                        SymbolSet.LAND_CIVILIAN,
                        "110400",
                        sectors = setOf(SectorModifier.AID_ORGANISATION, SectorModifier.LEADER),
                    ),
                "10041000142000002000" to
                    MilSymbol(Identity.NEUTRAL, SymbolSet.LAND_UNIT, "200000", Echelon.PLATOON, sectors = setOf(SectorModifier.DOG)),
            )
        read.forEach { (code, symbol) ->
            assertEquals(symbol, parseSidc(code), code)
            assertEquals(code, symbol.sidc)
        }
    }

    @Test
    fun `a code reads alike in version 10 and 11`() {
        listOf(
            "10061000141211000000" to infantry,
            "11061000141211000000" to infantry,
            "10010100001103001800" to MilSymbol(Identity.UNKNOWN, SymbolSet.AIR, "110300", sectors = setOf(SectorModifier.RECONNAISSANCE)),
            "11010100001103001800" to MilSymbol(Identity.UNKNOWN, SymbolSet.AIR, "110300", sectors = setOf(SectorModifier.RECONNAISSANCE)),
        ).forEach { (code, symbol) ->
            assertEquals(symbol, parseSidc(code), code)
            assertEquals("10${code.substring(2)}", parseSidc(code)?.sidc, "ODMain keeps version 10")
        }
        assertEquals(parseSidc("10061000141211000000"), parseSidc("11061000141211000000"))
    }

    @Test
    fun `codes ODMain cannot draw are refused`() {
        val refused =
            listOf(
                "",
                "1006100014121100000", // 19 digits
                "1006100014121100000x", // not a digit
                "12061000141211000000", // version 12
                "13061000141211000000", // version 13, 2525E
                "11161000141211000000", // version 11, context 1, exercise
                "10161000141211000000", // context 1, exercise
                "10051000141211000000", // identity 5, suspect
                "10062500001101000000", // symbol set 25, a boundary line, not a point
                "10061020141211000000", // status 2
                "10061008141211000000", // indicators 8
                "10061000191211000000", // echelon 19
                "10061000141211000002", // sector 2 02, arctic: drawn, but not ODMain's
                "10061000141211000900", // sector 1 09, refugees: a civilian's, not a land unit's
                "10061000141211000058", // sector 1 58 in sector 2
                "10061500331202000000", // a tracked mobility amplifier, which ODMain leaves to sector 2
                "10011500001401000800", // sector 1 08, hijacked
                "10060100001103000111", // an air symbol's track link, sector 2 11 (downlinked)
                "10041500001401002000", // equipment's medevac, sector 1 20
                "10062500001603001600", // a control point with a sector modifier
                "10060102001103000000", // an air symbol with an HQ
                "10061504001202000000", // equipment with a task force
                "10041102001104000000", // a civilian group with an HQ
                "10011500111601030000", // equipment with an echelon
                "10010100121103000000", // air with an echelon
            )
        refused.forEach { assertNull(parseSidc(it), it) }
    }

    @Test
    fun `a symbol table entry takes the picker's identity and nothing else`() {
        assertEquals(infantry.copy(echelon = Echelon.NONE), fromSymbolTable("10031012161211001234", Identity.HOSTILE))
        assertNull(fromSymbolTable("10032500001101000000", Identity.HOSTILE)) // a control measure
        assertNull(fromSymbolTable("1003101216121100123", Identity.HOSTILE))
    }

    @Test
    fun `a symbol table entry keeps ODMain's version whatever version the table's code has`() {
        val plain = infantry.copy(echelon = Echelon.NONE)
        listOf("10", "11", "13", "15").forEach { version ->
            assertEquals(plain, fromSymbolTable("${version}031012161211001234", Identity.HOSTILE), version)
            assertEquals(plain.sidc, fromSymbolTable("${version}031012161211001234", Identity.HOSTILE)?.sidc, version)
            assertEquals(plain, fromSymbolTable("${version}0310121612110012340000000000", Identity.HOSTILE), version)
            assertEquals(plain.sidc, fromSymbolTable("${version}0310121612110012340000000000", Identity.HOSTILE)?.sidc, version)
        }
    }

    @Test
    fun `a symbol table entry in 2525E's 30 digits reads as its first 20`() {
        assertEquals(infantry.copy(echelon = Echelon.NONE), fromSymbolTable("100010000012110000000000000000", Identity.HOSTILE))
        assertNull(fromSymbolTable("10001000001211000000000000000", Identity.HOSTILE))
    }

    @Test
    fun `identity from any TAK client's type, checked against its code`() {
        val types =
            mapOf(
                "a-h-G-U-C-I" to Identity.HOSTILE,
                "a-s-G" to Identity.HOSTILE,
                "a-j-A" to Identity.HOSTILE,
                "a-k-G-E" to Identity.HOSTILE,
                "a-u-G" to Identity.UNKNOWN,
                "a-p-S" to Identity.UNKNOWN,
                "a-n-G" to Identity.NEUTRAL,
                "a-f-G-U-C" to Identity.FRIEND,
                "a-a-G" to Identity.FRIEND,
                "a-h" to Identity.HOSTILE,
            )
        types.forEach { (type, identity) -> assertEquals(identity, Identity.fromCotType(type), type) }
        listOf("", "a-", "a-o-G", "a-x-G", "a-hG", "b-m-p-s-m", "u-d-f", "A-h-G").forEach { assertNull(Identity.fromCotType(it), it) }
        assertEquals(Identity.HOSTILE, Identity.fromCotType("a-h-G-U-C-I", infantry.sidc))
        assertEquals(Identity.HOSTILE, Identity.fromCotType("b-m-p-s-m", "10062500001603000000"), "a control point tells by its code")
        assertEquals(Identity.UNKNOWN, Identity.fromCotType("b-m-p-s-m", "10002500001603000000"), "pending is unknown")
        assertEquals(Identity.FRIEND, Identity.fromCotType("a-f-G", "10021000001211000000"), "assumed friend is a friend")
        assertEquals(Identity.HOSTILE, Identity.fromCotType("a-s-G", "10151000001211000000"), "a joker is hostile")
        assertEquals(Identity.NEUTRAL, Identity.fromCotType("a-n-G", "not a code"), "a broken code tells nothing")
        assertNull(Identity.fromCotType("a-f-G-U-C-I", infantry.sidc), "type and code disagree")
        assertNull(Identity.fromCotType("b-m-p-s-m", "10092500001603000000"))
    }

    @Test
    fun `a typed count is digits only, 1 to 999`() {
        assertEquals(1, countOf("1"))
        assertEquals(12, countOf("012"))
        assertEquals(999, countOf("999"))
        listOf("", "0", "000", "1000", "-1", "+3", " 3", "3 ", "1e2", "٣", "x").forEach { assertNull(countOf(it), it) }
    }
}
