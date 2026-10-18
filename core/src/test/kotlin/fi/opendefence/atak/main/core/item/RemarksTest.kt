package fi.opendefence.atak.main.core.item

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RemarksTest {
    @Test
    fun `control, format and bidi characters go, newlines stay`() {
        assertEquals("2 BMP\ndug in", Remarks.clean("2\u0007 BMP\r\ndug\u200B in"))
        assertEquals("abc", Remarks.clean("a\u202Eb\u2066c\u0085"))
        assertEquals("a\nb\nc", Remarks.clean("a\u2028b\u2029c"), "other line breaks are newlines")
        assertEquals("tab", Remarks.clean("t\tab"))
        assertEquals("ok \uD83D\uDE00", Remarks.clean("ok \uD83D\uDE00"), "a whole character outside the plane stays")
        assertEquals("ab", Remarks.clean("a\uD83Db\uDE00"), "half characters go")
        assertEquals("abc", Remarks.clean("a\uDB40\uDC01\uDB40\uDC41b\uD834\uDD73c"), "format characters outside the plane go")
        assertEquals("<b>&amp;</b>", Remarks.clean("<b>&amp;</b>"), "markup is only text")
    }

    @Test
    fun `it is cut at 500, never inside a character, and a cut paste says so`() {
        assertEquals(Remarks.MAX, Remarks.clean("x".repeat(600)).length)
        assertTrue(Remarks.cut("x".repeat(501)))
        assertFalse(Remarks.cut("x".repeat(500)))
        assertFalse(Remarks.cut("x".repeat(500) + "\u200B\u200B"), "only hidden characters past the cap")
        val emoji = "x".repeat(499) + "\uD83D\uDE00" + "y"
        assertEquals("x".repeat(499), Remarks.clean(emoji), "nothing after a character that does not fit")
        assertTrue(Remarks.cut(emoji))
    }

    @Test
    fun `the counter shows in the last hundred`() {
        assertNull(Remarks.left(0))
        assertNull(Remarks.left(400))
        assertEquals(99, Remarks.left(401))
        assertEquals(0, Remarks.left(500))
        assertEquals(0, Remarks.left(501))
    }

    @Test
    fun `the wire value is trimmed, and blank is none`() {
        assertEquals("2 BMP", Remarks.value("  2 BMP \n"))
        assertNull(Remarks.value(" \n\u200B "))
        assertNull(Remarks.value(null))
    }

    @Test
    fun `the row shows the first line with text`() {
        assertEquals("2 BMP dug in", Remarks.firstLine("\n  2 BMP dug in \ncrew outside"))
        assertEquals("", Remarks.firstLine(null))
        assertEquals("", Remarks.firstLine("\u202E"))
    }

    @Test
    fun `the card's row has all of it on one line`() {
        assertEquals("2 BMP dug in crew outside", Remarks.oneLine("\n  2 BMP dug in \n\n crew outside\n"))
        assertEquals("one", Remarks.oneLine("one"))
        assertEquals("", Remarks.oneLine(null))
        assertEquals("", Remarks.oneLine(" \n\u202E\n "))
    }
}
