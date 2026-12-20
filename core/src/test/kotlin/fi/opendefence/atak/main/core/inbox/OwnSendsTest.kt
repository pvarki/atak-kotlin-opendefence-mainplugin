package fi.opendefence.atak.main.core.inbox

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OwnSendsTest {
    private val sent = SentSet()
    private val made = MadeSet()
    private val own = OwnSends(sent, made)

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
    fun `one of my marks is mine though the sent set let it go, from the network too`() {
        val marks = setOf("odmain-old")
        val own = OwnSends(SentSet(), MadeSet(), { it in marks })
        assertEquals(Origin.MINE, own.origin("odmain-old", 10_000, imported = false, held = false, fromMap = true))
        assertEquals(Origin.LOCAL, own.origin("odmain-old", 10_000, imported = false, held = false), "an edit here")
        assertEquals(
            Origin.MINE,
            own.origin("odmain-old", 10_000, imported = true, held = false),
            "another device's change of my mark is FOR YOU's",
        )
        assertEquals(Origin.THEIRS, own.origin("odmain-other", 10_000, imported = false, held = false, fromMap = true))
    }

    @Test
    fun `a new item naming this device its author is mine`() {
        assertEquals(Origin.MINE, own.origin("odmain-made", 0, imported = false, held = false, authored = true))
        assertEquals(Origin.THEIRS, own.origin("odmain-made", 0, imported = false, held = false, authored = false))
    }

    @Test
    fun `an authored copy from the build or the restore of an item this device never recorded is someone else's`() {
        assertEquals(Origin.THEIRS, own.origin("odmain-made", 0, imported = false, held = false, fromMap = true, authored = true))
        assertEquals(Origin.THEIRS, own.origin("odmain-made", 0, imported = true, held = false, authored = true), "an import")
    }

    @Test
    fun `a new item no import followed is noted as made here, apart from the sent set, and stays mine after a restart`() {
        assertEquals(Origin.MINE, own.origin("odmain-made", 0, imported = false, held = false, authored = true))
        assertTrue(own.added("odmain-made", 0))
        assertFalse(own.added("odmain-made", 500), "a refresh while it waits")
        assertFalse(own.made(1_999, 1_800_000_000_000L))
        assertFalse("odmain-made" in made)
        assertTrue(own.made(2_000, 1_800_000_000_000L))
        assertTrue("odmain-made" in made)
        assertFalse("odmain-made" in sent, "a sender can write the parent uid: the sent set is not theirs to fill")
        assertFalse(own.made(10_000, 1_800_000_000_000L), "noted once")
        assertFalse(own.added("odmain-made", 10_000), "made now")
        val restarted = OwnSends(sent, MadeSet.parse(made.format()).value)
        assertEquals(Origin.MINE, restarted.origin("odmain-made", 0, imported = false, held = false, fromMap = true), "the build")
        assertEquals(Origin.LOCAL, restarted.origin("odmain-made", 0, imported = false, held = false), "an edit here")
        assertEquals(Origin.THEIRS, restarted.origin("odmain-made", 0, imported = true, held = false), "a change from the network")
        assertEquals(Origin.THEIRS, restarted.origin("odmain-made", 0, imported = true, held = false, catchUp = true), "a catch-up")
        assertEquals(Origin.THEIRS, restarted.origin("odmain-made", 0, imported = true, held = true, catchUp = true), "a held catch-up")
    }

    @Test
    fun `a copy from the network takes a uid out of the made set, and one that is not from the network does not`() {
        assertTrue(own.added("odmain-made", 0))
        assertTrue(own.made(2_000, 1_800_000_000_000L))
        assertFalse(own.imported("odmain-made", network = false), "ATAK's own import")
        assertFalse(own.imported("odmain-never", network = true), "not noted")
        assertTrue("odmain-made" in made)
        assertTrue(own.imported("odmain-made", network = true), "a late import: the sender wrote the parent uid")
        assertFalse("odmain-made" in made)
        assertEquals(Origin.THEIRS, origin("odmain-made", 0, imported = true), "someone else's from then on")
        assertFalse(own.imported("odmain-made", network = true), "once")
    }

    @Test
    fun `a sent uid noted as made too is still mine by Data Sync's catch-up`() {
        sent.add("odmain-both", 1_800_000_000_000L)
        made.add("odmain-both", 1_800_000_000_000L)
        assertEquals(Origin.MINE, own.origin("odmain-both", 0, imported = true, held = false, catchUp = true))
    }

    @Test
    fun `a catch-up of an item only its author names is someone else's`() {
        assertEquals(
            Origin.THEIRS,
            own.origin("odmain-x", 0, imported = true, held = false, authored = true, catchUp = true),
        )
    }

    @Test
    fun `an add an import followed was not made here`() {
        assertTrue(own.added("odmain-copy", 0))
        own.imported("odmain-copy", network = false)
        own.imported("odmain-never", network = false)
        assertFalse(own.made(5_000, 1_800_000_000_000L))
        assertFalse("odmain-copy" in made)
    }

    @Test
    fun `only the latest adds wait, and one I sent or one of my marks never does`() {
        val own = OwnSends(sent, made, { it == "odmain-mark" })
        sent.add("odmain-sent", 1_800_000_000_000L)
        assertFalse(own.added("odmain-sent", 0))
        assertFalse(own.added("odmain-mark", 0))
        repeat(65) { assertTrue(own.added("odmain-$it", 0)) }
        assertTrue(own.made(2_000, 1_800_000_000_000L))
        assertFalse("odmain-0" in made, "the oldest add is forgotten")
        assertTrue("odmain-64" in made)
        assertFalse("odmain-mark" in made)
    }

    @Test
    fun `a report the Inbox holds is never made mine by its author, which a sender can write`() {
        assertEquals(Origin.THEIRS, own.origin("odmain-held", 0, imported = false, held = true, authored = true))
        assertEquals(Origin.THEIRS, own.origin("odmain-held", 0, imported = true, held = true, authored = true))
    }

    @Test
    fun `an item I only sent is someone else's when the network changes it`() {
        sent.add("odmain-2", 1_800_000_000_000L)
        assertEquals(Origin.THEIRS, own.origin("odmain-2", 20_000, imported = true, held = false))
    }
}
