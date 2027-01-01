package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.inbox.MineKind
import fi.opendefence.atak.main.core.inbox.MineLine
import fi.opendefence.atak.main.core.inbox.MineNotice
import fi.opendefence.atak.main.core.symbol.Identity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ForYouTest {
    private val obs = Feed("tak-8443-ssl-OBS", "OBS")
    private val me = "ANDROID-me"
    private val now = 1_800_000_000_000L
    private val title = "171242OCT26-T-72"
    private val inObs = MyMark("odmain-1", null, MarkKind.POINT, Identity.HOSTILE, 0, SendState.InFeed(obs, 1))
    private val byCp = FeedTag("OBS", now - 1_000, "ANDROID-cp", removed = false)

    @Test
    fun `my mark changed by another device in a feed is FOR YOU, with who and where`() {
        assertEquals(
            MineNotice(MineKind.CHANGED, "odmain-1", "T-72", "OBS", "ANDROID-cp", at = now),
            ForYou.changed(inObs, imported = true, catchUp = false, tag = byCp, me = me, title = title, now = now),
        )
        assertNull(ForYou.changed(null, true, false, byCp, me, title, now), "not my mark")
        assertNull(ForYou.changed(inObs, false, false, byCp, me, title, now), "changed on this device")
        assertNull(ForYou.changed(inObs, true, true, byCp, me, title, now), "a catch-up")
        assertNull(ForYou.changed(inObs, true, false, null, me, title, now), "no notice says who")
        assertNull(ForYou.changed(inObs, true, false, byCp.copy(creator = me), me, title, now), "my own echo")
        assertNull(ForYou.changed(inObs, true, false, byCp.copy(creator = null), me, title, now))
        assertNull(ForYou.changed(inObs, true, false, byCp.copy(removed = true), me, title, now))
        assertNull(ForYou.changed(inObs, true, false, byCp.copy(at = now - ForYou.FRESH_MS - 1), me, title, now), "an old notice")
        assertNull(ForYou.changed(inObs, true, false, byCp.copy(at = now + 1), me, title, now), "a notice from the future")
        assertNull(ForYou.changed(inObs, true, false, byCp, me, "T\u202E72", now)?.title, "no hidden title")
        assertNull(ForYou.changed(inObs, true, false, byCp, me, "T-72${Char(0x2028)}", now)?.title, "NetText refuses it")
        assertEquals("T-72", ForYou.changed(inObs, true, false, byCp, me, "T-72", now)?.title, "no stamp")
        assertNull(ForYou.changed(inObs, true, false, byCp, me, "171242OCT26-${Char(0x00A0)}", now)?.title, "blank after its stamp")
        assertNull(ForYou.changed(inObs, true, false, byCp, me, "O" + Char(0x0301).toString().repeat(3), now)?.title, "stacked marks")
    }

    @Test
    fun `my mark removed by the feed's owner, here only, or by someone else`() {
        val removedByCp = byCp.copy(removed = true)
        assertEquals(
            Removal(RemovedBy.FEED, MineNotice(MineKind.REMOVED, "odmain-1", "T-72", "OBS", "ANDROID-cp", at = now), alert = true),
            ForYou.removed(inObs, byOdmain = false, tag = removedByCp, me = me, title = title, now = now),
        )
        val toHq = MyMark("odmain-2", null, MarkKind.POINT, Identity.HOSTILE, 0, roles = RoleSend(listOf("HQ"), setOf("ANDROID-1"), 0))
        assertEquals(
            Removal(RemovedBy.OTHER, MineNotice(MineKind.REMOVED_HERE_ONLY, "odmain-2", null, null, null, listOf("HQ"), at = now)),
            ForYou.removed(toHq, false, null, me, null, now),
        )
        assertEquals(
            Removal(RemovedBy.OTHER, MineNotice(MineKind.REMOVED, "odmain-1", "T-72", "OBS", null, at = now)),
            ForYou.removed(inObs, false, null, me, title, now),
            "no notice, no history: a delete the feed may not have heard of",
        )
        val local = MyMark("odmain-3", null, MarkKind.POINT, Identity.HOSTILE, 0)
        assertEquals(Removal(RemovedBy.OTHER, null), ForYou.removed(local, false, null, me, title, now), "never left this phone: no row")
        assertNull(ForYou.removed(null, false, removedByCp, me, title, now))
        assertNull(ForYou.removed(inObs, true, removedByCp, me, title, now), "my own Undo")
        assertNull(ForYou.removed(inObs.copy(state = SendState.Removing(obs, 0)), false, removedByCp, me, title, now))
        assertNull(ForYou.removed(inObs.copy(state = SendState.Removed(RemovedBy.ME)), false, removedByCp, me, title, now))
    }

    @Test
    fun `a removal my feed's history names is the feed's`() {
        val cp = FeedTag("OBS", 2, "ANDROID-cp", removed = true)
        assertEquals(
            Removal(RemovedBy.FEED, MineNotice(MineKind.REMOVED, "odmain-1", "T-72", "OBS", "ANDROID-cp", at = now), alert = true),
            ForYou.removed(inObs, byOdmain = false, tag = null, me = me, title = title, now = now, history = cp),
        )
        val old = byCp.copy(removed = true, creator = "ANDROID-other", at = now - ForYou.FRESH_MS - 1)
        assertEquals(
            "ANDROID-cp",
            ForYou.removed(inObs, false, old, me, title, now, cp)?.notice?.by,
            "a stale notice is not a word on who: the history is",
        )
        val unconfirmed = inObs.copy(state = SendState.InFeed(obs, null))
        assertEquals(RemovedBy.FEED, ForYou.removed(unconfirmed, false, null, me, title, now, cp)?.by, "no notice confirmed it")
    }

    @Test
    fun `a removal I made in the feed through Data Sync is the feed's, with no row`() {
        val notice = byCp.copy(removed = true, creator = me)
        val history = FeedTag("OBS", 2, me, removed = true)
        val expected = Removal(RemovedBy.FEED, null)
        for ((how, tag, listed) in listOf(Triple("a fresh notice", notice, null), Triple("my feed's history", null, history))) {
            assertEquals(expected, ForYou.removed(inObs, false, tag, me, title, now, listed), how)
            assertEquals(expected, ForYou.removed(inObs, false, tag, me, title, now, listed, wait = true), "$how: no wait, no row")
        }
        val another = ForYou.removed(inObs, false, byCp.copy(removed = true), me, title, now)
        assertEquals(true, another?.alert, "another device: a banner")
        assertEquals(MineLine.REMOVED_BY_FEED, MineLine.of(another?.notice!!, feedShown = true), "another device: a row")
        val unknown = ForYou.removed(inObs, false, null, me, title, now)?.notice!!
        assertEquals(MineLine.LEFT_IN, MineLine.of(unknown, feedShown = true), "no word at all: the feed may still have it")
    }

    @Test
    fun `an unknown device uid never hides a removal row`() {
        val removal = ForYou.removed(inObs, false, byCp.copy(removed = true, creator = "ANDROID-me"), "", title, now)
        assertEquals(RemovedBy.FEED, removal?.by)
        assertEquals(true, removal?.alert)
        assertEquals("ANDROID-me", removal?.notice?.by)
    }

    @Test
    fun `history read before the mark was confirmed, of another feed or not a removal says nothing`() {
        val cp = FeedTag("OBS", 2, "ANDROID-cp", removed = true)
        for (
        history in
        listOf(
            cp.copy(at = 0),
            cp.copy(creator = null),
            cp.copy(creator = "bad uid"),
            cp.copy(feed = "RECON"),
            cp.copy(removed = false),
        )
        ) {
            val left = Removal(RemovedBy.OTHER, MineNotice(MineKind.REMOVED, "odmain-1", "T-72", "OBS", null, at = now))
            assertEquals(left, ForYou.removed(inObs, false, null, me, title, now, history), "$history")
        }
    }

    @Test
    fun `with no word on who, a removal from a feed waits while asked to`() {
        val waits = Removal(RemovedBy.OTHER, null, waits = true)
        assertEquals(waits, ForYou.removed(inObs, false, null, me, title, now, wait = true))
        val cp = FeedTag("OBS", 2, "ANDROID-cp", removed = true)
        assertEquals(RemovedBy.FEED, ForYou.removed(inObs, false, null, me, title, now, cp, wait = true)?.by, "history has the word")
        val fresh = byCp.copy(removed = true)
        assertEquals(RemovedBy.FEED, ForYou.removed(inObs, false, fresh, me, title, now, wait = true)?.by, "a fresh notice has it")
        val local = MyMark("odmain-3", null, MarkKind.POINT, Identity.HOSTILE, 0)
        assertEquals(Removal(RemovedBy.OTHER, null), ForYou.removed(local, false, null, me, title, now, wait = true), "no feed: no wait")
        val toHq = MyMark("odmain-2", null, MarkKind.POINT, Identity.HOSTILE, 0, roles = RoleSend(listOf("HQ"), setOf("ANDROID-1"), 0))
        assertEquals(MineKind.REMOVED_HERE_ONLY, ForYou.removed(toHq, false, null, me, null, now, wait = true)?.notice?.kind)
        assertEquals(false, ForYou.removed(inObs, false, null, me, title, now)?.waits, "not asked to")
    }

    @Test
    fun `a first send held here reached no feed, so its removal names none`() {
        val held = inObs.copy(state = SendState.Queued(obs))
        val none = Removal(RemovedBy.OTHER, null)
        assertEquals(none, ForYou.removed(held, false, null, me, title, now), "offline")
        assertEquals(none, ForYou.removed(held, false, null, me, title, now, wait = true), "no wait")
        val cp = FeedTag("OBS", 2, "ANDROID-cp", removed = true)
        assertEquals(none, ForYou.removed(held, false, null, me, title, now, cp), "a feed it never reached")
        val toHq = held.copy(roles = RoleSend(listOf("HQ"), setOf("ANDROID-1"), 0))
        assertEquals(
            Removal(RemovedBy.OTHER, MineNotice(MineKind.REMOVED_HERE_ONLY, "odmain-1", "T-72", null, null, listOf("HQ"), at = now)),
            ForYou.removed(toHq, false, null, me, title, now),
        )
        val left = Removal(RemovedBy.OTHER, MineNotice(MineKind.REMOVED, "odmain-1", "T-72", "OBS", null, at = now))
        for (state in listOf(SendState.Queued(obs, Held.AGAIN), SendState.Queued(obs, Held.UPDATE))) {
            val queued = inObs.copy(state = state)
            assertEquals(left, ForYou.removed(queued, false, null, me, title, now), "the feed may have it: $state")
            val waits = ForYou.removed(queued, false, null, me, title, now, wait = true)
            assertEquals(Removal(RemovedBy.OTHER, null, waits = true), waits, "$state")
        }
    }

    @Test
    fun `a feed gone is one row naming it, with the count`() {
        assertEquals(
            MineNotice(MineKind.FEED_GONE, "odmain-1", null, "OBS", null, at = now, count = 2),
            ForYou.feedGone("odmain-1", 2, "OBS", now),
        )
    }
}
