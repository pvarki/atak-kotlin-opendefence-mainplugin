package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.relevance.LabelStatus
import fi.opendefence.atak.main.core.send.ContentChange
import fi.opendefence.atak.main.core.send.ContentKind
import fi.opendefence.atak.main.core.send.Feed
import fi.opendefence.atak.main.core.send.FeedDirectory
import fi.opendefence.atak.main.core.send.FeedFacts
import fi.opendefence.atak.main.core.send.FeedHistory
import fi.opendefence.atak.main.core.send.FeedRead
import fi.opendefence.atak.main.core.send.FeedTags
import fi.opendefence.atak.main.core.send.HistoryPage
import fi.opendefence.atak.main.core.send.HistoryRow
import fi.opendefence.atak.main.core.send.ListedFeed
import fi.opendefence.atak.main.core.send.ReadOutcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MyFeedsTest {
    private val server = "tak.localhost:8089:ssl"
    private val now = 1_000_000_000L
    private val wall = 1_800_000_000_000L
    private val minute = 60_000L
    private val day = 24 * 60 * minute
    private val tags = FeedTags()
    private val none = LocalFeeds(emptyList(), emptyList())
    private val week = TimelineHistory.WEEK
    private val me = "ANDROID-me"

    private fun list(vararg names: String) =
        FeedRead(
            ReadOutcome.OK,
            FeedDirectory.of(server, names.map { FeedFacts(it, guid(it), "public", false) }, names.size, emptySet()),
        )

    private fun guid(name: String) = "00000000-0000-0000-0000-%012d".format(name.hashCode().toLong() and 0xFFFFFFFF)

    private fun page(vararg rows: HistoryRow) = FeedRead(ReadOutcome.OK, HistoryPage(rows.toList(), emptyList(), 0, 0, 0))

    private fun row(
        uid: String,
        at: Long,
    ) = HistoryRow(ContentChange(ContentKind.ADDED, uid, "ANDROID-b", "a-h-G", null), at)

    private fun change(
        kind: ContentKind,
        uid: String,
        by: String?,
        at: Long,
    ) = HistoryRow(ContentChange(kind, uid, by, "a-h-G", null), at)

    private fun MyFeeds.names() = feeds.map { it.feed.name }

    // The items my feeds' history holds unread, by uid.
    private fun MyFeeds.unread() =
        feeds.flatMapTo(HashSet()) { s ->
            s.timeline
                ?.unread
                .orEmpty()
                .map { it.change.uid }
        }

    // My feeds whose history is due, found anew.
    private fun MyFeeds.due(
        interval: Long = FeedPoll.POLL_MS,
        at: Long = now,
        wallAt: Long = wall,
    ) = historyDue(none, interval, at, wallAt)

    // RECON and PATROL listed, RECON found mine by its subscription check.
    private fun subscribed(): MyFeeds {
        val feeds = MyFeeds(tags)
        assertTrue(feeds.listDue(now))
        feeds.listed(list("RECON", "PATROL"), now)
        val due = feeds.checksDue(none)
        assertEquals(listOf("RECON", "PATROL"), due.map { it.name })
        feeds.checked(due[0], FeedRead(ReadOutcome.OK, true), now)
        feeds.checked(due[1], FeedRead(ReadOutcome.OK, false), now)
        return feeds
    }

    @Test
    fun `a subscribed feed is mine, its history is read and tells the map labels`() {
        val feeds = subscribed()
        val recon = feeds.due().single()
        assertEquals(listOf("RECON"), feeds.names())
        assertEquals(FeedPoll.DAY_S, feeds.secago(recon, now), "a day, never more in the background")
        assertEquals(LabelStatus.Local, tags.status("odmain-1"))
        assertEquals(1, feeds.history(recon, page(row("odmain-1", wall - minute)), FeedHistory.MAX_SECAGO, "ANDROID-me", now, wall))
        assertEquals(LabelStatus.InFeed("RECON"), tags.status("odmain-1"))
        val state = feeds.feeds.single()
        assertEquals(wall, state.timeline?.asOf)
        assertNull(state.failure)
        assertEquals("FeedState(1 rows, null)", state.toString(), "counts only")
        assertEquals(emptyList(), feeds.due(at = now + minute), "read 2 min apart")
        assertEquals(listOf(recon), feeds.due(FeedPoll.INBOX_MS, now + minute), "on the Inbox opening")
        assertEquals(listOf(recon), feeds.due(at = now + 2 * minute))
        assertEquals(61L, feeds.secago(recon, now + 1), "back to the last good read and a minute")
    }

    @Test
    fun `who first added an item to one of my feeds, by the feed's name, once its history is read`() {
        val feeds = subscribed()
        val recon = feeds.due().single()
        assertNull(feeds.firstAdder("RECON", "odmain-1"), "not read yet")
        feeds.history(recon, page(row("odmain-1", wall - minute)), FeedHistory.MAX_SECAGO, "ANDROID-me", now, wall)
        assertEquals("ANDROID-b", feeds.firstAdder("RECON", "odmain-1"))
        assertNull(feeds.firstAdder("RECON", "odmain-2"), "not in its history")
        assertEquals(listOf("PATROL"), feeds.others.map { it.name })
        assertNull(feeds.firstAdder("PATROL", "odmain-1"), "listed, not mine")
        assertNull(feeds.firstAdder("OBS", "odmain-1"), "not listed")
    }

    @Test
    fun `an item is this device's own only when every add of it in my feeds names this device`() {
        val feeds = MyFeeds(tags)
        feeds.listed(list("RECON", "PATROL"), now)
        val (recon, patrol) = feeds.checksDue(none)
        feeds.checked(recon, FeedRead(ReadOutcome.OK, true), now)
        feeds.checked(patrol, FeedRead(ReadOutcome.OK, true), now)
        assertEquals(emptyMap(), feeds.ownAdds(me), "my feeds are not found yet")
        assertEquals(listOf("RECON", "PATROL"), feeds.due().map { it.name })
        assertEquals(emptyMap(), feeds.ownAdds(me), "nothing read yet")
        val added = ContentKind.ADDED
        val rows =
            page(
                change(added, "own", me, wall - minute),
                change(added, "twice", me, wall - 3 * minute),
                change(added, "twice", me, wall - minute),
                change(added, "other-older", "ANDROID-o", wall - 3 * minute),
                change(added, "other-older", me, wall - minute),
                change(added, "other-newer", me, wall - 3 * minute),
                change(added, "other-newer", "ANDROID-o", wall - minute),
                change(added, "nameless-older", null, wall - 3 * minute),
                change(added, "nameless-older", me, wall - minute),
                change(added, "nameless-newer", me, wall - 3 * minute),
                change(added, "nameless-newer", null, wall - minute),
                change(added, "across", me, wall - minute),
                change(ContentKind.REMOVED, "gone", me, wall - minute),
            )
        val other =
            page(
                change(added, "twice", me, wall - 2 * minute),
                change(added, "across", "ANDROID-o", wall - 2 * minute),
            )
        feeds.history(recon, rows, FeedHistory.MAX_SECAGO, null, now, wall)
        feeds.history(patrol, other, FeedHistory.MAX_SECAGO, null, now, wall)
        assertEquals(
            mapOf(
                "own" to true,
                "twice" to true,
                "other-older" to false,
                "other-newer" to false,
                "nameless-older" to false,
                "nameless-newer" to false,
                "across" to false,
            ),
            feeds.ownAdds(me),
            "any add naming another device or none, in either feed and whichever came first; a removal is no add",
        )
        feeds.listed(list("PATROL"), now + minute)
        feeds.due(at = now + minute)
        assertEquals(mapOf("twice" to true, "across" to false), feeds.ownAdds(me), "RECON is no longer mine: its adds no longer count")
    }

    @Test
    fun `no item is this device's own while this device is unknown`() {
        val feeds = MyFeeds(tags)
        feeds.listed(list("RECON"), now)
        val recon = feeds.checksDue(none).single()
        feeds.checked(recon, FeedRead(ReadOutcome.OK, true), now)
        feeds.due()
        feeds.history(recon, page(change(ContentKind.ADDED, "own", me, wall - minute)), FeedHistory.MAX_SECAGO, null, now, wall)
        assertEquals(mapOf("own" to true), feeds.ownAdds(me))
        assertEquals(emptyMap(), feeds.ownAdds(null))
        assertEquals(emptyMap(), feeds.ownAdds("not a uid"))
    }

    @Test
    fun `the feeds the first list after a start finds mine give what changed since ODMain last ran unread`() {
        val feeds = MyFeeds(tags, lastRan = wall - 10 * minute)
        feeds.listed(list("RECON", "PATROL"), now)
        val (recon, patrol) = feeds.checksDue(none)
        feeds.checked(recon, FeedRead(ReadOutcome.OK, true), now)
        feeds.checked(patrol, FeedRead(ReadOutcome.OK, false), now)
        assertEquals(listOf(recon), feeds.due())
        feeds.history(recon, FeedRead(ReadOutcome.NO_ANSWER), FeedHistory.MAX_SECAGO, null, now, wall)
        val rows = page(row("odmain-old", wall - 20 * minute), row("odmain-new", wall - 5 * minute))
        feeds.history(recon, rows, FeedHistory.MAX_SECAGO, null, now + minute, wall + minute)
        assertEquals(setOf("odmain-new"), feeds.unread(), "changed while ATAK was off; the first good read counts")
        feeds.checked(patrol, FeedRead(ReadOutcome.OK, true), now + 2 * minute)
        assertTrue(patrol in feeds.due(at = now + 3 * minute))
        feeds.history(patrol, page(row("odmain-p", wall + minute)), FeedHistory.MAX_SECAGO, null, now + 3 * minute, wall + 3 * minute)
        assertEquals(setOf("odmain-new"), feeds.unread(), "found mine later: its first read floods nothing")
        val unknown = MyFeeds(FeedTags())
        unknown.listed(list("RECON"), now)
        unknown.checked(recon, FeedRead(ReadOutcome.OK, true), now)
        unknown.due()
        unknown.history(recon, rows, FeedHistory.MAX_SECAGO, null, now, wall)
        assertEquals(emptySet(), unknown.unread(), "no seen log: when ODMain last ran is not known")
    }

    @Test
    fun `the admin's and Data Sync's feeds are mine and never checked, the subscribed checked first`() {
        val feeds = MyFeeds(tags)
        val local = LocalFeeds(listOf("recon"), listOf(Feed("tak.localhost-8443-ssl-OBS", "OBS")))
        feeds.listed(list("RECON", "PATROL", "OBS", "EAST", "WEST"), now)
        val (patrol, east) = feeds.checksDue(local)
        assertEquals(listOf("PATROL", "EAST", "WEST"), feeds.checksDue(local).map { it.name })
        feeds.checked(patrol, FeedRead(ReadOutcome.OK, false), now)
        feeds.checked(east, FeedRead(ReadOutcome.OK, true), now)
        assertEquals(listOf("EAST", "WEST", "PATROL"), feeds.checksDue(local).map { it.name }, "then the longest unchecked")
        feeds.historyDue(local, FeedPoll.POLL_MS, now, wall)
        assertEquals(listOf("RECON", "OBS", "EAST"), feeds.names())
    }

    @Test
    fun `my unit's feeds that only TAK can tell of are checked first, a usual target's too`() {
        val feeds = MyFeeds(tags)
        val obs = Feed("tak.localhost-8443-ssl-OBS", "OBS")
        val local = LocalFeeds(listOf("LOG"), listOf(obs), listOf("OBS", "WEST", "LOG", "NONE", "east"))
        feeds.listed(list("RECON", "PATROL", "OBS", "LOG", "EAST", "WEST"), now)
        val due = feeds.checksDue(local)
        assertEquals(listOf("LOG", "WEST", "RECON", "PATROL", "EAST"), due.map { it.name }, "OBS Data Sync writes; names exactly")
        val answers = listOf(false, true, true, false)
        due.zip(answers).forEach { (feed, yes) -> feeds.checked(feed, FeedRead(ReadOutcome.OK, yes), now) }
        assertEquals(
            listOf("LOG", "RECON", "WEST", "EAST", "PATROL"),
            feeds.checksDue(local).map { it.name },
            "WEST is subscribed: with the others again, those subscribed first",
        )
        val (log, west) = due
        feeds.checked(west, FeedRead(ReadOutcome.OK, false), now + minute)
        assertEquals(listOf("LOG", "WEST"), feeds.checksDue(local).take(2).map { it.name }, "left: first again")
        feeds.checked(log, FeedRead(ReadOutcome.OK, false), now + 2 * minute)
        assertEquals(listOf("WEST", "LOG"), feeds.checksDue(local).take(2).map { it.name }, "the longest unchecked first")
        val written = LocalFeeds(emptyList(), listOf(obs, Feed("LOG", "LOG"), Feed("WEST", "WEST")), local.follow)
        assertEquals(listOf("RECON", "EAST"), feeds.checksDue(written).take(2).map { it.name }, "all written: none first")
    }

    @Test
    fun `my unit's feeds take at most half a list round, and each is asked within two`() {
        val others = (0 until 12).map { "A%02d".format(it) }
        val follow = (0 until 16).map { "F%02d".format(it) }
        val feeds = MyFeeds(tags)
        feeds.listed(list(*(others + follow).toTypedArray()), now)
        assertEquals((others + follow).take(16), feeds.checksDue(none).map { it.name }, "none to follow")
        val local = LocalFeeds(emptyList(), emptyList(), follow)
        val first = feeds.checksDue(local)
        assertEquals(follow.take(8) + others.take(8), first.map { it.name }, "the others keep half")
        first.forEach { feeds.checked(it, FeedRead(ReadOutcome.OK, false), now) }
        val second = feeds.checksDue(local)
        assertEquals(follow.drop(8) + others.drop(8) + others.take(4), second.map { it.name }, "the rest of my unit's next")
        second.forEach { feeds.checked(it, FeedRead(ReadOutcome.OK, true), now + minute) }
        assertEquals(
            follow.take(8) + others.take(4) + others.drop(8),
            feeds.checksDue(local).map { it.name },
            "my unit's subscribed ones wait with the others, those subscribed first",
        )
    }

    @Test
    fun `TAK's last word on each listed feed, kept over a failure, gone with the feed`() {
        val feeds = subscribed()
        assertEquals(mapOf(guid("RECON") to true, guid("PATROL") to false), feeds.subscriptions)
        val (recon, patrol) = feeds.directory!!.feeds
        feeds.checked(patrol, FeedRead(ReadOutcome.REFUSED), now + minute)
        feeds.checked(recon, FeedRead(ReadOutcome.OK, false), now + minute)
        assertEquals(mapOf(guid("RECON") to false, guid("PATROL") to false), feeds.subscriptions, "a failure keeps the last")
        feeds.listed(list("PATROL"), now + 2 * minute)
        assertEquals(mapOf(guid("PATROL") to false), feeds.subscriptions, "not listed")
        assertEquals(emptyMap(), MyFeeds(tags).subscriptions)
    }

    @Test
    fun `between lists, only my unit's feeds TAK was never asked of are checked`() {
        val feeds = MyFeeds(tags)
        val follow = LocalFeeds(emptyList(), emptyList(), listOf("RECON", "PATROL", "OBS", "EAST"))
        assertEquals(emptyList(), feeds.followChecksDue(follow), "no list yet")
        feeds.listed(list("RECON", "PATROL", "EAST", "WEST"), now)
        val (recon) = feeds.checksDue(none)
        feeds.checked(recon, FeedRead(ReadOutcome.OK, true), now)
        assertEquals(listOf("PATROL", "EAST"), feeds.followChecksDue(follow).map { it.name }, "RECON asked; OBS not listed")
        val east = feeds.directory!!.feeds.single { it.name == "EAST" }
        feeds.checked(east, FeedRead(ReadOutcome.NO_ANSWER), now)
        assertEquals(listOf("PATROL"), feeds.followChecksDue(follow).map { it.name }, "asked, with no answer: the next list asks again")
        val written = LocalFeeds(emptyList(), listOf(Feed("PATROL", "PATROL")), follow.follow)
        assertEquals(emptyList(), feeds.followChecksDue(written), "Data Sync writes it")
        assertEquals(emptyList(), feeds.followChecksDue(none), "none to follow")
    }

    @Test
    fun `a contact this device may have left is none of mine, until it is no longer left`() {
        val feeds = MyFeeds(tags)
        val obs = Feed("tak.localhost-8443-ssl-OBS", "OBS")
        val log = Feed("tak.localhost-8443-ssl-LOG", "LOG")
        val west = Feed("tak.localhost-8443-ssl-WEST", "WEST")
        val contacts = listOf(obs, log, west)
        assertEquals(emptyList(), feeds.historyDue(LocalFeeds(emptyList(), contacts), FeedPoll.POLL_MS, now, wall), "no list yet")
        feeds.listed(list("OBS", "LOG", "RECON"), now)
        assertEquals(
            listOf("OBS", "LOG"),
            feeds.historyDue(LocalFeeds(emptyList(), contacts), FeedPoll.POLL_MS, now, wall).map { it.name },
            "Data Sync's feeds are mine with no check, WEST is not listed",
        )
        assertEquals(listOf("OBS", "LOG"), feeds.names())
        val left = LocalFeeds(emptyList(), contacts, left = listOf(obs))
        assertEquals(listOf("LOG"), feeds.historyDue(left, FeedPoll.POLL_MS, now, wall).map { it.name }, "OBS is not read")
        assertEquals(listOf("LOG"), feeds.names())
        feeds.historyDue(LocalFeeds(emptyList(), contacts, left = listOf(obs, log, west)), FeedPoll.POLL_MS, now, wall)
        assertEquals(emptyList(), feeds.names(), "every contact left")
        feeds.historyDue(LocalFeeds(emptyList(), contacts), FeedPoll.POLL_MS, now, wall)
        assertEquals(listOf("OBS", "LOG"), feeds.names(), "a notice cleared it")
    }

    @Test
    fun `a failed read keeps the last timeline, and the read waits its interval too`() {
        val feeds = subscribed()
        val recon = feeds.due().single()
        feeds.history(recon, page(row("odmain-1", wall)), FeedHistory.MAX_SECAGO, null, now, wall)
        val later = now + 3 * minute
        assertEquals(0, feeds.history(recon, FeedRead(ReadOutcome.MALFORMED), 240, null, later, wall + 3 * minute))
        val state = feeds.feeds.single()
        assertEquals(ReadOutcome.MALFORMED, state.failure)
        assertEquals(wall, state.timeline?.asOf, "as of the last good read")
        assertEquals(emptyList(), feeds.due(at = later + minute))
        assertEquals(240L, feeds.secago(recon, later), "still from the last good read")
    }

    @Test
    fun `past its cap a read asks an hour next, and past it at an hour gives the gap up`() {
        val feeds = subscribed()
        val recon = feeds.due().single()
        feeds.history(recon, FeedRead(ReadOutcome.OVER_CAP), FeedPoll.DAY_S, null, now, wall)
        assertEquals(FeedPoll.HOUR_S, feeds.secago(recon, now + 1), "a day over the cap: an hour")
        feeds.history(recon, FeedRead(ReadOutcome.OVER_CAP), FeedPoll.HOUR_S, null, now + 1, wall)
        assertEquals(61L, feeds.secago(recon, now + 2))
        assertEquals(ReadOutcome.OVER_CAP, feeds.feeds.single().failure)
    }

    @Test
    fun `an hour's read after a cap holds that hour alone, and says a cap left older changes out`() {
        val feeds = subscribed()
        val recon = feeds.due().single()
        feeds.history(recon, FeedRead(ReadOutcome.OVER_CAP), FeedPoll.DAY_S, null, now, wall)
        feeds.history(recon, page(row("odmain-1", wall - minute)), FeedPoll.HOUR_S, null, now + minute, wall + minute)
        val state = feeds.feeds.single()
        assertEquals(wall + minute - 60 * minute, state.timeline?.from)
        assertEquals(true, state.timeline?.capped, "a cap left older changes out")
        assertEquals(TimelineLine.CAPPED, state.line(true, TimelineHistory.DAY))
        assertEquals(60L + 60L, feeds.secago(recon, now + 2 * minute), "back to it, as after any good read")
        feeds.history(recon, page(), 120, null, now + 2 * minute, wall + 2 * minute)
        assertEquals(
            true,
            feeds.feeds
                .single()
                .timeline
                ?.capped,
            "and goes on saying so",
        )
    }

    @Test
    fun `after days offline, a day's read never claims the gap before it`() {
        val feeds = subscribed()
        val recon = feeds.due().single()
        feeds.history(recon, page(row("odmain-1", wall - minute)), FeedPoll.DAY_S, null, now, wall)
        val back = now + 3 * day // offline for 3 days
        assertEquals(FeedPoll.DAY_S, feeds.secago(recon, back), "a day at most")
        val later = wall + 3 * day
        feeds.history(recon, page(row("odmain-2", later - minute)), FeedPoll.DAY_S, null, back, later)
        val timeline = feeds.feeds.single().timeline
        assertEquals(listOf("odmain-2"), timeline?.rows?.map { it.change.uid })
        assertEquals(later - day, timeline?.from)
        assertEquals(false, timeline?.capped, "no cap: Timelines may read further back")
        assertEquals(setOf("odmain-2"), feeds.unread())
    }

    @Test
    fun `a read with no answer asks a day again, and a good read ends the run`() {
        val feeds = subscribed()
        val recon = feeds.due().single()
        feeds.history(recon, FeedRead(ReadOutcome.NO_ANSWER), FeedPoll.DAY_S, null, now, wall)
        feeds.history(recon, FeedRead(ReadOutcome.NO_ANSWER), FeedPoll.DAY_S, null, now + 1, wall)
        feeds.history(recon, FeedRead(ReadOutcome.NO_ANSWER), FeedPoll.DAY_S, null, now + 2, wall)
        assertEquals(FeedPoll.DAY_S, feeds.secago(recon, now + 3), "still a day")
        feeds.history(recon, page(), FeedPoll.DAY_S, null, now + 3, wall)
        assertEquals(61L, feeds.secago(recon, now + 4))
    }

    @Test
    fun `a read over its cap ends the timeline, and the next good one starts it from its own reach`() {
        val feeds = subscribed()
        val recon = feeds.due().single()

        fun timeline() = feeds.feeds.single().timeline

        feeds.history(recon, page(row("odmain-1", wall - minute)), FeedPoll.DAY_S, null, now, wall)
        assertEquals(false, timeline()?.capped)
        feeds.history(recon, FeedRead(ReadOutcome.NO_ANSWER), 180, null, now + 2 * minute, wall + 2 * minute)
        assertEquals(1, timeline()?.rows?.size, "a failure keeps it")
        feeds.history(recon, FeedRead(ReadOutcome.OVER_CAP), 300, null, now + 4 * minute, wall + 4 * minute)
        assertNull(timeline())
        val later = wall + 6 * minute
        feeds.history(recon, page(row("odmain-2", later - minute)), FeedPoll.HOUR_S, null, now + 6 * minute, later)
        val timeline = timeline()
        assertEquals(listOf("odmain-2"), timeline?.rows?.map { it.change.uid })
        assertEquals(later - 60 * minute, timeline?.from)
        assertEquals(true, timeline?.capped)
        assertEquals(emptySet(), timeline?.unread, "it starts read, as a first read does")
    }

    @Test
    fun `a notice makes a listed feed mine for a day and has it read early, at most once a minute`() {
        val feeds = subscribed()
        assertFalse(feeds.noticed(server, "OBS", wall), "not listed")
        assertFalse(feeds.noticed("other:8089:ssl", "PATROL", wall), "another server")
        assertTrue(feeds.noticed(server, "PATROL", wall))
        assertFalse(feeds.noticed(server, "PATROL", wall), "waiting for its read already")
        assertEquals(listOf("PATROL", "RECON"), feeds.due().map { it.name }, "the named first")
        assertEquals(listOf("RECON", "PATROL"), feeds.names())
        val (recon, patrol) = feeds.feeds.map { it.feed }
        feeds.history(recon, page(), FeedHistory.MAX_SECAGO, null, now, wall)
        feeds.history(patrol, page(), FeedHistory.MAX_SECAGO, null, now, wall)
        assertTrue(feeds.noticed(server, "PATROL", wall))
        assertEquals(emptyList(), feeds.due(at = now + 1), "at most a read a minute")
        assertEquals(listOf(patrol), feeds.due(at = now + minute))
        feeds.history(patrol, page(), 61, null, now + minute, wall)
        assertEquals(emptyList(), feeds.due(at = now + minute + 1), "read once")
        feeds.due(at = now + minute + 1, wallAt = wall + day - 1)
        assertEquals(listOf("RECON", "PATROL"), feeds.names(), "a day, whatever a read's window")
        feeds.due(at = now + minute + 1, wallAt = wall + day)
        assertEquals(listOf("RECON"), feeds.names(), "a day later")
    }

    @Test
    fun `my feeds are at most 16, the admin's first, then the newest notices, and a feed dropped loses its reads`() {
        val names = (0 until 20).map { "F%02d".format(it) }
        val feeds = MyFeeds(tags)
        val local = LocalFeeds(listOf("F19"), emptyList())
        feeds.listed(list(*names.toTypedArray()), now)
        assertEquals(names.take(16), feeds.checksDue(local).map { it.name }, "16, none of the admin's")
        names.take(19).forEachIndexed { i, name -> feeds.noticed(server, name, wall - 1_000 + i) }
        assertEquals(16, feeds.historyDue(local, FeedPoll.POLL_MS, now, wall).size)
        assertEquals(listOf("F19") + (18 downTo 4).map { names[it] }, feeds.names())
        feeds.feeds.forEach { feeds.history(it.feed, page(row("odmain-1", wall)), FeedHistory.MAX_SECAGO, null, now, wall) }
        assertTrue(feeds.noticed(server, "F00", wall - 500))
        val f00 = feeds.historyDue(local, FeedPoll.POLL_MS, now + minute, wall).single()
        feeds.history(f00, page(), FeedHistory.MAX_SECAGO, null, now + minute, wall)
        assertFalse("F04" in feeds.names(), "the oldest notice gave way")
        assertTrue(feeds.noticed(server, "F04", wall - 400))
        val f04 = feeds.historyDue(local, FeedPoll.POLL_MS, now + minute, wall).single()
        assertEquals("F04", f04.name)
        assertEquals(FeedPoll.DAY_S, feeds.secago(f04, now + minute), "what was read of it went with it")
        assertNull(feeds.feeds.single { it.feed.name == "F04" }.timeline)
    }

    @Test
    fun `a list drops what it no longer lists, keeps the last on a failure, and goes stale`() {
        val feeds = subscribed()
        val recon = feeds.due().single()
        feeds.history(recon, page(row("odmain-1", wall)), FeedHistory.MAX_SECAGO, null, now, wall)
        feeds.listed(FeedRead(ReadOutcome.MALFORMED), now + 10 * minute)
        assertEquals(listOf(recon), feeds.due(0, now + 10 * minute), "the last good list")
        assertEquals(emptyList(), feeds.due(0, now + 16 * minute), "no history on a list past 15 min")
        feeds.listed(list("PATROL", "RECON"), now + 16 * minute)
        feeds.due(at = now + 16 * minute)
        assertEquals(
            wall,
            feeds.feeds
                .single()
                .timeline
                ?.asOf,
            "kept while listed",
        )
        feeds.listed(list("PATROL"), now + 17 * minute)
        feeds.listed(list("PATROL", "RECON"), now + 18 * minute)
        feeds.due(at = now + 18 * minute)
        assertEquals(emptyList(), feeds.feeds, "its subscription went with it")
        assertEquals(listOf("RECON", "PATROL"), feeds.checksDue(none).map { it.name }, "never checked first")
    }

    @Test
    fun `a good list reports the feeds the last good list of its server had and it has not`() {
        val feeds = MyFeeds(tags)
        assertEquals(emptySet(), feeds.listed(list("OBS", "LOG"), now), "a first list has nothing to compare with")
        assertEquals(setOf("LOG"), feeds.listed(list("OBS"), now + minute))
        assertEquals(emptySet(), feeds.listed(list("OBS", "RECON"), now + 2 * minute), "a feed added is no feed gone")
        assertEquals(emptySet(), feeds.listed(FeedRead(ReadOutcome.NO_ANSWER), now + 3 * minute), "a failed read says nothing")
        assertEquals(setOf("OBS", "RECON"), feeds.listed(list(), now + 4 * minute), "against the last good list")
    }

    @Test
    fun `a list of another server, or one not read whole, reports no feed gone`() {
        val refused = listOf(FeedFacts("LOG", guid("LOG"), "private", false))
        val lookalike = listOf(FeedFacts("obs", guid("obs"), "public", false))
        val answers =
            mapOf(
                "another server" to FeedDirectory.of("other.localhost:8089:ssl", emptyList(), 0, emptySet()),
                "an entry not read" to FeedDirectory.of(server, emptyList(), 1, emptySet()),
                "an entry refused" to FeedDirectory.of(server, refused, 1, emptySet()),
                "a lookalike of the name" to FeedDirectory.of(server, lookalike, 1, emptySet()),
            )
        for ((why, directory) in answers) {
            val feeds = MyFeeds(tags)
            feeds.listed(list("OBS"), now)
            assertEquals(emptySet(), feeds.listed(FeedRead(ReadOutcome.OK, directory), now + minute), why)
        }
    }

    @Test
    fun `the list is due after 10 min, on a reconnect, and after no server or a feed TAK no longer has`() {
        val feeds = subscribed()
        assertFalse(feeds.listDue(now + 9 * minute))
        assertTrue(feeds.listDue(now + 10 * minute))
        feeds.reconnected()
        assertTrue(feeds.listDue(now + minute))
        feeds.listed(FeedRead(ReadOutcome.NO_SERVER), now + minute)
        assertTrue(feeds.listDue(now + minute), "no server")
        feeds.listed(FeedRead(ReadOutcome.NO_ANSWER), now + minute)
        assertFalse(feeds.listDue(now + minute), "no answer waits")
        val recon = feeds.due(at = now + minute).single()
        for (outcome in listOf(ReadOutcome.NO_SERVER, ReadOutcome.NOT_FOUND, ReadOutcome.GONE)) {
            feeds.listed(list("RECON", "PATROL"), now + minute)
            feeds.history(recon, FeedRead(outcome), 60, null, now + minute, wall)
            assertTrue(feeds.listDue(now + minute), "$outcome")
        }
        feeds.listed(list("RECON", "PATROL"), now + minute)
        feeds.checked(recon, FeedRead(ReadOutcome.REFUSED), now + minute)
        assertFalse(feeds.listDue(now + minute), "refused waits")
        feeds.checked(recon, FeedRead(ReadOutcome.GONE), now + minute)
        assertTrue(feeds.listDue(now + minute), "a check too")
    }

    @Test
    fun `the feeds not mine are listed apart, and none before a good list`() {
        val feeds = MyFeeds(tags)
        assertFalse(feeds.listed)
        assertNull(feeds.directory)
        assertEquals(emptyList(), feeds.others)
        feeds.listed(FeedRead(ReadOutcome.MALFORMED), now)
        assertFalse(feeds.listed)
        val names = (0 until 20).map { "F%02d".format(it) }
        feeds.listed(list(*names.toTypedArray()), now)
        assertEquals(names, feeds.directory?.feeds?.map { it.name }, "the last good list, as read")
        feeds.historyDue(LocalFeeds(listOf("F01"), emptyList()), FeedPoll.POLL_MS, now, wall)
        assertTrue(feeds.listed)
        assertEquals(listOf("F01"), feeds.names())
        assertEquals(names - "F01", feeds.others.map { it.name })
    }

    @Test
    fun `a timeline shown is read, and says how its last read went`() {
        val feeds = subscribed()
        val recon = feeds.due().single()
        assertEquals(TimelineLine.NOT_AVAILABLE, feeds.feeds.single().line(true, week), "not read yet")
        assertEquals(TimelineLine.OFFLINE, feeds.feeds.single().line(false, week))
        feeds.history(recon, page(row("odmain-1", wall - minute)), FeedHistory.MAX_SECAGO, null, now, wall)
        feeds.history(recon, page(row("odmain-2", wall)), 61, null, now + 2 * minute, wall + 2 * minute)
        assertEquals(
            1,
            feeds.feeds
                .single()
                .timeline
                ?.unread
                ?.size,
        )
        assertEquals(setOf("odmain-2"), feeds.unread(), "by uid")
        assertEquals(TimelineLine.WHOLE, feeds.feeds.single().line(true, week))
        val shown =
            feeds.feeds
                .single()
                .timeline
                ?.rows
                .orEmpty()
        feeds.history(recon, page(row("odmain-3", wall + 3 * minute)), 61, null, now + 3 * minute, wall + 3 * minute)
        feeds.read(recon, shown)
        assertEquals(setOf("odmain-3"), feeds.unread(), "it arrived after the lane was shown")
        feeds.read(
            recon,
            feeds.feeds
                .single()
                .timeline
                ?.rows
                .orEmpty(),
        )
        assertEquals(emptySet(), feeds.unread())
        assertEquals(
            emptySet(),
            feeds.feeds
                .single()
                .timeline
                ?.unread,
        )
        assertEquals(
            3,
            feeds.feeds
                .single()
                .timeline
                ?.rows
                ?.size,
        )
        val lines =
            listOf(ReadOutcome.NO_ANSWER, ReadOutcome.NO_SERVER, ReadOutcome.REFUSED, ReadOutcome.OVER_CAP).map {
                feeds.history(recon, FeedRead(it), 61, null, now + 4 * minute, wall)
                feeds.feeds.single().line(true, week)
            }
        assertEquals(List(4) { TimelineLine.NOT_AVAILABLE }, lines, "offline only as ATAK shows it")
        assertEquals(TimelineLine.OFFLINE, feeds.feeds.single().line(false, week))
        feeds.history(
            recon,
            page(row("odmain-3", wall + 100 * minute)),
            FeedPoll.HOUR_S,
            null,
            now + 2 * 60 * minute,
            wall + 2 * 60 * minute,
        )
        assertEquals(TimelineLine.CAPPED, feeds.feeds.single().line(true, week), "an hour read after its cap, past a stretch unread")
        feeds.read(feeds.others.single(), emptyList())
        assertEquals(listOf("RECON"), feeds.names(), "a feed not mine has nothing to read")
    }

    // RECON mine, its first background read of a day in: one row a minute old.
    private fun readDay(): Pair<MyFeeds, ListedFeed> {
        val feeds = subscribed()
        val recon = feeds.due().single()
        feeds.history(recon, page(row("odmain-1", wall - minute)), FeedPoll.DAY_S, null, now, wall)
        return feeds to recon
    }

    private fun MyFeeds.line(history: TimelineHistory = week) = feeds.single().line(true, history)

    // An older read of [feed] asked for and sent at once, as with none under way: how far back it asks.
    private fun MyFeeds.begin(
        feed: ListedFeed,
        history: TimelineHistory,
        at: Long,
    ): Long? = if (askOlder(feed, history, at)) nextOlder()?.also { assertEquals(feed, it.feed) }?.secago else null

    // RECON and PATROL mine, each with its first background read of a day in.
    private fun readTwo(): Triple<MyFeeds, ListedFeed, ListedFeed> {
        val feeds = MyFeeds(tags)
        feeds.listed(list("RECON", "PATROL"), now)
        feeds.checksDue(none).forEach { feeds.checked(it, FeedRead(ReadOutcome.OK, true), now) }
        val due = feeds.due()
        for (f in due) feeds.history(f, page(row("odmain-${f.name}", wall - minute)), FeedPoll.DAY_S, null, now, wall)
        return Triple(feeds, due.single { it.name == "RECON" }, due.single { it.name == "PATROL" })
    }

    private fun MyFeeds.reading() = feeds.filter { it.reading }.map { it.feed.name }.toSet()

    @Test
    fun `older reads go one at a time, the next once the last is in`() {
        val (feeds, recon, patrol) = readTwo()
        assertTrue(feeds.askOlder(recon, week, wall))
        assertTrue(feeds.askOlder(patrol, week, wall))
        assertFalse(feeds.askOlder(patrol, week, wall), "asked already")
        assertEquals(setOf("RECON", "PATROL"), feeds.reading(), "each lane says it reads")
        val first = feeds.nextOlder()
        assertEquals(recon, first?.feed, "the one asked for first")
        assertEquals(week.seconds, first?.secago)
        assertNull(feeds.nextOlder(), "PATROL waits while RECON's is under way")
        assertEquals(0, feeds.older(patrol, page(row("odmain-p", wall - 2 * day)), week.seconds, null, wall), "not sent")
        assertNull(feeds.nextOlder(), "still RECON's")
        assertEquals(1, feeds.older(recon, page(row("odmain-r", wall - 2 * day)), week.seconds, null, wall + 1))
        assertEquals(setOf("PATROL"), feeds.reading())
        val second = feeds.nextOlder()
        assertEquals(patrol, second?.feed, "begins once RECON's is in")
        assertNull(feeds.nextOlder())
        feeds.older(patrol, FeedRead(ReadOutcome.NO_ANSWER), week.seconds, null, wall + 2)
        assertEquals(emptySet(), feeds.reading())
        assertNull(feeds.nextOlder(), "none left")
    }

    @Test
    fun `the older reads not yet sent drop as Timelines close, and one under way still comes in`() {
        val (feeds, recon, patrol) = readTwo()
        feeds.askOlder(recon, week, wall)
        feeds.askOlder(patrol, week, wall)
        assertEquals(recon, feeds.nextOlder()?.feed)
        feeds.dropOlder()
        assertEquals(setOf("RECON"), feeds.reading(), "PATROL's dropped")
        assertNull(feeds.nextOlder())
        assertEquals(1, feeds.older(recon, page(row("odmain-r", wall - 2 * day)), week.seconds, null, wall + 1))
        assertNull(feeds.nextOlder(), "PATROL's was never sent")
        assertTrue(feeds.askOlder(patrol, week, wall + 2), "asked again as Timelines open again")
        assertEquals(patrol, feeds.nextOlder()?.feed)
        feeds.listed(list("RECON"), now + minute)
        assertEquals(0, feeds.older(patrol, page(row("odmain-p", wall)), week.seconds, null, wall + 3), "no longer mine")
        assertFalse(feeds.askOlder(recon, week, wall + 4), "RECON holds the 7 days")
    }

    @Test
    fun `a lane reads its older history once, as far as Timeline history lets, the older rows read`() {
        val (feeds, recon) = readDay()
        assertEquals(TimelineLine.RECENT, feeds.line(), "the background day, until a lane asks")
        assertEquals(TimelineLine.WHOLE, feeds.line(TimelineHistory.DAY))
        assertNull(feeds.begin(recon, TimelineHistory.DAY, wall), "24 hours: never past the background reads")
        assertEquals(TimelineHistory.THREE_DAYS.seconds, feeds.begin(recon, TimelineHistory.THREE_DAYS, wall))
        assertEquals(TimelineLine.READING, feeds.line())
        assertTrue(feeds.feeds.single().reading)
        assertNull(feeds.begin(recon, week, wall), "one at a time")
        val old = row("odmain-old", wall - 2 * day)
        assertEquals(2, feeds.older(recon, page(row("odmain-new", wall + 1_000), old), 259_200, null, wall + 2_000))
        assertEquals(TimelineLine.WHOLE, feeds.line(TimelineHistory.THREE_DAYS))
        assertEquals(TimelineLine.RECENT, feeds.line(), "3 days of the 7")
        assertEquals(setOf("odmain-new"), feeds.unread(), "a change since the day's read is news; the older are history")
        assertEquals(LabelStatus.InFeed("RECON"), tags.status("odmain-old"), "it tells the map labels")
        assertEquals(week.seconds, feeds.begin(recon, week, wall + 3_000), "the 7 days reach further back")
        assertEquals(1, feeds.older(recon, page(row("odmain-6d", wall - 6 * day)), week.seconds, null, wall + 4_000))
        assertEquals(TimelineLine.WHOLE, feeds.line())
        assertNull(feeds.begin(recon, week, wall + 5_000), "it holds the 7 days")
        feeds.history(recon, page(), 120, null, now + 2 * minute, wall + 2 * minute)
        assertEquals(TimelineLine.WHOLE, feeds.line(), "the background reads keep them")
        assertEquals(0, feeds.older(recon, page(), week.seconds, null, wall), "a read not begun is dropped")
    }

    @Test
    fun `a quiet feed's lane reads back while Timeline history reaches past what it holds`() {
        val feeds = subscribed()
        val recon = feeds.due().single()
        assertFalse(feeds.feeds.single().readsBack(week), "no timeline: nothing to read back from")
        feeds.history(recon, page(), FeedPoll.DAY_S, null, now, wall)
        assertEquals(TimelineLine.RECENT, feeds.line(), "a day with no change")
        assertTrue(feeds.feeds.single().readsBack(week))
        assertTrue(feeds.feeds.single().readsBack(TimelineHistory.THREE_DAYS))
        assertFalse(feeds.feeds.single().readsBack(TimelineHistory.DAY), "24 hours: the background reads' day")
        assertEquals(week.seconds, feeds.begin(recon, week, wall + 1), "unfolded, it asks as any lane does")
        assertTrue(feeds.feeds.single().readsBack(week), "while it reads")
        assertEquals(0, feeds.older(recon, page(), week.seconds, null, wall + 2))
        assertFalse(feeds.feeds.single().readsBack(week), "no change in all of it")
        assertEquals(TimelineLine.WHOLE, feeds.line())
        feeds.history(recon, FeedRead(ReadOutcome.NO_ANSWER), FeedPoll.DAY_S, null, now + 2 * minute, wall + 2 * minute)
        assertFalse(feeds.feeds.single().readsBack(week), "a failure keeps what was held")
    }

    @Test
    fun `an older read over its cap keeps the day, steps down to 3 days, then reads no further`() {
        val (feeds, recon) = readDay()
        assertEquals(week.seconds, feeds.begin(recon, week, wall))
        assertEquals(0, feeds.older(recon, FeedRead(ReadOutcome.OVER_CAP), week.seconds, null, wall + 1))
        val state = feeds.feeds.single()
        assertEquals(1, state.timeline?.rows?.size, "the day kept")
        assertNull(state.failure, "the background reads are fine")
        assertEquals(ReadOutcome.OVER_CAP, state.older)
        assertEquals(TimelineLine.CAPPED, feeds.line())
        assertEquals(259_200L, feeds.begin(recon, week, wall + 2), "the next asks 3 days")
        feeds.older(recon, page(row("odmain-2d", wall - 2 * day)), 259_200, null, wall + 3)
        assertEquals(TimelineLine.CAPPED, feeds.line(), "3 days of the 7: older not shown, for the cap")
        assertEquals(ReadOutcome.OVER_CAP, feeds.feeds.single().older)
        assertEquals(TimelineLine.WHOLE, feeds.line(TimelineHistory.THREE_DAYS))
        assertNull(feeds.begin(recon, week, wall + 4), "3 days held, and 7 over the cap")
        val (other, again) = readDay()
        other.begin(again, week, wall)
        other.older(again, FeedRead(ReadOutcome.OVER_CAP), week.seconds, null, wall)
        other.begin(again, week, wall)
        other.older(again, FeedRead(ReadOutcome.OVER_CAP), 259_200, null, wall)
        assertNull(other.begin(again, week, wall + 1), "3 days over it too: none")
    }

    @Test
    fun `an older read that fails leaves the day, and twice in a row steps down, whatever the failure`() {
        val (feeds, recon) = readDay()
        feeds.begin(recon, week, wall)
        feeds.older(recon, FeedRead(ReadOutcome.NO_ANSWER), week.seconds, null, wall)
        assertEquals(TimelineLine.CAPPED, feeds.line(), "older changes not shown")
        assertEquals(ReadOutcome.NO_ANSWER, feeds.feeds.single().older)
        assertEquals(week.seconds, feeds.begin(recon, week, wall + 1), "once may be a lost link")
        feeds.older(recon, FeedRead(ReadOutcome.MALFORMED), week.seconds, null, wall + 1)
        assertEquals(259_200L, feeds.begin(recon, week, wall + 2), "no answer, then TAK's empty 200: 3 days")
        feeds.older(recon, FeedRead(ReadOutcome.MALFORMED), 259_200, null, wall + 2)
        assertEquals(ReadOutcome.MALFORMED, feeds.feeds.single().older)
        assertEquals(259_200L, feeds.begin(recon, week, wall + 3), "a step down starts a new run")
        feeds.older(recon, FeedRead(ReadOutcome.FAILED), 259_200, null, wall + 3)
        assertNull(feeds.begin(recon, week, wall + 4), "3 days failed twice: none")
        for (failure in listOf(ReadOutcome.MALFORMED, ReadOutcome.FAILED, ReadOutcome.REFUSED)) {
            val (other, again) = readDay()
            other.begin(again, week, wall)
            other.older(again, FeedRead(failure), week.seconds, null, wall)
            assertEquals(week.seconds, other.begin(again, week, wall + 1), "$failure once asks the same next time")
            other.older(again, FeedRead(failure), week.seconds, null, wall + 1)
            assertEquals(259_200L, other.begin(again, week, wall + 2), "$failure twice: 3 days")
        }
        val (other, again) = readDay()
        other.begin(again, week, wall)
        other.older(again, FeedRead(ReadOutcome.FAILED), week.seconds, null, wall)
        other.begin(again, week, wall + 1)
        other.older(again, FeedRead(ReadOutcome.NO_SERVER), week.seconds, null, wall + 1)
        assertEquals(week.seconds, other.begin(again, week, wall + 2), "no server asked TAK nothing")
        other.older(again, page(), week.seconds, null, wall + 2)
        assertNull(other.feeds.single().older, "a read as far as asked says nothing")
        assertEquals(TimelineLine.WHOLE, other.line())
        val (good, third) = readDay()
        good.begin(third, TimelineHistory.THREE_DAYS, wall)
        good.older(third, FeedRead(ReadOutcome.FAILED), 259_200, null, wall)
        good.begin(third, TimelineHistory.THREE_DAYS, wall + 1)
        good.older(third, page(), 259_200, null, wall + 1)
        assertEquals(week.seconds, good.begin(third, week, wall + 2), "a good read ends the run")
        good.older(third, FeedRead(ReadOutcome.FAILED), week.seconds, null, wall + 2)
        assertEquals(week.seconds, good.begin(third, week, wall + 3))
    }

    @Test
    fun `no older read where it cannot help`() {
        val feeds = subscribed()
        val recon = feeds.due().single()
        assertNull(feeds.begin(recon, week, wall), "no timeline yet")
        feeds.history(recon, FeedRead(ReadOutcome.OVER_CAP), FeedPoll.DAY_S, null, now, wall)
        assertNull(feeds.begin(recon, week, wall), "the day over its cap")
        feeds.history(recon, page(row("odmain-1", wall)), FeedPoll.HOUR_S, null, now + minute, wall + minute)
        assertNull(feeds.begin(recon, week, wall + minute), "an hour after a cap: a longer read would be cut again")
        val (failed, second) = readDay()
        failed.history(second, FeedRead(ReadOutcome.NO_ANSWER), 120, null, now + 2 * minute, wall)
        assertNull(failed.begin(second, week, wall), "its last read failed")
        val (cut, third) = readDay()
        cut.begin(third, week, wall)
        val more = HistoryPage(listOf(row("odmain-2", wall - 2 * day)), emptyList(), 0, 0, notRead = 40)
        cut.older(third, FeedRead(ReadOutcome.OK, more), week.seconds, null, wall)
        assertEquals(TimelineLine.CAPPED, cut.line(), "TAK had more in 7 days than a read takes")
        assertNull(cut.begin(third, week, wall + 1), "a shorter read would give the same rows")
        val (gone, fourth) = readDay()
        gone.begin(fourth, week, wall)
        gone.listed(list("PATROL"), now + minute)
        assertEquals(0, gone.older(fourth, page(row("odmain-3", wall)), week.seconds, null, wall), "no longer mine")
    }

    @Test
    fun `an item's changes are read in every feed by its uid, and an Undo brings those rows back`() {
        val feeds = MyFeeds(tags)
        val local = LocalFeeds(listOf("RECON", "PATROL"), emptyList())
        feeds.listed(list("RECON", "PATROL"), now)
        val due = feeds.historyDue(local, FeedPoll.POLL_MS, now, wall)
        val recon = due.single { it.name == "RECON" }
        val patrol = due.single { it.name == "PATROL" }
        feeds.history(recon, page(), FeedHistory.MAX_SECAGO, null, now, wall)
        feeds.history(patrol, page(), FeedHistory.MAX_SECAGO, null, now, wall)
        val a = row("odmain-1", wall + 1)
        val b = row("odmain-2", wall + 2)
        feeds.history(recon, page(a, b), 61, null, now + 2 * minute, wall + 2 * minute)
        feeds.history(patrol, page(row("odmain-1", wall + 3)), 61, null, now + 2 * minute, wall + 2 * minute)
        assertEquals(setOf("odmain-1", "odmain-2"), feeds.unread())
        val read = feeds.markRead(setOf("odmain-1"))
        assertEquals(setOf(a, row("odmain-1", wall + 3)), read.toSet())
        assertEquals(setOf("odmain-2"), feeds.unread())
        assertEquals(emptyList(), feeds.markRead(setOf("odmain-1")), "already read")
        feeds.markUnread(read)
        assertEquals(setOf("odmain-1", "odmain-2"), feeds.unread())
        assertEquals(2, feeds.feeds.sumOf { s -> s.timeline?.unread?.count { it.change.uid == "odmain-1" } ?: 0 })
    }

    @Test
    fun `a feed not mine read once on a tap is all read, or says why not`() {
        val patrol = list("PATROL").value!!.feeds.single()
        val read = FeedState.once(patrol, page(row("odmain-1", wall - minute)), TimelineHistory.THREE_DAYS.seconds, wall)
        assertEquals(1, read.timeline?.rows?.size)
        assertEquals(emptySet(), read.timeline?.unread)
        assertEquals(wall, read.timeline?.asOf)
        assertEquals(wall - 3 * day, read.timeline?.from, "as far back as Timelines reach")
        assertNull(read.failure)
        assertEquals(TimelineLine.WHOLE, read.line(true, TimelineHistory.THREE_DAYS))
        val failed = FeedState.once(patrol, FeedRead(ReadOutcome.NOT_FOUND), FeedHistory.MAX_SECAGO, wall)
        assertNull(failed.timeline)
        assertEquals(ReadOutcome.NOT_FOUND, failed.failure)
        assertEquals(TimelineLine.NOT_AVAILABLE, failed.line(true, week))
        val more = HistoryPage(listOf(row("odmain-2", wall - 2 * day)), emptyList(), 0, 0, notRead = 40)
        val capped = FeedState.once(patrol, FeedRead(ReadOutcome.OK, more), FeedHistory.MAX_SECAGO, wall)
        assertEquals(TimelineLine.CAPPED, capped.line(true, week), "TAK had more than a read takes: older changes not shown")
        assertEquals(wall - 2 * day, capped.timeline?.from)
    }
}
