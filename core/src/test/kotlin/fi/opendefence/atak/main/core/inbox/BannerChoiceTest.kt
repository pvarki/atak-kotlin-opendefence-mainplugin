package fi.opendefence.atak.main.core.inbox

import kotlin.test.Test
import kotlin.test.assertEquals

class BannerChoiceTest {
    private val kinds = listOf(Level.CLOSE, Level.NEAR, Level.URGENT)

    // The unread rows of [level]'s kind, [n] of them, and none of the others.
    private fun choose(
        level: Level,
        count: Int,
        lastUnread: Boolean,
        n: Int,
    ): BannerChoice =
        BannerChoice.of(
            level,
            count,
            lastUnread,
            close = if (level == Level.CLOSE) n else 0,
            near = if (level == Level.NEAR) n else 0,
            urgent = if (level == Level.URGENT) n else 0,
        )

    @Test
    fun `one offer whose row is still unread shows that row`() {
        for (level in kinds) {
            for (n in 0..2) {
                assertEquals(BannerChoice.SingleLast, choose(level, 1, lastUnread = true, n = n), "$level with $n unread")
            }
        }
    }

    @Test
    fun `no rows of the kind shows nothing`() {
        for (level in kinds) {
            assertEquals(BannerChoice.None, choose(level, 1, lastUnread = false, n = 0), "$level, one offer")
            assertEquals(BannerChoice.None, choose(level, 2, lastUnread = true, n = 0), "$level, two offers")
            assertEquals(BannerChoice.None, choose(level, 0, lastUnread = false, n = 0), "$level, no offer")
        }
    }

    @Test
    fun `one row of the kind shows the first of it`() {
        for (level in kinds) {
            assertEquals(BannerChoice.SingleFirst(level), choose(level, 1, lastUnread = false, n = 1), "$level, one offer")
            assertEquals(BannerChoice.SingleFirst(level), choose(level, 2, lastUnread = true, n = 1), "$level, two offers")
            assertEquals(BannerChoice.SingleFirst(level), choose(level, 0, lastUnread = false, n = 1), "$level, no offer")
        }
    }

    @Test
    fun `two rows of the kind show them merged, an urgent request among them`() {
        for (level in kinds) {
            assertEquals(BannerChoice.Merged(level, 2), choose(level, 1, lastUnread = false, n = 2), "$level, one offer")
            assertEquals(BannerChoice.Merged(level, 2), choose(level, 2, lastUnread = true, n = 2), "$level, two offers")
            assertEquals(BannerChoice.Merged(level, 2), choose(level, 0, lastUnread = false, n = 2), "$level, no offer")
        }
        assertEquals(
            BannerChoice.Merged(Level.URGENT, 2),
            choose(Level.URGENT, 2, lastUnread = false, n = 2),
            "the banner this was missing",
        )
    }

    @Test
    fun `the counts of another kind are no reason for a banner`() {
        assertEquals(BannerChoice.None, BannerChoice.of(Level.URGENT, 2, lastUnread = false, close = 3, near = 2, urgent = 0))
        assertEquals(
            BannerChoice.SingleFirst(Level.NEAR),
            BannerChoice.of(Level.NEAR, 2, lastUnread = false, close = 3, near = 1, urgent = 2),
        )
        assertEquals(
            BannerChoice.Merged(Level.CLOSE, 3),
            BannerChoice.of(Level.CLOSE, 5, lastUnread = false, close = 3, near = 1, urgent = 2),
        )
    }

    @Test
    fun `a feed or my mark keeps its own banner and the choice says none`() {
        for (level in listOf(Level.FEED, Level.MY_MARK)) {
            for (n in 0..2) {
                assertEquals(
                    BannerChoice.None,
                    BannerChoice.of(level, 1, lastUnread = true, close = n, near = n, urgent = n),
                    "$level with $n",
                )
                assertEquals(
                    BannerChoice.None,
                    BannerChoice.of(level, 2, lastUnread = false, close = n, near = n, urgent = n),
                    "$level with $n",
                )
            }
        }
    }

    @Test
    fun `a stronger held alert is kept, whichever came later`() {
        val close = HeldAlert(Alert(Action.BUZZ_AND_BANNER, Level.CLOSE, 1, alarm = true), 100, "a")
        val urgent = HeldAlert(Alert(Action.BUZZ_AND_BANNER, Level.URGENT, 1), 150, "b")
        val near = HeldAlert(Alert(Action.BANNER_ONLY, Level.NEAR, 3), 200, "c")
        val feed = HeldAlert(Alert(Action.BANNER_ONLY, Level.FEED, 1), 300, "d")
        assertEquals(close, close.against(near), "a weaker one later does not replace it")
        assertEquals(close, close.against(feed))
        assertEquals(close, close.against(urgent))
        assertEquals(close, urgent.against(close), "a stronger one later replaces it")
        assertEquals(urgent, near.against(urgent))
        assertEquals(near, feed.against(near))
        assertEquals(urgent, feed.against(urgent))
    }

    @Test
    fun `every level ranks above the one the gate lists before it`() {
        val levels = Level.entries.map { HeldAlert(Alert(Action.BANNER_ONLY, it, 1), 0, null) }
        for (weak in levels.indices) {
            for (strong in weak + 1 until levels.size) {
                assertEquals(
                    levels[strong],
                    levels[weak].against(levels[strong]),
                    "${levels[strong].alert.level} over ${levels[weak].alert.level}",
                )
                assertEquals(
                    levels[strong],
                    levels[strong].against(levels[weak]),
                    "${levels[strong].alert.level} kept over ${levels[weak].alert.level}",
                )
            }
        }
    }

    @Test
    fun `on a tie the newer is kept`() {
        val old = HeldAlert(Alert(Action.BANNER_ONLY, Level.NEAR, 1), 100, "a")
        val new = HeldAlert(Alert(Action.BANNER_ONLY, Level.NEAR, 2), 200, "b")
        assertEquals(new, old.against(new))
        assertEquals(new, new.against(old), "whichever way round")
        val same = HeldAlert(Alert(Action.BANNER_ONLY, Level.NEAR, 4), 200, "c")
        assertEquals(same, new.against(same), "both at once: the one offered")
    }
}
