package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.symbol.Identity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MarkCardTest {
    private val obs = Feed("tak-8443-ssl-OBS", "OBS")
    private val card = MarkCard()
    private val usual = SheetRow(Target(TargetKind.FEED, "OBS"), obs)

    private fun mark(
        state: SendState = SendState.Local,
        uid: String = "odmain-1",
    ) = MyMark(uid, null, MarkKind.POINT, Identity.HOSTILE, 0, state)

    private fun chips(
        state: SendState,
        access: Access = Access.OPEN,
        row: SheetRow? = usual,
        putBack: Boolean = false,
        overdue: Boolean = false,
    ) = MarkCard.chips(mark(state), access, row, putBack, overdue)

    @Test
    fun `chips stay in the owner's order, the usual target last`() {
        assertEquals(listOf(Chip.UNDO, Chip.EDIT, Chip.SEND_TO, Chip.USUAL), chips(SendState.Local).map { it.chip })
        assertTrue(chips(SendState.Local).none { it.muted })
        assertEquals(listOf(Chip.UNDO, Chip.EDIT, Chip.SEND_TO), chips(SendState.Local, row = null).map { it.chip }, "no usual target")
        assertTrue(chips(SendState.Local, row = usual.copy(mute = Mute.NOT_IN_IT)).last().muted)
        assertEquals(ChipState(Chip.TRY_AGAIN), chips(SendState.NotConfirmed(obs)).last())
    }

    @Test
    fun `a locked feed mutes Undo and Edit, and Edit waits while the mark is on its way`() {
        val locked = chips(SendState.InFeed(obs, 1), Access.LOCKED)
        assertEquals(listOf(true, true, false), locked.take(3).map { it.muted })
        assertTrue(chips(SendState.Sending(obs, 1))[1].muted)
        assertTrue(chips(SendState.Queued(obs, 1))[1].muted)
        assertFalse(chips(SendState.Sending(obs, 1))[0].muted, "Undo still removes it")
    }

    @Test
    fun `an undone mark offers only Put back, and a removal not confirmed in time offers it too`() {
        assertEquals(listOf(ChipState(Chip.PUT_BACK)), chips(SendState.Removed(RemovedBy.ME), putBack = true))
        assertEquals(emptyList(), chips(SendState.Removed(RemovedBy.ME)), "Put back lapsed")
        assertEquals(emptyList(), chips(SendState.Removed(RemovedBy.OTHER), putBack = true), "not mine to put back")
        assertEquals(emptyList(), chips(SendState.Removing(obs, 1)))
        assertEquals(listOf(ChipState(Chip.PUT_BACK)), chips(SendState.Removing(obs, 1), overdue = true))
    }

    @Test
    fun `taps count only after the guard, once, until the card changes or a sheet closes`() {
        card.placed("odmain-1", 1_000)
        assertEquals(Shape.CARD, card.shown)
        assertFalse(card.tap(1_599), "a stray tap as it appears")
        assertTrue(card.tap(1_600))
        assertFalse(card.tap(1_700), "spent")
        card.sheetClosed(2_000)
        assertFalse(card.live(2_599))
        assertTrue(card.tap(2_600))
        card.tick(3_000, mark())
        assertFalse(card.live(3_000), "the first tick only learns the state")
        card.tick(3_000, mark(SendState.Sending(obs, 1)))
        assertFalse(card.live(3_599), "changed: the guard starts over")
        assertTrue(card.live(3_600))
    }

    @Test
    fun `it hides while something else is up, and comes back with a fresh guard`() {
        card.placed("odmain-1", 0)
        card.busy(true, 1_000)
        assertEquals(Shape.HIDDEN, card.shown)
        assertFalse(card.tap(1_000))
        card.busy(false, 2_000)
        assertEquals(Shape.CARD, card.shown)
        assertFalse(card.live(2_100))
        assertTrue(card.live(2_600))
        card.busy(false, 9_000)
        assertTrue(card.live(9_000), "already closed: nothing restarts")
    }

    @Test
    fun `it never times out while the mark is not sent, and leaves two minutes after it settles`() {
        card.placed("odmain-1", 0)
        card.tick(MarkCard.SETTLED_MS * 10, mark())
        assertEquals(Shape.CARD, card.shown)
        card.tick(1_000_000, mark(SendState.InFeed(obs, 1)))
        card.tick(1_000_000 + MarkCard.SETTLED_MS - 1, mark(SendState.InFeed(obs, 1)))
        assertEquals(Shape.CARD, card.shown)
        card.tick(1_000_000 + MarkCard.SETTLED_MS, mark(SendState.InFeed(obs, 1)))
        assertEquals(Shape.GONE, card.shown)
    }

    @Test
    fun `a settled card leaves, and removing is not settled`() {
        card.placed("odmain-1", 0)
        card.tick(0, mark(SendState.Removing(obs, 1)))
        card.tick(MarkCard.SETTLED_MS, mark(SendState.Removing(obs, 1)))
        assertEquals(Shape.CARD, card.shown, "removing is not settled")
        card.tick(MarkCard.SETTLED_MS, mark(SendState.Removed(RemovedBy.ME, obs)))
        card.tick(2 * MarkCard.SETTLED_MS, mark(SendState.Removed(RemovedBy.ME, obs)))
        assertEquals(Shape.GONE, card.shown)
    }

    @Test
    fun `close ends the card and Put back with it, and the card stays gone after`() {
        card.placed("odmain-1", 0)
        card.undone(0)
        assertTrue(card.putBack)
        card.close()
        assertEquals(Shape.GONE, card.shown)
        assertFalse(card.putBack)
        assertFalse(card.tap(5_000))
        card.tick(31_000, mark(SendState.NotConfirmed(obs)))
        assertEquals(Shape.GONE, card.shown, "a failed send shows on the map, not here")
        card.placed("odmain-2", 40_000)
        assertEquals(Shape.CARD, card.shown)
    }

    @Test
    fun `Put back lapses after two minutes or at the next placement, and a new mark replaces the card`() {
        card.placed("odmain-1", 0)
        card.undone(0)
        card.tick(MarkCard.PUT_BACK_MS - 1, mark(SendState.Removed(RemovedBy.ME)))
        assertTrue(card.putBack)
        card.tick(MarkCard.PUT_BACK_MS, mark(SendState.Removed(RemovedBy.ME)))
        assertFalse(card.putBack)
        card.undone(MarkCard.PUT_BACK_MS)
        card.placed("odmain-2", MarkCard.PUT_BACK_MS + 1)
        assertFalse(card.putBack)
        assertEquals("odmain-2", card.uid)
        card.tick(MarkCard.PUT_BACK_MS + 2, mark(uid = "odmain-1"))
        assertEquals(Shape.GONE, card.shown, "another mark: the card's own is gone")
        assertNull(MarkCard().uid)
    }

    @Test
    fun `the last line says NOT SENT until TAK confirms it, and a role send its own line`() {
        val local =
            listOf(
                SendState.Local,
                SendState.Sending(obs, 1),
                SendState.Queued(obs, 1),
                SendState.NotConfirmed(obs),
                SendState.Changed(obs),
            )
        local.forEach { assertEquals(CardStatus.NOT_SENT, MarkCard.status(mark(it)), "$it") }
        val settled =
            listOf(SendState.InFeed(obs, 1), SendState.InFeed(obs, null), SendState.Removing(obs, 1), SendState.Removed(RemovedBy.ME))
        settled.forEach { assertEquals(CardStatus.STATE, MarkCard.status(mark(it)), "$it") }
        assertEquals(CardStatus.STATE, MarkCard.status(mark(SendState.Handed("fi.opendefence.fires"))), "handed on, never sent")
        val roles = RoleSend(listOf("HQ"), setOf("ANDROID-1", "ANDROID-2"), 1)
        assertEquals(CardStatus.ROLES, MarkCard.status(mark().copy(roles = roles)))
        assertEquals(CardStatus.ROLES, MarkCard.status(mark(SendState.Handed("fi.opendefence.fires")).copy(roles = roles)))
        assertEquals(CardStatus.NOT_SENT, MarkCard.status(mark(SendState.Sending(obs, 1)).copy(roles = roles)), "then sent to a feed")
        assertEquals(CardStatus.STATE, MarkCard.status(mark(SendState.InFeed(obs, 1)).copy(roles = roles)))
    }
}
