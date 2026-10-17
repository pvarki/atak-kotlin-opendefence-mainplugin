package fi.opendefence.atak.main.core.item

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MgrsTest {
    @Test
    fun `a reference comes back upper case without spaces`() {
        assertEquals("35VLG1234567890", parseMgrs("35VLG1234567890"))
        assertEquals("35VLG1234567890", parseMgrs("35vlg 12345 67890"))
        assertEquals("35VLG1234567890", parseMgrs(" 35V LG\t12345 67890 "))
        assertEquals("5VLG12", parseMgrs("5vlg12"))
        assertEquals("60XVV", parseMgrs("60XVV"))
    }

    @Test
    fun `one copied from ATAK reads without its direction marks`() {
        assertEquals("35VLG1234567890", parseMgrs("35V‎LG‎12345‎67890"))
        assertEquals("35VLG1234567890", parseMgrs("35V‏ LG 12345‎ 67890"))
    }

    @Test
    fun `a partial reference is refused`() {
        listOf("", "1", "35", "35V", "35VL").forEach { assertNull(parseMgrs(it), it) }
    }

    @Test
    fun `bad zones and letters are refused`() {
        listOf("0VLG12", "61VLG12", "35ALG12", "35ILG12", "35VOG12", "35VLW12", "35VLI12", "35V1G12").forEach {
            assertNull(parseMgrs(it), it)
        }
    }

    @Test
    fun `the square's column must be one its zone has`() {
        assertEquals("34VFG12", parseMgrs("34VFG12"))
        assertEquals("36VUG12", parseMgrs("36VUG12"))
        listOf("35VAG12", "35VHG12", "35VSG12", "34VLG12", "36VHG12").forEach { assertNull(parseMgrs(it), it) }
    }

    @Test
    fun `digits come in pairs, at most ten`() {
        assertNull(parseMgrs("35VLG123"))
        assertNull(parseMgrs("35VLG123456789012"))
        assertNull(parseMgrs("35VLG12345678٩0")) // only ASCII digits
    }
}
