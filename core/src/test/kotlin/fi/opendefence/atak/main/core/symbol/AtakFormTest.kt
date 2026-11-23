package fi.opendefence.atak.main.core.symbol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AtakFormTest {
    private val canonical = "10061000141211000000" // hostile infantry platoon

    @Test
    fun `every ATAK line takes the code in version 11, its table's own`() {
        assertEquals(11, ATAK_TABLE_VERSION)
        assertEquals("11061000141211000000", toAtakForm(canonical, ATAK_TABLE_VERSION))
        assertEquals("11061000141211000000", toAtakForm("11061000141211000000", ATAK_TABLE_VERSION))
    }

    @Test
    fun `version 10, ODMain's own, turns a code of version 11 back`() {
        assertEquals(canonical, toAtakForm(canonical, 10))
        assertEquals(canonical, toAtakForm("11061000141211000000", 10))
    }

    @Test
    fun `only the first two digits change`() {
        val code = "10010100001103001800"
        assertEquals("11010100001103001800", toAtakForm(code, 11))
        assertEquals("11041100131104000900", toAtakForm("10041100131104000900", 11))
        assertEquals("11062500001101000000", toAtakForm("10062500001101000000", 11), "a graphic's code too")
    }

    @Test
    fun `either form comes back to the canonical one`() {
        assertEquals(canonical, toCanonical(canonical))
        assertEquals(canonical, toCanonical("11061000141211000000"))
        assertEquals(canonical, toCanonical(toAtakForm(canonical, 11)))
        assertEquals(canonical, toCanonical(toAtakForm(canonical, 10)))
        assertEquals("10061040141211000000", toCanonical("11061040141211000000"))
    }

    @Test
    fun `a code of another length or version is left as it is`() {
        listOf(
            "",
            "1106100014121100000", // 19 digits
            "110610001412110000000", // 21 digits
            "11061000141211000x00", // not a digit
            "13061000141211000000", // version 13
            "130610001412110000000000000000", // 2525E's 30 digits
            "SFGPUCI----D---", // 2525C's 15 characters
            "not a code",
        ).forEach {
            assertEquals(it, toAtakForm(it, 11), it)
            assertEquals(it, toCanonical(it), it)
        }
    }

    @Test
    fun `a version is two digits`() {
        assertFailsWith<IllegalArgumentException> { toAtakForm(canonical, 9) }
        assertFailsWith<IllegalArgumentException> { toAtakForm(canonical, 100) }
    }

    @Test
    fun `a symbol keeps ODMain's version in its code`() {
        assertEquals(CANONICAL_VERSION, canonical.substring(0, 2).toInt())
        assertEquals(canonical, parseSidc("11061000141211000000")?.sidc)
    }
}
