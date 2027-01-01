package fi.opendefence.atak.main.core.item

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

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
    fun `it is cut at 500, never inside a character`() {
        assertEquals(Remarks.MAX, Remarks.clean("x".repeat(600)).length)
        assertEquals(Remarks.MAX, Remarks.clean("x".repeat(500) + "\u200B\u200B").length, "only hidden characters past the cap")
        val emoji = "x".repeat(499) + "\uD83D\uDE00" + "y"
        assertEquals("x".repeat(499), Remarks.clean(emoji), "nothing after a character that does not fit")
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
    fun `the remarks sent start with the DTG, the description on the next line`() {
        assertEquals("181423OCT26\n2 BMP\ndug in", Remarks.sent("181423OCT26", " 2 BMP\ndug in \n"))
        assertEquals("181423BOCT2026\n2 BMP\ndug in", Remarks.sent("181423BOCT2026", " 2 BMP\ndug in \n"))
        assertEquals("181423OCT26", Remarks.sent("181423OCT26", " \n\u200B"), "no description: the DTG alone")
        assertEquals("181423OCT26", Remarks.sent("181423OCT26", null))
        assertEquals("2 BMP", Remarks.sent(null, "2 BMP"), "an edited mark whose DTG is not known")
        assertEquals("2 BMP", Remarks.sent("", "2 BMP"))
        assertEquals("", Remarks.sent("", null), "nothing: an edit clears them")
    }

    @Test
    fun `received remarks split into the DTG and the description after it`() {
        assertEquals("181423OCT26" to "2 BMP\ndug in", Remarks.split("181423OCT26\n2 BMP\ndug in"))
        assertEquals("181423BOCT2026" to "2 BMP\ndug in", Remarks.split("181423BOCT2026\n2 BMP\ndug in"))
        assertEquals("291530ZOCT26" to "Mission AB", Remarks.split("291530ZOCT26\nMission AB"), "UAVOps' form")
        assertEquals("181423COCT2026" to "2 BMP", Remarks.split("181423COCT2026\n2 BMP"))
        assertEquals("181423OCT26" to null, Remarks.split("181423OCT26"))
        assertEquals("181423OCT26" to null, Remarks.split(" 181423OCT26 \r\n \n"))
        val long = "x".repeat(Remarks.MAX)
        assertEquals("181423OCT26" to long, Remarks.split(Remarks.sent("181423OCT26", long)), "a full description, whole")
        listOf(
            "2 BMP",
            "181423OCT26 2 BMP",
            "181423XYZ26\n2 BMP",
            "181423OCT2\n2 BMP",
            "18\u200B1423OCT26\n2 BMP",
            "\n181423OCT26",
            "181423OCT202\n2 BMP",
            "181423JOCT2026\n2 BMP",
            "181423cOCT2026\n2 BMP",
            "181423OCT20266\n2 BMP",
        ).forEach { assertEquals(null to Remarks.value(it), Remarks.split(it), it) }
        assertEquals(null to null, Remarks.split(null))
        assertEquals(null to null, Remarks.split(" \n"))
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
        assertEquals("181423BOCT2026  2 BMP dug in", Remarks.oneLine("181423BOCT2026\n2 BMP\ndug in"))
        assertEquals("181423OCT26  2 BMP dug in", Remarks.oneLine("181423OCT26\n2 BMP\ndug in"), "the DTG first, as in the popup")
        assertEquals("181423OCT26", Remarks.oneLine("181423OCT26\n \n"))
        val long = "x".repeat(Remarks.MAX)
        assertEquals("181423OCT26  $long", Remarks.oneLine(Remarks.sent("181423OCT26", long)), "a full description, whole")
    }
}
