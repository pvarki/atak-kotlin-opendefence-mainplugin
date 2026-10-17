package fi.opendefence.atak.main.core.config

import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.SymbolSet
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class DraftTest {
    private val company = MilSymbol(Identity.FRIEND, SymbolSet.LAND_UNIT, "121100", Echelon.COMPANY).sidc

    // The list with its top unit named [name]: one state per name.
    private fun state(name: String) = Setup(Orbat.parse("k|$name|$company|"), emptyMap(), null)

    private val accepted = Setup(state("1K").orbat, emptyMap(), SetupMeta(5, 100, "OMEGA", "ab12cd34"))
    private val draft = Draft(5, "ab12cd34", accepted)

    private fun assertSameDraft(
        expected: Draft,
        actual: Draft?,
    ) {
        assertEquals(expected.format(), actual?.format())
        assertEquals(expected.baseVersion, actual?.baseVersion)
        assertEquals(expected.setupId, actual?.setupId)
        assertEquals(expected.setup, actual?.setup)
        assertEquals(expected.undos, actual?.undos)
    }

    @Test
    fun `a draft starts from the accepted list, without its meta`() {
        assertEquals(5L, draft.baseVersion)
        assertEquals("ab12cd34", draft.setupId)
        assertEquals(state("1K"), draft.setup)
        assertNull(draft.setup.meta)
        assertTrue(draft.undos.isEmpty())
        assertNull(draft.undo())
    }

    @Test
    fun `each edit is one undo step, and an edit that changes nothing is none`() {
        val edited = draft.edit(state("2K"))
        assertEquals(listOf(state("1K")), edited.undos)
        assertSame(edited, edited.edit(state("2K")))
        assertSame(edited, edited.edit(Setup(state("2K").orbat, emptyMap(), accepted.meta)), "a meta is not an edit")
        val back = edited.undo()!!
        assertEquals(state("1K"), back.setup)
        assertTrue(back.undos.isEmpty())
        assertEquals(5L, back.baseVersion)
        assertEquals("ab12cd34", back.setupId)
    }

    @Test
    fun `undo keeps the last 30 steps`() {
        var many = draft
        (2..36).forEach { many = many.edit(state("${it}K")) }
        assertEquals(Draft.MAX_UNDO, many.undos.size)
        repeat(Draft.MAX_UNDO) { many = many.undo()!! }
        assertEquals(state("6K"), many.setup, "the five oldest steps are gone")
        assertNull(many.undo())
    }

    @Test
    fun `a draft goes to private files and comes back the same`() {
        val edited = draft.edit(state("2K")).edit(state("3K"))
        assertSameDraft(edited, Draft.parse(edited.format()))
        val first = Draft(0, null, Setup.BUILT_IN)
        assertSameDraft(first, Draft.parse(first.format()))
        assertTrue(first.format().startsWith("1|0|\nodmain_orbat\n"))
        var full = draft
        (1..40).forEach { full = full.edit(state("${it}K")) }
        assertSameDraft(full, Draft.parse(full.format()))
    }

    @Test
    fun `text that is not exactly a draft is refused`() {
        val body = draft.edit(state("2K")).format().substringAfter('\n')
        listOf(
            null,
            "",
            "x".repeat((Draft.MAX_UNDO + 1) * Setup.MAX_TEXT + 1),
            "2|5|ab12cd34\n$body", // an unknown format
            "1|05|ab12cd34\n$body",
            "1|5|AB12CD34\n$body",
            "1|5\n$body",
            "1|5|ab12cd34", // no setup
            "1|5|ab12cd34\n${accepted.format()}", // a meta line before the first setup
            "1|5|ab12cd34\n$body\nx|y", // a skipped line
            "1|5|ab12cd34\n" + List(Draft.MAX_UNDO + 2) { state("1K").format() }.joinToString("\n"), // too many steps
        ).forEach { assertNull(Draft.parse(it), it?.take(40)) }
    }

    @Test
    fun `a draft is only made from valid fields`() {
        assertFailsWith<IllegalArgumentException> { Draft(-1, null, accepted) }
        assertFailsWith<IllegalArgumentException> { Draft(5, "AB12CD34", accepted) }
    }
}
