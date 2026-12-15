package fi.opendefence.atak.main.core.symbol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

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
}
