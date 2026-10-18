package fi.opendefence.atak.main.core.inbox

import kotlin.test.Test
import kotlin.test.assertEquals

class MineLineTest {
    private fun notice(
        kind: MineKind,
        title: String? = "T-72",
        feed: String? = "OBS",
        by: String? = "ANDROID-cp",
    ) = MineNotice(kind, "odmain-1", title, feed, by, at = 0)

    @Test
    fun `each kind says its sentence, a feed only when NetText lets it show`() {
        assertEquals(MineLine.CHANGED_IN, MineLine.of(notice(MineKind.CHANGED), feedShown = true))
        assertEquals(MineLine.CHANGED, MineLine.of(notice(MineKind.CHANGED), feedShown = false))
        assertEquals(MineLine.HERE_ONLY, MineLine.of(notice(MineKind.REMOVED_HERE_ONLY, feed = null, by = null), feedShown = false))
        assertEquals(MineLine.REMOVED_BY_FEED, MineLine.of(notice(MineKind.REMOVED), feedShown = true))
        assertEquals(MineLine.LEFT_IN, MineLine.of(notice(MineKind.REMOVED, by = null), feedShown = true))
        assertEquals(MineLine.LEFT, MineLine.of(notice(MineKind.REMOVED), feedShown = false), "a refused feed names no one")
        assertEquals(MineLine.LEFT, MineLine.of(notice(MineKind.REMOVED, feed = null, by = null), feedShown = false))
    }
}
