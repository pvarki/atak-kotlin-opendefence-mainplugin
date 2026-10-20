package fi.opendefence.atak.main.core.inbox

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FeedTallyTest {
    private val tally = FeedTally()
    private val all = { _: String -> true }

    @Test
    fun `counts each source's items, the most first`() {
        tally.add("RECON", "r1", all)
        tally.add("Direct", "d1", all)
        tally.add("Direct", "d2", all)
        assertEquals(listOf("Direct" to listOf("d1", "d2"), "RECON" to listOf("r1")), tally.take(all))
    }

    @Test
    fun `an item read meanwhile is not counted, and a source left with none is left out`() {
        tally.add("RECON", "r1", all)
        tally.add("Direct", "d1", all)
        tally.add("Direct", "d2", all)
        assertEquals(listOf("Direct" to listOf("d2")), tally.take { it == "d2" })
    }

    @Test
    fun `an item offered twice counts once, under the source it came under last`() {
        tally.add("Direct", "a", all)
        tally.add("Direct", "a", all)
        assertEquals(listOf("Direct" to listOf("a")), tally.take(all))
        tally.add("Direct", "b", all)
        tally.add("RECON", "b", all)
        assertEquals(listOf("RECON" to listOf("b")), tally.take(all), "it moved to its feed")
    }

    @Test
    fun `taking or clearing starts again`() {
        tally.add("Direct", "a", all)
        tally.take(all)
        assertTrue(tally.take(all).isEmpty())
        tally.add("Direct", "b", all)
        tally.clear()
        assertTrue(tally.take(all).isEmpty())
    }

    @Test
    fun `past the cap the items no longer unread go, so a flood holds no more than the inbox does`() {
        val inbox = ArrayDeque<String>() // an inbox of three rows, which evicts the oldest
        val small = FeedTally(cap = 3)
        for (i in 1..1_000) {
            val key = "u$i"
            inbox.addLast(key)
            if (inbox.size > 3) inbox.removeFirst()
            small.add(if (i % 2 == 0) "Direct" else "RECON", key) { it in inbox }
        }
        assertEquals(listOf("Direct" to listOf("u998", "u1000"), "RECON" to listOf("u999")), small.take(all))
    }
}
