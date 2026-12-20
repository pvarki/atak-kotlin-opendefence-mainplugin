package fi.opendefence.atak.main.core.symbol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FollowTypeTest {
    private val unknown = "11011000141211000000"

    @Test
    fun `a hostile code follows a friendly type`() {
        assertEquals("11031000141211000000", followType("11061000141211000000", "a-f-G-U"))
    }

    @Test
    fun `every affiliation letter sets its own digit`() {
        assertEquals("11001000141211000000", followType(unknown, "a-p-G-U"))
        assertEquals("11021000141211000000", followType(unknown, "a-a-G-U"))
        assertEquals("11031000141211000000", followType(unknown, "a-f-G-U"))
        assertEquals("11041000141211000000", followType(unknown, "a-n-G-U"))
        assertEquals("11051000141211000000", followType(unknown, "a-s-G-U"))
        assertEquals("11061000141211000000", followType(unknown, "a-h-G-U"))
    }

    @Test
    fun `a code that has the digit already stays as it is`() {
        assertNull(followType(unknown, "a-u-G-U"))
        assertNull(followType("11061000141211000000", "a-h-G-U"))
    }

    @Test
    fun `the rest of the code stays and version 10 stays 10`() {
        assertEquals("10041000141211000000", followType("10061000141211000000", "a-n-G"))
    }

    @Test
    fun `a type of three characters works`() {
        assertEquals("11031000000000000000", followType("11061000000000000000", "a-f"))
    }

    @Test
    fun `joker and faker set their own digits`() {
        assertEquals("11151000141211000000", followType(unknown, "a-j-G"))
        assertEquals("11161000141211000000", followType(unknown, "a-k-G"))
    }

    @Test
    fun `an exercise letter sets the exercise context and its identity`() {
        assertEquals("11101000141211000000", followType(unknown, "a-g-G"))
        assertEquals("11111000141211000000", followType(unknown, "a-w-G"))
        assertEquals("11121000141211000000", followType(unknown, "a-m-G"))
        assertEquals("11131000141211000000", followType(unknown, "a-d-G"))
        assertEquals("11141000141211000000", followType(unknown, "a-l-G"))
    }

    @Test
    fun `a reality type puts an exercise code back to reality`() {
        assertEquals("11031000141211000000", followType("11161000141211000000", "a-f-G-U"))
    }

    @Test
    fun `the same context and identity already in place stay as they are`() {
        assertNull(followType("11131000141211000000", "a-d-G"))
    }

    @Test
    fun `a letter that is not an affiliation leaves the code`() {
        assertNull(followType(unknown, "a-x-G"))
    }

    @Test
    fun `a type that is no atom leaves the code`() {
        assertNull(followType("11061000141211000000", "b-m-p-s-m"))
        assertNull(followType("11061000141211000000", "a-fG"))
        assertNull(followType("11061000141211000000", "a-"))
        assertNull(followType("11061000141211000000", ""))
    }

    @Test
    fun `a string that is no 20-digit code is left`() {
        assertNull(followType("1106100000000000000", "a-f-G"))
        assertNull(followType("110610000000000000000", "a-f-G"))
        assertNull(followType("SHGPUCI----------", "a-f-G"))
        assertNull(followType("1106100000000000000X", "a-f-G"))
    }

    // Lines as ATAK's ms2525cd-mapping.csv has them; written here, not copied from the SDK. ATAK's has no line for armour
    // as `G-U-C-A`, only for its children `G-U-C-A-T` and `G-U-C-A-A`, and lists a function's land unit line before its
    // equipment line, so the last line is the one ATAK draws.
    private val table =
        CotTypes.parse(
            """
            C Code,D code
            SUGPUCI---*****,101211000000
            SUGPUCJ---*****,101211000000
            SUGPUCAT--*****,101205000000
            SUGPUCAA--*****,101204000000
            SUGPUCIZ--*****,101211020000
            SUGPU-----*****,100000000000
            SUGPEWR---*****,101210000000
            SUGPEWR---*****,151101000000
            SUGPUC----*****,101200000000
            SUGPUCS---*****,101205006100
            SUGPUCX---*****,301200000000
            SUGPUCY---*****,251406030000
            SUGPEVCA--*****,151601000000
            SUGPEVCB--*****,151601001600
            SUGPEVCC--*****,151601009908
            SUGPEVCD--*****,151601009900
            """.trimIndent(),
        )

    private fun hostileInfantry(
        version: Int = 11,
        entity: String = "121100",
        echelon: Echelon = Echelon.COMPANY,
        status: Status = Status.ANTICIPATED,
        indicators: Set<HqTfDummy> = setOf(HqTfDummy.HEADQUARTERS),
        sectors: Set<SectorModifier> = emptySet(),
    ) = toAtakForm(
        MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, entity, echelon, status, indicators, sectors).sidc,
        version,
    )

    private fun friendly(
        set: SymbolSet,
        entity: String,
        echelon: Echelon = Echelon.NONE,
        status: Status = Status.PRESENT,
        indicators: Set<HqTfDummy> = emptySet(),
        sectors: Set<SectorModifier> = emptySet(),
        version: Int = 11,
    ) = toAtakForm(MilSymbol(Identity.FRIEND, set, entity, echelon, status, indicators, sectors).sidc, version)

    @Test
    fun `a hostile infantry mark follows an edit to friendly armour`() {
        assertEquals("11031012151205000000", followType(hostileInfantry(), "a-f-G-U-C-A-T", table))
        assertEquals(
            friendly(SymbolSet.LAND_UNIT, "120500", Echelon.COMPANY, Status.ANTICIPATED, setOf(HqTfDummy.HEADQUARTERS)),
            followType(hostileInfantry(), "a-f-G-U-C-A-T", table),
        )
    }

    @Test
    fun `version 10 stays 10 and version 11 stays 11`() {
        assertEquals("10031012151205000000", followType(hostileInfantry(version = 10), "a-f-G-U-C-A-T", table))
        assertEquals("11031012151205000000", followType(hostileInfantry(version = 11), "a-f-G-U-C-A-T", table))
    }

    @Test
    fun `a function edit that keeps the side changes the function alone`() {
        val armour = followType(hostileInfantry(), "a-h-G-U-C-A-T", table)
        assertEquals("11061012151205000000", armour)
    }

    @Test
    fun `a side edit that keeps the function is the side-only result`() {
        val code = hostileInfantry()
        assertEquals(followType(code, "a-f-G-U-C-I"), followType(code, "a-f-G-U-C-I", table))
        assertEquals("11031012151211000000", followType(code, "a-f-G-U-C-I", table))
        assertNull(followType(code, "a-h-G-U-C-I", table))
    }

    @Test
    fun `a function that is more general than the symbol's own moves the side only`() {
        val code = hostileInfantry()
        assertEquals(followType(code, "a-f-G-U-C"), followType(code, "a-f-G-U-C", table))
        assertEquals(followType(code, "a-f-G-U"), followType(code, "a-f-G-U", table))
        assertNull(followType(code, "a-h-G-U-C", table))
    }

    @Test
    fun `a function that is more specific than the symbol's own is an edit when the table names the symbol`() {
        val code = hostileInfantry()
        // Infantry to mechanised infantry.
        assertEquals(hostileInfantry(entity = "121102"), followType(code, "a-h-G-U-C-I-Z", table))
        // A more specific function the table lacks walks up to the symbol's own, which says nothing new.
        assertEquals(followType(code, "a-f-G-U-C-I-L"), followType(code, "a-f-G-U-C-I-L", table))
        assertNull(followType(code, "a-h-G-U-C-I-L", table))
    }

    @Test
    fun `a symbol the table does not name is compared with ODMain's own type`() {
        val armour = friendly(SymbolSet.LAND_UNIT, "120500")
        val sparse = CotTypes.parse("SUGPUCI---*****,101211000000\nSUGPUCATW-*****,101205020000")
        // ODMain's own type for this armour is a-f-G-U-C-A-T, so G-U-C-A is a less specific way to say it, and wheeled
        // armour, which the table names, a more specific one that may be only the table's detail: no edit either.
        assertNull(followType(armour, "a-f-G-U-C-A", sparse))
        assertNull(followType(armour, "a-f-G-U-C-A-T-W", sparse))
        assertEquals(friendly(SymbolSet.LAND_UNIT, "121100"), followType(armour, "a-f-G-U-C-I", sparse))
    }

    @Test
    fun `the unknown land unit follows any function`() {
        val unknown = toAtakForm(MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, "000000").sidc, 11)
        assertEquals(
            toAtakForm(MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, "121100").sidc, 11),
            followType(unknown, "a-h-G-U-C-I", table),
        )
        assertEquals(
            toAtakForm(MilSymbol(Identity.FRIEND, SymbolSet.LAND_UNIT, "120500").sidc, 11),
            followType(unknown, "a-f-G-U-C-A-T", table),
        )
        assertNull(followType(unknown, "a-h-G-U", table))
    }

    @Test
    fun `a type of the set alone, as ODMain wrote before it read the table, is no edit`() {
        // The table names combined arms by a land equipment function, so G-U is not a parent of the symbol's own.
        val combined = friendly(SymbolSet.LAND_UNIT, "121000")
        assertEquals("a-f-G-E-W-R", table.of(assertNotNull(parseSidc(combined))))
        assertNull(followType(combined, "a-f-G-U", table))
        assertNull(followType(combined, "a-f-G", table))
        assertNull(followType(combined, "a-f-G-E-W-R", table))
    }

    @Test
    fun `a function ATAK lists twice is the last line`() {
        val rifle = friendly(SymbolSet.LAND_EQUIPMENT, "110100", status = Status.ANTICIPATED)
        assertEquals(rifle, followType(hostileInfantry(), "a-f-G-E-W-R", table))
    }

    @Test
    fun `a function the table lacks takes its nearest parent the table has`() {
        assertEquals("11031012151205000000", followType(hostileInfantry(), "a-f-G-U-C-A-T-X", table))
    }

    @Test
    fun `a function that only has children in the table moves the side only`() {
        // ATAK's table has no G-U-C-A line, so a type of just that is no armour it can draw.
        val code = hostileInfantry()
        assertEquals(followType(code, "a-f-G-U-C-A"), followType(code, "a-f-G-U-C-A", table))
        assertEquals("11031012151211000000", followType(code, "a-f-G-U-C-A", table))
    }

    @Test
    fun `a parent that is the symbol's own function stops the walk`() {
        // G-U-C-Q-R and G-U-C-Q are not in the table; G-U-C is, but it is the infantry's own parent.
        assertEquals(
            followType(hostileInfantry(), "a-f-G-U-C-Q-R"),
            followType(hostileInfantry(), "a-f-G-U-C-Q-R", table),
        )
    }

    @Test
    fun `a function that has no parent in the table moves the side only`() {
        assertEquals(followType(hostileInfantry(), "a-f-G-Q-Z"), followType(hostileInfantry(), "a-f-G-Q-Z", table))
    }

    @Test
    fun `a function of another dimension that the table lacks moves the side only`() {
        // Z, Z-Q and then no atom left: the walk ends with nothing found.
        assertEquals(followType(hostileInfantry(), "a-f-Z-Q"), followType(hostileInfantry(), "a-f-Z-Q", table))
    }

    @Test
    fun `a function that ATAK draws as the symbol it already is changes nothing`() {
        assertNull(followType(hostileInfantry(), "a-h-G-U-C-J", table))
    }

    @Test
    fun `a land unit that becomes land equipment drops its echelon and HQ and keeps its dummy and status`() {
        val code = hostileInfantry(indicators = setOf(HqTfDummy.HEADQUARTERS, HqTfDummy.FEINT_DUMMY))
        assertEquals(
            friendly(SymbolSet.LAND_EQUIPMENT, "160100", status = Status.ANTICIPATED, indicators = setOf(HqTfDummy.FEINT_DUMMY)),
            followType(code, "a-f-G-E-V-C-A", table),
        )
    }

    @Test
    fun `a key in a set ODMain does not draw, or in the control measures, moves the side only`() {
        val code = hostileInfantry()
        assertEquals(followType(code, "a-f-G-U-C-X"), followType(code, "a-f-G-U-C-X", table))
        assertEquals(followType(code, "a-f-G-U-C-Y"), followType(code, "a-f-G-U-C-Y", table))
    }

    @Test
    fun `a control measure moves the side only`() {
        val code = toAtakForm(assertNotNull(Graphic.OBSERVATION_POST.symbol(Identity.HOSTILE)).sidc, 11)
        assertTrue(assertNotNull(parseSidc(code)).isControl)
        assertEquals(followType(code, "a-f-G-U-C-A-T"), followType(code, "a-f-G-U-C-A-T", table))
    }

    @Test
    fun `a code ODMain cannot read moves the side only`() {
        assertEquals(followType("garbage", "a-f-G-U-C-A-T"), followType("garbage", "a-f-G-U-C-A-T", table))
        assertEquals(followType("1106100000000000000", "a-f-G-U-C-A-T"), followType("1106100000000000000", "a-f-G-U-C-A-T", table))
        assertEquals("11031000001211000000", followType("11061000001211000000", "a-f-G-U-C", table))
    }

    @Test
    fun `a pending, assumed friend, suspect, exercise, joker or faker code follows the function and keeps its digits`() {
        val armour = hostileInfantry(entity = "120500").substring(4)
        listOf(
            "00" to 'p',
            "02" to 'a',
            "05" to 's',
            "10" to 'g',
            "11" to 'w',
            "12" to 'm',
            "13" to 'd',
            "14" to 'l',
            "15" to 'j',
            "16" to 'k',
        ).forEach { (pair, letter) ->
            assertEquals(
                "11$pair$armour",
                followType("11$pair${hostileInfantry().substring(4)}", "a-$letter-G-U-C-A-T", table),
                "a-$letter",
            )
        }
    }

    @Test
    fun `the side of a code ODMain reads as another follows the type after the function`() {
        val suspect = "1105" + hostileInfantry().substring(4)
        assertEquals("1103" + hostileInfantry(entity = "120500").substring(4), followType(suspect, "a-f-G-U-C-A-T", table))
        assertEquals("1106" + hostileInfantry(entity = "120500").substring(4), followType(suspect, "a-h-G-U-C-A-T", table))
        assertNull(followType(suspect, "a-s-G-U-C-I", table))
    }

    @Test
    fun `no table moves the side only`() {
        assertEquals(followType(hostileInfantry(), "a-f-G-U-C-A-T"), followType(hostileInfantry(), "a-f-G-U-C-A-T", CotTypes.NONE_KNOWN))
    }

    @Test
    fun `a type that is not an atom type changes nothing`() {
        assertNull(followType(hostileInfantry(), "b-m-p-s-m", table))
        assertNull(followType(hostileInfantry(), "", table))
        assertNull(followType(hostileInfantry(), "a-fG-U", table))
    }

    @Test
    fun `a type with no function or an empty atom moves the side only`() {
        val code = hostileInfantry()
        assertEquals(followType(code, "a-f"), followType(code, "a-f", table))
        assertEquals(followType(code, "a-f-"), followType(code, "a-f-", table))
        assertEquals(followType(code, "a-f-G--U"), followType(code, "a-f-G--U", table))
    }

    @Test
    fun `a type too long to be one moves the side only`() {
        val code = hostileInfantry()
        val long = "a-f-G-U-C-A" + "-A".repeat(100)
        assertEquals(followType(code, long), followType(code, long, table))
    }

    @Test
    fun `an allow-listed sector modifier of the key is kept and an unknown one is dropped`() {
        assertEquals(
            friendly(SymbolSet.LAND_EQUIPMENT, "160100", status = Status.ANTICIPATED, sectors = setOf(SectorModifier.ARMOURED_VEHICLE)),
            followType(hostileInfantry(), "a-f-G-E-V-C-B", table),
        )
        assertEquals(
            friendly(SymbolSet.LAND_EQUIPMENT, "160100", status = Status.ANTICIPATED, sectors = setOf(SectorModifier.WHEELED_VEHICLE)),
            followType(hostileInfantry(), "a-f-G-E-V-C-C", table),
        )
        assertEquals(
            friendly(SymbolSet.LAND_EQUIPMENT, "160100", status = Status.ANTICIPATED),
            followType(hostileInfantry(), "a-f-G-E-V-C-D", table),
        )
    }

    @Test
    fun `the old symbol's sector modifiers are replaced by the key's`() {
        val code = hostileInfantry(sectors = setOf(SectorModifier.ARMOURED, SectorModifier.TRACKED))
        val moved = followType(code, "a-h-G-U-C-S", table)
        assertEquals(
            toAtakForm(
                MilSymbol(
                    Identity.HOSTILE,
                    SymbolSet.LAND_UNIT,
                    "120500",
                    Echelon.COMPANY,
                    Status.ANTICIPATED,
                    setOf(HqTfDummy.HEADQUARTERS),
                    setOf(SectorModifier.SNIPER),
                ).sidc,
                11,
            ),
            moved,
        )
    }

    @Test
    fun `a type gives the symbol ATAK draws for it, or none`() {
        val armour = assertNotNull(symbolOfType("a-f-G-U-C-A-T", table))
        assertEquals(Identity.FRIEND, armour.identity)
        assertEquals(SymbolSet.LAND_UNIT, armour.set)
        assertEquals("120500", armour.entity)
        assertEquals(Status.PRESENT, armour.status)
        assertEquals(MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, "121100"), symbolOfType("a-h-G-U-C-I", table))
        assertEquals(Identity.NEUTRAL, symbolOfType("a-n-G-U-C-I", table)?.identity)
        assertEquals(Identity.UNKNOWN, symbolOfType("a-u-G-U-C-I", table)?.identity)
        assertNull(symbolOfType("a-s-G-U-C-I", table), "not one of the four letters")
        assertNull(symbolOfType("a-f-G-U-C-A", table), "no line of its own, and a parent's is not used")
        assertNull(symbolOfType("a-f-G-U-C-Y", table), "a control measure")
        assertNull(symbolOfType("a-f-G-U-C-I", CotTypes.NONE_KNOWN), "no table")
        listOf("b-m-p-s-m", "a-f", "a-f-", "", "x-f-G-U-C-I", "a-fG-U-C-I", "a-f-G--I").forEach {
            assertNull(symbolOfType(it, table), it)
        }
    }
}
