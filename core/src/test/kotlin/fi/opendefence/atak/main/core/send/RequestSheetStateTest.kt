package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.handoff.FiresChoice
import fi.opendefence.atak.main.core.handoff.FiresForm
import fi.opendefence.atak.main.core.handoff.FiresOption
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RequestSheetStateTest {
    private val task = FiresChoice("Task", listOf(FiresOption("recon", "Recon"), FiresOption("strike", "Strike")))
    private val rounds = FiresChoice("Rounds", listOf(FiresOption("one", "One"), FiresOption("two", "Two")), first = 1)
    private val only = FiresChoice("Unit", listOf(FiresOption("mine", "Mine")), first = FiresChoice.NONE)
    private val blank = FiresChoice("Target", listOf(FiresOption("a", "A"), FiresOption("b", "B")), first = FiresChoice.NONE)

    private fun state(
        providers: Int = 2,
        first: Int = 0,
        feeds: FireFeeds = FireFeeds.ONE,
    ) = RequestSheetState(providers, first, feeds)

    // A state whose chosen plugin answered [form], through its latest ask.
    private fun answered(
        form: FiresForm,
        feeds: FireFeeds = FireFeeds.ONE,
    ) = state(feeds = feeds).also { assertTrue(it.answered(it.load(), form)) }

    @Test
    fun `it opens waiting on the plugin chosen first, with Send off and nothing to say`() {
        val s = state(providers = 3, first = 2)
        assertEquals(2, s.chosen)
        assertEquals(RequestShown.WAITING, s.shown)
        assertNull(s.form)
        assertTrue(s.picks.isEmpty())
        assertFalse(s.sendEnabled)
        assertNull(s.toAsk())
        assertNull(s.reason)
        assertEquals(RequestLine.Quiet, s.line { error("not asked") })
        assertFalse(s.closed)
        assertFalse(s.sentOnce)
        assertFailsWith<IllegalArgumentException> { state(providers = 0, first = 0) }
        assertFailsWith<IllegalArgumentException> { state(providers = 2, first = 2) }
    }

    @Test
    fun `an answer takes the plugin's defaults, a choice of one option counts as picked`() {
        val s = answered(FiresForm(listOf(task, rounds, only)))
        assertEquals(RequestShown.ANSWERED, s.shown)
        assertEquals(listOf(0, 1, 0), s.picks, "Task: the first option; Rounds: the second; Unit: its only one")
        val none = answered(FiresForm(listOf(blank)))
        assertEquals(listOf(-1), none.picks, "the plugin chose none: the user picks")
    }

    @Test
    fun `no answer reads as none, with Send off`() {
        val s = state()
        assertTrue(s.answered(s.load(), null))
        assertEquals(RequestShown.NO_ANSWER, s.shown)
        assertNull(s.form)
        assertTrue(s.picks.isEmpty())
        assertFalse(s.sendEnabled)
        assertEquals(RequestLine.Quiet, s.line { false })
    }

    @Test
    fun `an answer to an older call, or after the sheet closed, is dropped`() {
        val s = state()
        val first = s.load()
        val second = s.choose(1)
        assertEquals(1, s.chosen)
        assertFalse(s.answered(first, FiresForm(listOf(task))), "the switch moved since")
        assertEquals(RequestShown.WAITING, s.shown)
        assertNull(s.form)
        assertTrue(s.answered(second, FiresForm(listOf(rounds))))
        s.close()
        assertTrue(s.closed)
        val third = s.load()
        assertFalse(s.answered(third, FiresForm(listOf(task))), "closed")
        assertEquals(RequestShown.WAITING, s.shown)
    }

    @Test
    fun `the switch asks the new plugin again and forgets the old answer, picks and refusal`() {
        val s = answered(FiresForm(listOf(task)))
        s.refused(AskRefusal.FEED)
        assertEquals(AskRefusal.FEED, s.refusal)
        val call = s.choose(1)
        assertEquals(RequestShown.WAITING, s.shown)
        assertNull(s.form)
        assertTrue(s.picks.isEmpty())
        assertNull(s.refusal)
        assertEquals(call, s.call)
        s.choose(1)
        assertTrue(s.call > call, "a tap on the segment already chosen asks again")
        assertFailsWith<IllegalArgumentException> { s.choose(2) }
        assertEquals(1, s.chosen)
    }

    @Test
    fun `a pick changes one choice, only on the form it was drawn for, and only to an option there is`() {
        val s = answered(FiresForm(listOf(task, rounds)))
        val call = s.call
        assertTrue(s.pick(call, 0, 1))
        assertEquals(listOf(1, 1), s.picks)
        assertFalse(s.pick(call, 2, 0), "no such choice")
        assertFalse(s.pick(call, 0, 2), "no such option")
        assertFalse(s.pick(call, 0, -1))
        assertFalse(s.pick(call, -1, 0))
        assertEquals(listOf(1, 1), s.picks)
        s.load()
        assertFalse(s.pick(call, 0, 0), "the plugin was asked again since")
        val again = state()
        assertFalse(again.pick(again.load(), 0, 0), "nothing answered yet")
        val closed = answered(FiresForm(listOf(task)))
        closed.close()
        assertFalse(closed.pick(closed.call, 0, 1))
        assertEquals(listOf(0), closed.picks)
    }

    @Test
    fun `Send is on only with an answer that allows it, a feed to send to and a pick on every choice`() {
        assertTrue(answered(FiresForm(listOf(task, rounds))).sendEnabled)
        assertTrue(answered(FiresForm()).sendEnabled, "a plugin with no choices")
        assertFalse(answered(FiresForm(listOf(task)), FireFeeds.NONE).sendEnabled, "no feed")
        assertFalse(answered(FiresForm(listOf(task)), FireFeeds.TWO).sendEnabled, "two feeds")
        assertFalse(answered(FiresForm(listOf(task), send = false, why = "Out of rounds")).sendEnabled, "the plugin says no")
        val blanks = answered(FiresForm(listOf(task, blank)))
        assertFalse(blanks.sendEnabled, "one choice has no pick")
        assertTrue(blanks.pick(blanks.call, 1, 0))
        assertTrue(blanks.sendEnabled)
        val waiting = state()
        waiting.load()
        assertFalse(waiting.sendEnabled)
    }

    @Test
    fun `a tap on Send asks the chosen plugin for the values and labels picked, once`() {
        val s = state(providers = 3, first = 1)
        assertTrue(s.answered(s.load(), FiresForm(listOf(task, rounds, only))))
        assertTrue(s.pick(s.call, 0, 1))
        val ask = assertNotNull(s.toAsk())
        assertEquals(1, ask.provider)
        assertEquals(listOf("strike", "two", "mine"), ask.values)
        assertEquals(listOf("Strike", "Two", "Mine"), ask.labels)
        s.refused(AskRefusal.FEED)
        assertNotNull(s.toAsk(), "a refused Send stays live, so the user can try again")
        s.sent()
        assertTrue(s.sentOnce)
        assertNull(s.toAsk(), "one request per tap that worked")
    }

    @Test
    fun `Send asks nothing while it is off`() {
        assertNull(answered(FiresForm(listOf(blank))).toAsk())
        assertNull(answered(FiresForm(listOf(task)), FireFeeds.NONE).toAsk())
        assertNull(answered(FiresForm(listOf(task), send = false, why = "No")).toAsk())
    }

    @Test
    fun `the plugin's reason shows in Send's place only when its answer turns Send off`() {
        assertEquals("Out of rounds", answered(FiresForm(send = false, why = "Out of rounds")).reason)
        assertNull(answered(FiresForm(listOf(task))).reason)
        val waiting = state()
        waiting.load()
        assertNull(waiting.reason)
    }

    @Test
    fun `the line says first that no feed is writable, whatever else is wrong`() {
        assertEquals(RequestLine.NoFeed(two = false), answered(FiresForm(listOf(task)), FireFeeds.NONE).line { true })
        val two = answered(FiresForm(listOf(task)), FireFeeds.TWO)
        assertEquals(RequestLine.NoFeed(two = true), two.line { false })
        two.refused(AskRefusal.ITEM)
        assertEquals(RequestLine.NoFeed(two = true), two.line { false }, "the feed wins over a refusal")
    }

    @Test
    fun `the line says why a Send did nothing, in the sheet's words`() {
        val s = answered(FiresForm(listOf(blank)))
        s.refused(AskRefusal.ITEM)
        assertEquals(RequestLine.MarkGone, s.line { error("not asked") })
        s.refused(AskRefusal.PLUGIN)
        assertEquals(RequestLine.NoAnswer, s.line { error("not asked") })
        s.refused(AskRefusal.FEED)
        assertEquals(RequestLine.NoFeed(two = false), s.line { false }, "the feed is read when the line is drawn")
        assertEquals(RequestLine.NoFeed(two = true), s.line { true })
        s.load()
        assertEquals(RequestLine.Quiet, s.line { error("not asked") }, "asking the plugin again clears it")
    }

    @Test
    fun `the line says no TAK server is connected only when nothing else is to be said, read as it is drawn`() {
        var offline = true
        val s = RequestSheetState(2, 0, FireFeeds.ONE) { offline }
        assertEquals(RequestLine.Offline, s.line { false }, "the plugin has not answered")
        assertTrue(s.answered(s.load(), FiresForm(listOf(blank))))
        assertEquals(RequestLine.Pick("Target"), s.line { false }, "a pick wanted comes first")
        assertTrue(s.pick(s.call, 0, 0))
        assertEquals(RequestLine.Offline, s.line { false })
        offline = false
        assertEquals(RequestLine.Quiet, s.line { false }, "a server came while the sheet was open")
        offline = true
        s.refused(AskRefusal.FEED)
        assertEquals(RequestLine.NoFeed(two = false), s.line { false }, "a refusal comes first")
        val none = RequestSheetState(2, 0, FireFeeds.NONE) { offline }
        assertEquals(RequestLine.NoFeed(two = false), none.line { false }, "no feed comes first")
        assertEquals(RequestLine.Quiet, state().line { error("not asked") }, "a state with no connection to read says nothing")
    }

    @Test
    fun `the line names the first choice without a pick, and only while the plugin lets Send be`() {
        val s =
            answered(FiresForm(listOf(task, blank, FiresChoice("Fuze", listOf(FiresOption("x", "X"), FiresOption("y", "Y")), first = -1))))
        assertEquals(RequestLine.Pick("Target"), s.line { false })
        assertTrue(s.pick(s.call, 1, 0))
        assertEquals(RequestLine.Pick("Fuze"), s.line { false })
        assertTrue(s.pick(s.call, 2, 1))
        assertEquals(RequestLine.Quiet, s.line { false })
        val off = answered(FiresForm(listOf(blank), send = false, why = "No"))
        assertEquals(RequestLine.Quiet, off.line { false }, "the plugin's reason shows instead")
    }
}
