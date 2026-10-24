package fi.opendefence.atak.main.core.inbox

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OwnSendsTest {
    private val sent = SentSet()
    private val own = OwnSends(sent)

    private fun origin(
        uid: String,
        now: Long,
        imported: Boolean = false,
        held: Boolean = false,
    ) = own.origin(uid, now, imported, held)

    @Test
    fun `my send's echo on the map is mine, a later import is someone else's`() {
        own.sent("odmain-1", 1_800_000_000_000L, 10_000)
        assertTrue("odmain-1" in sent)
        assertEquals(Origin.MINE, origin("odmain-1", 10_000))
        assertEquals(Origin.MINE, origin("odmain-1", 15_000, imported = true), "the echo comes as an import too")
        assertEquals(Origin.THEIRS, origin("odmain-1", 15_001, imported = true), "an update from the network")
        assertEquals(Origin.THEIRS, origin("odmain-1", 9_999, imported = true), "before the send: the clock is monotonic")
    }

    @Test
    fun `my mark edited here after its echo is never taken in, unless the Inbox holds it`() {
        own.sent("odmain-1", 1_800_000_000_000L, 10_000)
        assertEquals(Origin.LOCAL, origin("odmain-1", 16_000), "ATAK's details refresh it")
        assertEquals(Origin.THEIRS, origin("odmain-1", 16_000, held = true), "someone else's report of it, already held")
        sent.add("odmain-2", 1_800_000_000_000L)
        assertEquals(Origin.LOCAL, origin("odmain-2", 0), "sent before ODMain started")
    }

    @Test
    fun `built from the map, a uid I sent is mine, and one I never sent never is`() {
        sent.add("odmain-2", 1_800_000_000_000L)
        assertEquals(Origin.MINE, own.origin("odmain-2", 0, imported = false, held = false, fromMap = true))
        assertEquals(Origin.THEIRS, own.origin("other", 0, imported = false, held = false, fromMap = true))
        assertEquals(Origin.THEIRS, origin("other", 0), "whatever changes it")
    }

    @Test
    fun `only the latest sends wait for their echo`() {
        repeat(65) { own.sent("odmain-$it", 1_800_000_000_000L, 1_000) }
        assertEquals(Origin.LOCAL, origin("odmain-0", 1_000), "the oldest pending send is forgotten")
        assertEquals(Origin.MINE, origin("odmain-64", 1_000))
        own.sent("odmain-1", 1_800_000_000_000L, 2_000)
        assertEquals(Origin.MINE, origin("odmain-1", 6_500), "a send again restarts its window")
    }

    @Test
    fun `one of my marks is mine though the sent set let it go`() {
        val marks = setOf("odmain-old")
        val own = OwnSends(SentSet(), { it in marks })
        assertEquals(Origin.MINE, own.origin("odmain-old", 10_000, imported = false, held = false, fromMap = true))
        assertEquals(Origin.LOCAL, own.origin("odmain-old", 10_000, imported = false, held = false), "an edit here")
        assertEquals(Origin.THEIRS, own.origin("odmain-old", 10_000, imported = true, held = false), "an update from the network")
        assertEquals(Origin.THEIRS, own.origin("odmain-other", 10_000, imported = false, held = false, fromMap = true))
    }
}
