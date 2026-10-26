package fi.opendefence.atak.main.core.item

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NetTextTest {
    // Characters by code point: the cases cannot hide in the source.
    private fun c(vararg codes: Int) = codes.joinToString("") { Char(it).toString() }

    private fun codes(text: String) = text.map { "%04X".format(it.code) }

    private val acute = c(0x0301)
    private val dotBelow = c(0x0323)
    private val circumflex = c(0x0302)
    private val nbsp = c(0x00A0)
    private val cyrillicO = c(0x041E)
    private val cyrillicVe = c(0x0412)
    private val greekAlpha = c(0x0391)
    private val greekBeta = c(0x0392)

    // What draws nothing and is not a format character.
    private val hidden =
        listOf(0x034F, 0x115F, 0x1160, 0x17B4, 0x17B5, 0x180B, 0x180C, 0x180D, 0x180F, 0x2800, 0x3164, 0xFE00, 0xFE0F, 0xFFA0, 0xFFFC)

    @Test
    fun `plain text in any script shows`() {
        listOf(
            "T-72 by CP-1",
            "Ääkkönen",
            c(0x0420, 0x041E, 0x0422, 0x0410) + "-1", // ROTA-1 in Cyrillic
            c(0x0391, 0x039B, 0x03A6, 0x0391), // ALFA in Greek
            "Cafe$acute",
            "Vie${dotBelow}t", // one mark
            "a$dotBelow$circumflex", // Vietnamese: two marks in a row
            "a$acute${acute}b$acute$acute", // a letter starts a new run
            "CP${nbsp}1",
            " padded ",
            "A".repeat(24),
            "OBS${c(0xFFFD)}", // the replacement character draws a visible mark: shown, not on the refused list
        ).forEach { assertTrue(NetText.isText(it, 24), it) }
    }

    @Test
    fun `separators, mark stacks and characters that draw wrongly or not at all are refused`() {
        listOf(
            "T-72${c(0x2028)}by CP-1", // line separator
            "A${c(0x2029)}B", // paragraph separator
            "O${acute.repeat(20)}BS", // a stack of 20 combining marks
            nbsp + nbsp, // NBSP only
            "OBS${c(0xE000)}", // private use
            "OBS${c(0xFFFF)}", // noncharacter
            "OBS${c(0xFFFE)}",
            "OBS${c(0xFDD0)}",
            "OBS${c(0xFDEF)}",
            "OBS${c(0xFFFC)}", // the object replacement, which draws nothing
            "OB${c(0x0378)}S", // unassigned
            "OBS${c(0x202E)}", // bidi override
            "OB${c(0x200B)}S", // zero-width space
            "OB${c(0x0000)}S",
            "OB\nS",
            "Tank|1",
            c(0xD83D, 0xDE00), // outside the Basic Multilingual Plane
        ).forEach { assertFalse(NetText.isText(it, 64), it) }
    }

    @Test
    fun `a character that draws nothing is refused anywhere`() {
        hidden.forEach { code ->
            val h = c(code)
            listOf(h, h + h, "RECON$h", "RE${h}CON", "${h}RECON", nbsp + h).forEach {
                assertFalse(NetText.isText(it, 64), "hidden: ${codes(it)}")
                assertFalse(NetText.isFeedName(it, setOf("RECON")), "hidden in a feed name: ${codes(it)}")
            }
        }
    }

    @Test
    fun `at most two combining marks in a row, none first`() {
        assertTrue(NetText.isText("a$acute$acute", 8))
        assertFalse(NetText.isText("a$acute$acute$acute", 8))
        assertFalse(NetText.isText("a${c(0x20DD, 0x20DD, 0x20DD)}", 8), "enclosing marks count")
        assertFalse(NetText.isText("a${c(0x0903, 0x0903, 0x0903)}", 8), "spacing marks count")
        assertFalse(NetText.isText("${c(0x0338)}CP-1", 8), "a mark first lands on what comes before")
        assertFalse(NetText.isText(acute, 8), "a mark alone")
        assertFalse(NetText.isText(acute + acute, 8))
        assertFalse(NetText.isText(nbsp + acute + acute, 8), "floating marks over a blank")
        assertFalse(NetText.isText(" $acute ", 8))
        assertEquals(2, NetText.MAX_MARKS)
    }

    @Test
    fun `blank text is refused`() {
        listOf(
            "",
            " ",
            "   ",
            nbsp,
            " $nbsp ",
            c(0x2007), // figure space
            c(0x202F), // narrow NBSP
            c(0x3164), // Hangul filler
            c(0x115F, 0x1160),
            c(0xFFA0),
            c(0x2800), // blank Braille pattern
        ).forEach { assertFalse(NetText.isText(it, 8), "blank: ${codes(it)}") }
    }

    @Test
    fun `text over the length is refused, never cut`() {
        assertFalse(NetText.isText("A".repeat(25), 24))
        assertNull(NetText.shown("A".repeat(25), 24))
        assertEquals("CP-1", NetText.shown("CP-1", 24))
        assertNull(NetText.shown(null, 24))
        assertNull(NetText.shown("A${c(0x2028)}", 24))
    }

    @Test
    fun `Latin mixed with Cyrillic or Greek letters is mixed scripts`() {
        assertTrue(NetText.mixesScripts("${cyrillicO}${cyrillicVe}S"), "Cyrillic O and Ve beside a Latin S")
        assertTrue(NetText.mixesScripts("${greekAlpha}${greekBeta}C"))
        assertTrue(NetText.mixesScripts("$cyrillicO${c(0x03A9)}"), "Cyrillic and Greek")
        assertTrue(NetText.mixesScripts("Ä${c(0x0416)}"), "Latin-1 and Cyrillic")
        assertTrue(NetText.mixesScripts(c(0x1F00, 0x1E00)), "Greek and Latin extended")
        assertFalse(NetText.mixesScripts("RECON 2"))
        assertFalse(NetText.mixesScripts("${c(0x0420)}-1 ·"), "digits and punctuation are no script")
        assertFalse(NetText.mixesScripts(c(0x0395, 0x03BB, 0x03AC, 0x1F00)), "Greek with its extended block")
        assertFalse(NetText.mixesScripts("${c(0x5075, 0x5BDF)} A"), "other scripts are not counted")
        assertFalse(NetText.mixesScripts(""))
    }

    @Test
    fun `Latin letters outside the basic blocks count as Latin`() {
        val ov = cyrillicO + cyrillicVe
        listOf(
            0xFF33, // fullwidth S
            0xFF53, // fullwidth small s
            0x1D04, // small capital C, phonetic extensions
            0x1D9C, // modifier small c, phonetic extensions supplement
            0xA731, // small capital S, Latin Extended-D
            0x2C64, // R with tail, Latin Extended-C
            0x2C6D, // script capital A, Latin Extended-C
            0x212A, // Kelvin sign
            0x212B, // Angstrom sign
            0xAB30, // Latin Extended-E
        ).forEach { assertTrue(NetText.mixesScripts(ov + c(it)), "Cyrillic beside ${codes(c(it))}") }
        assertTrue(NetText.mixesScripts("OB${c(0xA650)}"), "Cyrillic Extended-B beside Latin")
        assertTrue(NetText.mixesScripts("OB${c(0xA64A)}"), "Cyrillic Extended-B beside Latin")
        assertTrue(NetText.mixesScripts("OB${c(0x0500)}"), "Cyrillic Supplement beside Latin")
        assertTrue(NetText.mixesScripts("OB${c(0x1C80)}"), "Cyrillic Extended-C beside Latin")
        assertTrue(NetText.mixesScripts("OHM${c(0x2126)}"), "the ohm sign is Greek")
        assertFalse(NetText.mixesScripts(c(0xFF32, 0xFF25, 0xFF23)), "fullwidth Latin alone")
        assertFalse(NetText.mixesScripts("RECO${c(0xFF2E)}"), "Latin with fullwidth Latin")
    }

    @Test
    fun `a feed name passes Feed, NetText, the script rule and the lookalike fold`() {
        val known = setOf("RECON", "PLAN")
        assertTrue(NetText.isFeedName("RECON", known))
        assertTrue(NetText.isFeedName("OBS", known))
        assertTrue(NetText.isFeedName("recon", emptySet()))
        assertTrue(NetText.isFeedName(c(0x0420, 0x041E, 0x0422, 0x0410), known), "Cyrillic, like no known feed")
        assertFalse(NetText.isFeedName("recon", known), "a lookalike")
        assertFalse(NetText.isFeedName(" RECON", known), "a lookalike")
        assertFalse(NetText.isFeedName("Plan ", known), "a lookalike")
        assertFalse(NetText.isFeedName("REC ON", known), "a space inside")
        assertFalse(NetText.isFeedName("${cyrillicO}${cyrillicVe}S", known), "mixed scripts")
        assertFalse(NetText.isFeedName("${cyrillicO}${cyrillicVe}S", setOf("${cyrillicO}${cyrillicVe}S")), "mixed even when known")
        assertFalse(NetText.isFeedName("${cyrillicO}${cyrillicVe}${c(0xFF33)}", known), "Cyrillic beside a fullwidth S")
        assertFalse(NetText.isFeedName("${cyrillicO}${cyrillicVe}${c(0x1D04)}", known), "Cyrillic beside a small capital")
        assertFalse(NetText.isFeedName("${cyrillicO}${cyrillicVe}${c(0xA731)}", known), "Cyrillic beside Latin Extended-D")
        assertFalse(NetText.isFeedName("A".repeat(65), known), "Feed.isName")
        assertFalse(NetText.isFeedName("A|B", known))
        assertFalse(NetText.isFeedName(nbsp, known))
        assertFalse(NetText.isFeedName("OBS${c(0x2028)}", known))
    }

    @Test
    fun `a feed named like one of ODMain's own source words is refused, in any case or lookalike`() {
        listOf(
            "Direct",
            "DIRECT",
            "direct",
            "Suoraan",
            "LOCAL",
            "Paikallinen",
            "Pai kallinen",
            c(0xFF24, 0xFF49, 0xFF52, 0xFF45, 0xFF43, 0xFF54), // Direct in fullwidth
            c(0xFF4C, 0xFF4F, 0xFF43, 0xFF41, 0xFF4C), // local in fullwidth
        ).forEach {
            assertFalse(NetText.isFeedName(it, emptySet()), "source word: ${codes(it)}")
            assertFalse(NetText.isFeedName(it, setOf(it)), "even when known: ${codes(it)}")
        }
        listOf("Directions", "Local 2", "RECON").forEach { assertTrue(NetText.isFeedName(it, emptySet()), it) }
    }

    @Test
    fun `a source word with punctuation, accents, spacing or a swapped i, l, 1 or 0 is refused, a longer name is not`() {
        listOf(
            "Direct.",
            "${c(0x00B7)}Direct${c(0x00B7)}", // middle dots
            "${c(0xA78F)}Direct${c(0xA78F)}", // a Latin letter drawn as a middle dot
            "${c(0x1427)}Direct${c(0x1427)}", // a syllabics letter drawn as a middle dot
            "Direct${c(0x02BC)}", // a letter drawn as an apostrophe
            "Direct${c(0x02D0)}", // a letter drawn as a colon
            "DlRECT", // a lowercase l for a capital I
            "PAlKALLINEN",
            "L0CAL", // a zero for an O
            "Loca1", // a one for an l
            "D${c(0x00ED)}rect", // an i with an acute, composed
            "Di${acute}rect", // and decomposed
            "D${c(0x0130)}RECT", // a dotted capital I
            "D${c(0x0131)}rect", // a dotless i
            "D i r e c t",
            "Suo-raan",
            "L_O_C_A_L",
            "P${c(0x00E4)}ikallinen", // an a with a diaeresis
        ).forEach {
            assertFalse(NetText.isFeedName(it, emptySet()), "source word: ${codes(it)}")
            assertFalse(NetText.isFeedName(it, setOf(it)), "even when known: ${codes(it)}")
        }
        listOf("Directorate", "Local ops", "Suoraan 2", "Paikallinen ryhmä").forEach { assertTrue(NetText.isFeedName(it, emptySet()), it) }
    }

    @Test
    fun `the reserved fold reads case, accents, i, lookalikes, spacing and punctuation alike, and compares whole`() {
        listOf(
            "Direct",
            "Direct.",
            "${c(0x00B7)}Direct${c(0x00B7)}",
            "D${c(0x00ED)}rect",
            "D${c(0x0130)}RECT",
            "D${c(0x0131)}rect",
            "D i r e c t",
            "D${c(0x0456)}rect", // a Cyrillic i
            c(0xFF24, 0xFF29, 0xFF32, 0xFF25, 0xFF23, 0xFF34), // fullwidth
            "Direct${c(0x200B)}", // a zero-width space
            "${c(0xA78F)}Direct${c(0x02BC)}", // letters drawn as punctuation
            "DlRECT",
            "D1RECT",
        ).forEach { assertEquals("direct", NetText.reserved(it), codes(it).toString()) }
        assertEquals("directorate", NetText.reserved("Directorate"))
        assertEquals("iocaiops", NetText.reserved("Local ops"), "an l reads as i")
        assertEquals(NetText.reserved("Local"), NetText.reserved("L0CA1"), "a 0 as o, a 1 as i")
        assertEquals("odmain", NetText.reserved("${c(0x00D3)}D Main"))
        assertEquals("opendefencemain", NetText.reserved("Open D${c(0x00E9)}fence-Main"))
        assertEquals("", NetText.reserved("${c(0x00B7)}.$acute"))
        assertEquals("recon", NetText.fold("RECON"), "the display fold keeps its own rules")
        assertEquals("d${c(0x00ED)}rect.", NetText.fold("D${c(0x00ED)}rect."), "and keeps accents and punctuation")
    }

    @Test
    fun `a name drawn like a known feed in another script is a lookalike`() {
        val known = setOf("OBS", "ABC", "RECON", "KILO", "NATO")
        listOf(
            c(0x041E, 0x0412, 0x0405), // OBS in Cyrillic
            c(0x0410, 0x0412, 0x0421), // ABC in Cyrillic
            c(0x0391, 0x0392, 0x03F9), // ABC in Greek
            c(0x039D, 0x0391, 0x03A4, 0x039F), // NATO in Greek
            c(0xFF32, 0xFF25, 0xFF23, 0xFF2F, 0xFF2E), // RECON in fullwidth
            "RECO${c(0xFF2E)}", // RECON with a fullwidth N
            "${c(0x212A)}ILO", // KILO with the Kelvin sign
            c(0x041E, 0x0412, 0x0455), // capitals O and Ve, and a small dze
        ).forEach { assertFalse(NetText.isFeedName(it, known), "lookalike: ${codes(it)}") }
        assertTrue(NetText.isFeedName(c(0x039D, 0x0391, 0x03A4, 0x039F), emptySet()), "Greek NATO, with no Latin NATO")
    }

    @Test
    fun `the known feeds are the admin's and Data Sync's, less lookalikes and mixed names`() {
        assertEquals(
            setOf("RECON", "PLAN"),
            NetText.knownFeeds(listOf("RECON", "${cyrillicO}${cyrillicVe}S"), listOf("recon", "PLAN", "RECON", c(0x0420) + "ECON")),
        )
        assertEquals(setOf("RECON", "Recon"), NetText.knownFeeds(listOf("RECON", "Recon"), emptyList()), "both the admin's own")
        assertEquals(emptySet(), NetText.knownFeeds(emptyList(), emptyList()))
    }

    @Test
    fun `the fold drops spaces and hidden characters, reads lookalikes as Latin and lowercases`() {
        assertEquals("recon", NetText.fold(" RECON "))
        assertEquals("recon", NetText.fold("RE CON"))
        assertEquals("recon", NetText.fold("RE${c(0x180B)}CON"))
        assertEquals("recon", NetText.fold("RECON${c(0x034F)}"))
        assertEquals("obs", NetText.fold(c(0x041E, 0x0412, 0x0405)))
        assertEquals("obs", NetText.fold(c(0xFF2F, 0xFF42, 0xFF53)))
        assertEquals("i", NetText.fold("I"))
        assertEquals(c(0x00E5), NetText.fold(c(0x212B)), "the Angstrom sign is an A with a ring")
        assertEquals(c(0x0432), NetText.fold(c(0x0432)), "a small Ve is drawn like no Latin letter")
    }
}
