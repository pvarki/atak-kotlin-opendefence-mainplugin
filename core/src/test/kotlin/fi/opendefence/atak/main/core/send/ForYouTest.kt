package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.inbox.MineKind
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
            Removal(RemovedBy.FEED, MineNotice(MineKind.REMOVED, "odmain-1", "T-72", "OBS", "ANDROID-cp", at = now)),
            ForYou.removed(inObs, byOdmain = false, tag = removedByCp, me = me, title = title, now = now),
        )
        val toHq = MyMark("odmain-2", null, MarkKind.POINT, Identity.HOSTILE, 0, roles = RoleSend(listOf("HQ"), setOf("ANDROID-1"), 0))
        assertEquals(
            Removal(RemovedBy.OTHER, MineNotice(MineKind.REMOVED_HERE_ONLY, "odmain-2", null, null, null, listOf("HQ"), at = now)),
            ForYou.removed(toHq, false, null, me, null, now),
        )
        assertEquals(
            Removal(RemovedBy.OTHER, MineNotice(MineKind.REMOVED, "odmain-1", "T-72", "OBS", null, at = now)),
            ForYou.removed(inObs, false, removedByCp.copy(creator = me), me, title, now),
            "a delete nobody can be named for",
        )
        val local = MyMark("odmain-3", null, MarkKind.POINT, Identity.HOSTILE, 0)
        assertEquals(Removal(RemovedBy.OTHER, null), ForYou.removed(local, false, null, me, title, now), "never left this phone: no row")
        assertNull(ForYou.removed(null, false, removedByCp, me, title, now))
        assertNull(ForYou.removed(inObs, true, removedByCp, me, title, now), "my own Undo")
        assertNull(ForYou.removed(inObs.copy(state = SendState.Removing(obs, 0)), false, removedByCp, me, title, now))
        assertNull(ForYou.removed(inObs.copy(state = SendState.Removed(RemovedBy.ME)), false, removedByCp, me, title, now))
    }
}
