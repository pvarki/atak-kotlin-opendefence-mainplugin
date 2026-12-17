package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.send.ContentChange
import fi.opendefence.atak.main.core.send.ContentKind
import fi.opendefence.atak.main.core.send.FeedTags
import fi.opendefence.atak.main.core.send.HistoryRow
import fi.opendefence.atak.main.core.send.ListedFeed
import kotlin.test.Test
import kotlin.test.assertEquals

class BadgeCountTest : InboxFixture() {
    private val feeds = FeedInbox()
    private val source = "fi.opendefence.atak.example"
    private val self = "ANDROID-me"
    private val recon = ListedFeed("tak:8089:ssl", "RECON", "00000000-0000-0000-0000-000000000001")

    // Received as `:app` builds it, with [history] unread in my feed RECON; uids `mine-*` are my marks.
    private fun received(history: List<HistoryRow> = emptyList()): List<ReceivedRow> {
        val state = FeedState(recon, FeedTimeline(history, history.toSet(), now, now - 24 * hour))
        return Received.rows(feeds.rows(emptySet()) + feeds.caughtUp(), listOf(state), FeedTags(), HOME, { false }, { null }, {
            it.startsWith("mine")
        }, self, now)
    }

    // The badge over [received].
    private fun count(history: List<HistoryRow> = emptyList()): Int = BadgeCount.count(inbox, feeds, received(history))

    private fun image(quiet: Boolean) = BadgeCount.image(inbox, quiet)

    // A mark through a feed, outside every band unless placed [north] closer.
    private fun feed(
        uid: String,
        catchUp: Boolean = false,
        north: Double = 5_000.0,
    ) = feeds.seen(enemy(uid, north = north), null, tagged = !catchUp, catchUp = catchUp, now = now).also { if (catchUp) fold(uid) }

    // The history holds an add of [uid] by another device: its catch-up copy folds.
    private fun fold(uid: String) = feeds.settle(now + 1, { true }, mapOf(uid to false))

    // A change in RECON's history: [uid] added by [by], a mark of [type].
    private fun added(
        uid: String,
        by: String? = "ANDROID-b",
        type: String? = "a-h-G",
    ) = HistoryRow(ContentChange(ContentKind.ADDED, uid, by, type, "T-72"), now)

    @Test
    fun `every unread uid counts once, whichever lists hold it`() {
        observe(enemy("close"))
        inbox.post(Post(source, "p1", PostKind.NEEDS, "Tehtävä"), now)
        inbox.post(Post(source, "p2", PostKind.INFO, "Tiedoksi"), now)
        feed("odmain-1")
        feed("close", north = 420.0)
        feeds.note(MineNotice(MineKind.CHANGED, "mine-1", "OP", "RECON", "ANDROID-b", at = now))
        assertEquals(4, count(), "the close report, what needs me, the feed's row and FOR YOU; information never")
        assertEquals(5, count(listOf(added("odmain-1"), added("history-1"))), "history adds its own rows, once")
        inbox.markRead(listOf("close", "$source:p1"))
        feeds.markRead(listOf("close", "odmain-1", "mine-1"))
        assertEquals(1, count(), "read, what needs me stays until its source clears it")
    }

    @Test
    fun `a uid counts as the row listing it says, not as its feed row or history`() {
        observe(enemy("close"))
        feed("close", north = 420.0)
        inbox.markRead(listOf("close"))
        assertEquals(0, count(), "read in its band, where it is listed")
        assertEquals(0, count(listOf(added("close"))), "and so when history holds it unread")
        feed("odmain-1")
        feeds.markRead(listOf("odmain-1"))
        assertEquals(0, count(listOf(added("odmain-1"))), "a read row under Received too")
    }

    @Test
    fun `history counts only what Received shows, so nothing on the badge is out of reach`() {
        feed("caught-1", catchUp = true)
        feeds.foldOpened()
        val unseen =
            listOf(
                added("mine-1"), // someone else changed my mark
                added("by-me", by = self),
                added("caught-1"), // its catch-up arrived read
                added("chat", type = "b-t-f"),
                added("task", type = "t-x-d"),
                added("untyped", type = null),
            )
        assertEquals(0, count(unseen))
    }

    @Test
    fun `Direct rows through the wait are tiled as the badge counts them`() {
        listOf("odmain-1", "odmain-2").forEach { feeds.seen(enemy(it, north = 5_000.0), null, tagged = false, catchUp = false, now = now) }
        feeds.tick(now + FeedInbox.PENDING_MS, { true }, { false })
        val strip = UnreadOrder.strip(UnreadOrder.badged(inbox, feeds, received()), feeds.foldUnseen)
        assertEquals(2, count())
        assertEquals(listOf(2, 2, 0), listOf(strip.count, strip.tiles.size, strip.more))
        assertEquals(listOf(true, true), strip.tiles.map { it is Unread.Received && it.row.direct }, "two Direct tiles")
    }

    @Test
    fun `catch-ups arrive read, and add one while the fold holds some not seen`() {
        feed("odmain-1", catchUp = true)
        feed("odmain-2", catchUp = true)
        assertEquals(1, count())
        feeds.foldOpened()
        assertEquals(0, count())
    }

    @Test
    fun `a catch-up's unit comes when its copy folds, not while it waits, and this device's own copy adds none`() {
        feeds.seen(enemy("odmain-1", north = 5_000.0), null, tagged = false, catchUp = true, now = now)
        feeds.seen(enemy("own-1", north = 5_000.0), null, tagged = false, catchUp = true, now = now)
        assertEquals(0, count(), "both wait for the history")
        feeds.settle(now + 1, { true }, mapOf("own-1" to true))
        assertEquals(0, count(), "the one this device added is dropped, the other waits on")
        feeds.settle(now + FeedInbox.CATCH_UP_MS, { true }, emptyMap())
        assertEquals(1, count(), "its unit, once it folds")
        assertEquals(listOf("odmain-1"), feeds.caughtUp().map { it.key })
        feeds.foldOpened()
        assertEquals(0, count())
    }

    @Test
    fun `the count stops at 99, the fold's unit included`() {
        assertEquals(BadgeCount.MAX, count((1..120).map { added("odmain-$it") }))
        feed("odmain-0", catchUp = true)
        assertEquals(BadgeCount.MAX, count((1..98).map { added("odmain-$it") }))
        assertEquals(BadgeCount.MAX, count((1..99).map { added("odmain-$it") }))
    }

    @Test
    fun `a red diamond for an unread close enemy, a crossed bell for No buzz, a red one for both`() {
        assertEquals(BadgeImage.NONE, image(quiet = false))
        assertEquals(BadgeImage.QUIET, image(quiet = true))
        observe(enemy("near", north = 1_500.0))
        assertEquals(BadgeImage.NONE, image(quiet = false), "near is not close")
        observe(enemy("close"))
        assertEquals(BadgeImage.CLOSE, image(quiet = false))
        assertEquals(BadgeImage.QUIET_CLOSE, image(quiet = true))
        inbox.markRead(listOf("close"))
        assertEquals(BadgeImage.QUIET, image(quiet = true), "read, the bell is white again")
    }
}
