package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.handoff.FiresRegistry
import fi.opendefence.atak.main.core.item.Answer
import fi.opendefence.atak.main.core.item.RequestState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HeldAnswersTest {
    private val fires = Feed("tak-8443-ssl-FIRES", "FIRES")
    private val plan = Feed("tak-8443-ssl-PLAN", "PLAN")
    private val answer = Answer("r1", RequestState.ACCEPTED, "Launched 1412", "Drones")
    private val everything: (String) -> Answer? = { answer }
    private val held = HeldAnswers()

    // Every feed's server up, as the tests say unless they say other.
    private fun HeldAnswers.take(
        writable: Set<Feed>,
        kept: (String) -> Answer?,
    ) = take(writable, { true }, kept)

    @Test
    fun `an answer held again replaces the old one and is the newest`() {
        held.hold("a", fires, answer)
        held.hold("b", fires, answer)
        held.hold("a", plan, answer)
        assertEquals(listOf(HeldAnswer("b", fires, answer), HeldAnswer("a", plan, answer)), held.entries, "oldest first")
        val taken = held.take(setOf(fires, plan), everything)
        assertEquals(mapOf(fires to listOf("b"), plan to listOf("a")), taken.byFeed)
        assertEquals(listOf(fires, plan), taken.byFeed.keys.toList(), "b was held before the second a")
        assertEquals(0, taken.dropped)
    }

    @Test
    fun `past the limit the oldest answer is pushed out, once, and counted`() {
        (1..FiresRegistry.MAX_HELD).forEach { assertEquals(0, held.hold("a$it", fires, answer)) }
        assertEquals(1, held.hold("new", fires, answer))
        assertEquals(0, held.hold("a2", fires, answer), "a uid held again takes no new room")
        val uids = held.take(setOf(fires), everything).byFeed.getValue(fires)
        assertEquals(FiresRegistry.MAX_HELD, uids.size)
        assertFalse("a1" in uids, "the oldest went")
        assertEquals("a3", uids.first())
        assertEquals(listOf("new", "a2"), uids.takeLast(2), "the newest last")
    }

    @Test
    fun `a smaller limit pushes out the oldest first`() {
        val small = HeldAnswers(limit = 2)
        assertEquals(0, small.hold("a", fires, answer))
        assertEquals(0, small.hold("b", fires, answer))
        assertEquals(1, small.hold("c", fires, answer))
        assertEquals(listOf("b", "c"), small.take(setOf(fires), everything).byFeed.getValue(fires))
    }

    @Test
    fun `take drops an unwritable feed and an item gone, counts them, groups the rest by feed and empties the queue`() {
        held.hold("gone", fires, answer)
        held.hold("a", fires, answer)
        held.hold("closed", plan, answer)
        held.hold("b", fires, answer)
        val taken = held.take(setOf(fires)) { if (it == "gone") null else answer }
        assertEquals(mapOf(fires to listOf("a", "b")), taken.byFeed)
        assertEquals(2, taken.dropped)
        assertEquals(2, taken.due)
        assertTrue(held.isEmpty, "nothing is held after take, sent or dropped")
        assertTrue(held.take(setOf(fires), everything).byFeed.isEmpty())
    }

    @Test
    fun `take drops an answer whose item carries another answer, or none, and counts it`() {
        held.hold("mine", fires, answer)
        held.hold("replaced", fires, answer)
        held.hold("gone", fires, answer)
        // Another device's answer took the uid of "replaced"; "gone" is not on the map, or holds no answer.
        val kept = mapOf("mine" to answer, "replaced" to answer.copy(line = "Aborted"))
        val taken = held.take(setOf(fires)) { kept[it] }
        assertEquals(mapOf(fires to listOf("mine")), taken.byFeed)
        assertEquals(2, taken.dropped)
        assertTrue(held.isEmpty)
    }

    @Test
    fun `an answer whose feed's server is down stays held, the rest of the queue goes`() {
        held.hold("a", fires, answer)
        held.hold("b", plan, answer)
        held.hold("c", fires, answer)
        val taken = held.take(setOf(fires, plan), { it == fires }, everything)
        assertEquals(mapOf(fires to listOf("a", "c")), taken.byFeed)
        assertEquals(0, taken.dropped)
        assertEquals(listOf(HeldAnswer("b", plan, answer)), held.entries, "held on")
        assertEquals(mapOf(plan to listOf("b")), held.take(setOf(fires, plan), { true }, everything).byFeed, "once its server is up")
        assertTrue(held.isEmpty)
    }

    @Test
    fun `an answer held again keeps the newest`() {
        val newer = answer.copy(state = RequestState.DONE, line = "Landed")
        held.hold("a", fires, answer)
        held.hold("a", fires, newer)
        assertEquals(listOf(HeldAnswer("a", fires, newer)), held.entries)
        assertEquals(1, held.take(setOf(fires)) { newer }.due)
    }

    @Test
    fun `take with nothing held finds nothing`() {
        assertTrue(held.isEmpty)
        val taken = held.take(setOf(fires), everything)
        assertTrue(taken.byFeed.isEmpty())
        assertEquals(0, taken.dropped)
        assertEquals(0, taken.due)
    }

    @Test
    fun `an answer sent on its own is held no more`() {
        held.hold("a", fires, answer)
        held.hold("b", fires, answer)
        held.sent("a")
        held.sent("never held")
        assertFalse(held.isEmpty)
        assertEquals(mapOf(fires to listOf("b")), held.take(setOf(fires), everything).byFeed)
        held.hold("c", fires, answer)
        held.sent("c")
        assertTrue(held.isEmpty)
    }
}
