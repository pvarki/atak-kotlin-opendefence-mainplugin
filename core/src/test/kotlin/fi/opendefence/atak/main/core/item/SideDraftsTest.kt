package fi.opendefence.atak.main.core.item

import fi.opendefence.atak.main.core.palette.Favourite
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.Status
import fi.opendefence.atak.main.core.symbol.SymbolSet
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SideDraftsTest {
    private val infantry = MilSymbol(Identity.UNKNOWN, SymbolSet.LAND_UNIT, "121100", echelon = Echelon.SECTION)
    private val contact = SideDraft(MarkDraft(infantry, Favourite(infantry, "Infantry")), null, "ME")
    private val squad = MilSymbol(Identity.FRIEND, SymbolSet.LAND_UNIT, "121100", echelon = Echelon.SECTION)
    private val own = SideDraft(MarkDraft(squad, Favourite(squad, "1R/1J", "odmain-1r", "k-1r")), "k-1r", "ME")
    private val opened = mutableListOf<Identity>()

    private fun opening(identity: Identity): SideDraft {
        opened.add(identity)
        return if (identity == Identity.FRIEND) own else SideDraft(MarkDraft.plain(identity), null, "ME")
    }

    @Test
    fun `among the contacts the mark is re-identified and nothing waits`() {
        val hostile = SideDrafts(contact).picked(Identity.HOSTILE, ::opening)
        assertEquals(SideDrafts(contact.copy(draft = contact.draft.reidentified(Identity.HOSTILE))), hostile)
        assertEquals(Identity.HOSTILE, hostile.shown.draft.symbol.identity)
        assertEquals(emptyList(), opened)
    }

    @Test
    fun `our own side opens as its opening gives it the first time, and the contact waits`() {
        val friendly = SideDrafts(contact).picked(Identity.FRIEND, ::opening)
        assertEquals(own, friendly.shown)
        assertEquals(contact, friendly.away)
        assertEquals(listOf(Identity.FRIEND), opened)
    }

    @Test
    fun `back on a contact side the contact comes back as left, as the side picked`() {
        val friendly = SideDrafts(contact).picked(Identity.FRIEND, ::opening)
        val picked = friendly.copy(shown = friendly.shown.copy(owner = "BRAVO", unit = "k-2r"))
        val neutral = picked.picked(Identity.NEUTRAL, ::opening)
        assertEquals(contact.copy(draft = contact.draft.reidentified(Identity.NEUTRAL)), neutral.shown)
        assertEquals(picked.shown, neutral.away, "our own waits as it was left")
        val again = neutral.picked(Identity.FRIEND, ::opening)
        assertEquals(picked.shown, again.shown)
        assertEquals(listOf(Identity.FRIEND), opened, "opened once")
    }

    @Test
    fun `the state shown crosses over, and no unit or owner does`() {
        val anticipated = contact.copy(draft = contact.draft.copy(symbol = infantry.copy(status = Status.ANTICIPATED)), owner = "ME")
        val friendly = SideDrafts(anticipated).picked(Identity.FRIEND, ::opening)
        assertEquals(Status.ANTICIPATED, friendly.shown.draft.symbol.status)
        assertEquals(own.draft.favourite, friendly.shown.draft.favourite)
        assertEquals("k-1r", friendly.shown.unit)
        val back = friendly.picked(Identity.UNKNOWN, ::opening).shown
        assertNull(back.unit)
        assertNull(back.draft.favourite?.unit, "a contact never moves an own unit's mark")
    }

    @Test
    fun `a popup opened on our own side opens a contact the first time`() {
        val unknown = SideDrafts(own).picked(Identity.UNKNOWN, ::opening)
        assertEquals(MarkDraft.plain(Identity.UNKNOWN), unknown.shown.draft)
        assertEquals(own, unknown.away)
        assertEquals(listOf(Identity.UNKNOWN), opened)
    }
}
