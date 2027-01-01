package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.send.ContentChange
import fi.opendefence.atak.main.core.send.ContentKind
import fi.opendefence.atak.main.core.send.Feed
import fi.opendefence.atak.main.core.send.FeedDirectory
import fi.opendefence.atak.main.core.send.FeedFacts
import fi.opendefence.atak.main.core.send.FeedRead
import fi.opendefence.atak.main.core.send.FeedTags
import fi.opendefence.atak.main.core.send.FeedsNudge
import fi.opendefence.atak.main.core.send.FollowCheck
import fi.opendefence.atak.main.core.send.FollowedFeed
import fi.opendefence.atak.main.core.send.Following
import fi.opendefence.atak.main.core.send.HistoryPage
import fi.opendefence.atak.main.core.send.HistoryRow
import fi.opendefence.atak.main.core.send.ReadOutcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FeedRoundsTest {
    private val server = "tak.localhost:8089:ssl"
    private val now = 1_000_000_000L
    private val wall = 1_800_000_000_000L
    private val minute = 60_000L
    private val second = 1_000L
    private val start = listOf("list", "check RECON", "check PATROL", "history RECON 86400")

    // How often a round read this phone's word on my feeds.
    private var locals = 0

    private fun list(vararg names: String) =
        FeedRead(
            ReadOutcome.OK,
            FeedDirectory.of(
                server,
                names.map {
                    FeedFacts(it, "00000000-0000-0000-0000-00000000000${it.length}", "public", false)
                },
                names.size,
                emptySet(),
            ),
        )

    // A hand-written TAK server: RECON and PATROL listed, RECON subscribed with one row, and the reads that fail, by
    // "list", "check RECON" or "history RECON".
    private class Tak(
        val list: FeedRead<FeedDirectory>,
    ) {
        val subscribed = hashSetOf("RECON")
        val fails = HashMap<String, ReadOutcome>()
        val row = HistoryRow(ContentChange(ContentKind.ADDED, "odmain-1", "ANDROID-b", "a-h-G", null), 1_799_999_000_000L)
    }

    private var tak = Tak(list("RECON", "PATROL"))

    private fun rounds() =
        FeedRounds(MyFeeds(FeedTags())) {
            locals++
            LocalFeeds(emptyList(), emptyList())
        }

    // Sends the round's reads to the server at [at] until none is left, each sent a second before: what was asked, as
    // "list", "check RECON" or "history RECON 86400".
    private fun FeedRounds.drive(at: Long = now): List<String> {
        val asked = ArrayList<String>()
        while (true) {
            when (val call = next(at, wall) ?: return asked) {
                is FeedCall.Listing -> {
                    asked += "list"
                    listed(tak.fails["list"]?.let { FeedRead<FeedDirectory>(it) } ?: tak.list, at, at - second)
                }

                is FeedCall.Check -> {
                    val name = call.feed.name
                    asked += "check $name"
                    checked(
                        call.feed,
                        tak.fails["check $name"]?.let { FeedRead<Boolean>(it) } ?: FeedRead(ReadOutcome.OK, name in tak.subscribed),
                        at,
                    )
                }

                is FeedCall.History -> {
                    val name = call.feed.name
                    asked += "history $name ${call.secago}"
                    val page = FeedRead(ReadOutcome.OK, HistoryPage(listOf(tak.row), emptyList(), 0, 0, 0))
                    val read = tak.fails["history $name"]?.let { FeedRead<HistoryPage>(it) } ?: page
                    history(call, read, "ANDROID-me", at, wall, at - second)
                }
            }
        }
    }

    @Test
    fun `ATAK's start reads the list, the checks and my feeds, then a timed round every 2 min`() {
        val rounds = rounds()
        assertFalse(rounds.opened(), "not connected yet")
        assertFalse(rounds.tick(false, now))
        assertTrue(rounds.tick(true, now), "ATAK's start reads at once")
        assertEquals(start, rounds.drive())
        assertEquals(listOf("RECON"), rounds.mine.feeds.map { it.feed.name })
        assertFalse(rounds.tick(true, now + minute), "2 min apart")
        assertTrue(rounds.tick(true, now + 2 * minute))
        assertEquals(listOf("history RECON 210"), rounds.drive(now + 2 * minute + 30_000), "a slow round")
        assertTrue(rounds.tick(true, now + 4 * minute))
        assertEquals(listOf("history RECON 150"), rounds.drive(now + 4 * minute), "read late, read in the next")
        assertTrue(rounds.tick(true, now + 10 * minute))
        assertEquals(
            listOf("list", "check RECON", "check PATROL", "history RECON 420"),
            rounds.drive(now + 10 * minute),
            "the checks right after a list",
        )
        assertEquals(4, locals, "this phone's word once a round, never on an idle tick")
    }

    @Test
    fun `the Inbox opening and a notice ask for a round, a notice once while its feed waits`() {
        val rounds = rounds()
        assertTrue(rounds.tick(true, now))
        rounds.drive()
        assertTrue(rounds.opened())
        assertEquals(emptyList(), rounds.drive(now + 30_000), "read 30 s ago")
        assertTrue(rounds.opened())
        assertEquals(listOf("history RECON 120"), rounds.drive(now + minute), "read a minute ago")
        assertFalse(rounds.noticed(server, "OBS", wall), "not listed")
        assertTrue(rounds.noticed(server, "PATROL", wall))
        assertEquals(listOf("history PATROL 86400"), rounds.drive(now + minute))
        assertTrue(rounds.noticed(server, "PATROL", wall))
        assertEquals(emptyList(), rounds.drive(now + minute + 1), "at most a read a minute")
        assertFalse(rounds.noticed(server, "PATROL", wall), "waiting for its read already")
        assertTrue(rounds.tick(true, now + 2 * minute))
        assertEquals(listOf("history PATROL 120", "history RECON 120"), rounds.drive(now + 2 * minute))
    }

    @Test
    fun `no answer ends the round and any asked for during it, and the next timed round retries`() {
        val rounds = rounds()
        tak.subscribed += "PATROL"
        assertTrue(rounds.tick(true, now))
        assertEquals(start + "history PATROL 86400", rounds.drive())
        assertTrue(rounds.tick(true, now + 2 * minute))
        val recon = assertIs<FeedCall.History>(rounds.next(now + 2 * minute, wall))
        assertFalse(rounds.opened(), "a round is under way")
        rounds.history(recon, FeedRead(ReadOutcome.NO_ANSWER), null, now + 2 * minute, wall, now + 2 * minute)
        assertNull(rounds.next(now + 2 * minute, wall), "PATROL waits, and the Inbox's round is dropped")
        assertFalse(rounds.tick(true, now + 3 * minute))
        assertTrue(rounds.tick(true, now + 4 * minute))
        assertEquals(listOf("history PATROL 300", "history RECON 300"), rounds.drive(now + 4 * minute))
    }

    @Test
    fun `rounds never ask past a day, and a read with no answer asks a day again`() {
        val rounds = rounds()
        tak.fails["history RECON"] = ReadOutcome.NO_ANSWER
        assertTrue(rounds.tick(true, now))
        assertEquals(start, rounds.drive())
        assertTrue(rounds.tick(true, now + 2 * minute))
        assertEquals(listOf("history RECON 86400"), rounds.drive(now + 2 * minute))
        tak.fails.remove("history RECON")
        assertTrue(rounds.tick(true, now + 4 * minute))
        assertEquals(listOf("history RECON 86400"), rounds.drive(now + 4 * minute))
        assertTrue(rounds.tick(true, now + 6 * minute))
        assertEquals(listOf("history RECON 180"), rounds.drive(now + 6 * minute), "back to the good read")
    }

    @Test
    fun `a round asked for during one runs after it`() {
        val rounds = rounds()
        assertTrue(rounds.tick(true, now))
        assertIs<FeedCall.Listing>(rounds.next(now, wall))
        assertFalse(rounds.opened())
        assertFalse(rounds.tick(true, now + 2 * minute), "nor a timed one: the next tick")
        rounds.listed(tak.list, now, now)
        assertEquals(listOf("check RECON", "check PATROL", "history RECON 86400"), rounds.drive())
        assertTrue(rounds.tick(true, now + 2 * minute))
        val first = assertIs<FeedCall.History>(rounds.next(now + 2 * minute, wall))
        assertFalse(rounds.opened())
        rounds.history(first, FeedRead(ReadOutcome.REFUSED), null, now + 2 * minute, wall, now + 2 * minute)
        val more = assertIs<FeedCall.History>(rounds.next(now + 3 * minute, wall), "the Inbox's round after it")
        assertEquals(first.feed, more.feed)
    }

    @Test
    fun `a reconnect reads the list, the checks and every feed, and checks follow only a good list`() {
        val rounds = rounds()
        assertTrue(rounds.tick(true, now))
        rounds.drive()
        assertFalse(rounds.tick(false, now + 15_000))
        assertFalse(rounds.opened(), "offline")
        assertTrue(rounds.tick(true, now + 30_000), "connected again")
        assertEquals(listOf("list", "check RECON", "check PATROL", "history RECON 90"), rounds.drive(now + 30_000))
        tak.fails["list"] = ReadOutcome.MALFORMED
        assertTrue(rounds.tick(true, now + 10 * minute + 30_000))
        assertEquals(listOf("list", "history RECON 660"), rounds.drive(now + 10 * minute + 30_000))
    }

    @Test
    fun `a listing round reports the feeds its list dropped`() {
        val rounds = rounds()
        assertTrue(rounds.tick(true, now))
        assertIs<FeedCall.Listing>(rounds.next(now, wall))
        rounds.listed(tak.list, now, now - second)
        assertEquals(emptyMap(), rounds.takeFeeds().gone, "a first list has nothing to compare with")
        rounds.drive()
        assertFalse(rounds.tick(false, now + 15_000))
        tak = Tak(list("RECON"))
        assertTrue(rounds.tick(true, now + 30_000), "connected again")
        assertIs<FeedCall.Listing>(rounds.next(now + 30_000, wall), "the reconnect lists first")
        rounds.listed(tak.list, now + 30_000, now + 29_000)
        assertEquals(mapOf("PATROL" to now + 29_000), rounds.takeFeeds().gone, "gone as of the list's sending")
    }

    @Test
    fun `the rounds tell the feeds that gave a history and those TAK no longer has, each as of its read's sending`() {
        tak = Tak(list("RECON", "PATROL", "OBS", "WEST"))
        tak.subscribed += setOf("PATROL", "OBS", "WEST")
        tak.fails["history PATROL"] = ReadOutcome.NOT_FOUND
        tak.fails["history OBS"] = ReadOutcome.GONE
        tak.fails["history WEST"] = ReadOutcome.REFUSED
        val rounds = rounds()
        assertTrue(rounds.tick(true, now))
        rounds.drive()
        val feeds = rounds.takeFeeds()
        assertEquals(mapOf("RECON" to now - second), feeds.read, "only a read that gave a history")
        assertEquals(mapOf("PATROL" to now - second, "OBS" to now - second), feeds.gone, "404 and 410, not a refusal")
        assertEquals(emptyMap(), rounds.takeFeeds().read, "told once")
        assertEquals(emptyMap(), rounds.takeFeeds().gone, "told once")
    }

    @Test
    fun `a feed my unit is to follow that TAK was never asked of is checked in the next round`() {
        val names = (1..18).map { "F%02d".format(it) }
        val facts = names.mapIndexed { i, name -> FeedFacts(name, "00000000-0000-0000-0000-%012d".format(i), "public", false) }
        tak = Tak(FeedRead(ReadOutcome.OK, FeedDirectory.of(server, facts, facts.size, emptySet())))
        tak.subscribed.clear()
        var follow = emptyList<String>()
        val rounds = FeedRounds(MyFeeds(FeedTags())) { LocalFeeds(emptyList(), emptyList(), follow) }
        assertTrue(rounds.tick(true, now))
        assertEquals(listOf("list") + names.take(16).map { "check $it" }, rounds.drive(), "16 a round")
        follow = listOf("F18", "F02", "F99") // a new setup, or my unit changed
        assertTrue(rounds.tick(true, now + 2 * minute))
        assertEquals(listOf("check F18"), rounds.drive(now + 2 * minute), "F02 asked already, F99 not listed")
        assertTrue(rounds.tick(true, now + 4 * minute))
        assertEquals(emptyList(), rounds.drive(now + 4 * minute), "asked once")
        assertTrue(rounds.tick(true, now + 10 * minute))
        val checks = listOf("F02", "F18", "F17") + names.take(16).filter { it != "F02" }.take(13)
        assertEquals(listOf("list") + checks.map { "check $it" }, rounds.drive(now + 10 * minute), "after a list, first")
    }

    @Test
    fun `the list refuses a lookalike of a feed my unit is to follow, and keeps the feed`() {
        val obs = Feed("tak.localhost-8443-ssl-OBS", "OBS")
        val rounds = FeedRounds(MyFeeds(FeedTags())) { LocalFeeds(listOf("RECON"), listOf(obs), listOf("1K INT", "RECON")) }
        assertTrue(rounds.tick(true, now))
        val listing = assertIs<FeedCall.Listing>(rounds.next(now, wall))
        assertEquals(setOf("RECON", "1K INT", "OBS"), listing.known)
        val facts =
            listOf("1K INT", "1k int").mapIndexed {
                i,
                name,
                ->
                FeedFacts(name, "00000000-0000-0000-0000-%012d".format(i), "public", false)
            }
        val followed = listOf(FollowedFeed("1K INT", "1K", false))
        val blind = FeedDirectory.of(server, facts, facts.size, emptySet())
        assertEquals(Following.UNKNOWN, FollowCheck(followed, blind, emptyList(), true, emptyMap()).rows.single().state, "else both go")
        rounds.listed(FeedRead(ReadOutcome.OK, FeedDirectory.of(server, facts, facts.size, listing.known)), now, now)
        val check = assertIs<FeedCall.Check>(rounds.next(now, wall))
        assertEquals("1K INT", check.feed.name)
        rounds.checked(check.feed, FeedRead(ReadOutcome.OK, false), now)
        val mine = FollowCheck(followed, rounds.mine.directory, emptyList(), true, rounds.mine.subscriptions)
        assertEquals(Following.NOT_SUBSCRIBED, mine.rows.single().state)
        assertEquals(FeedsNudge.NOT_SUBSCRIBED, mine.nudge)
    }

    @Test
    fun `a feed Data Sync writes is read as mine with no check, and not while this device may have left it`() {
        val patrol = Feed("tak.localhost-8443-ssl-PATROL", "PATROL")
        var left = emptyList<Feed>()
        val rounds = FeedRounds(MyFeeds(FeedTags())) { LocalFeeds(emptyList(), listOf(patrol), left = left) }
        assertTrue(rounds.tick(true, now))
        assertEquals(
            listOf("list", "check RECON", "history RECON 86400", "history PATROL 86400"),
            rounds.drive(),
            "PATROL is never checked",
        )
        left = listOf(patrol) // a send to it went unconfirmed
        assertTrue(rounds.tick(true, now + 2 * minute))
        assertEquals(listOf("history RECON 180"), rounds.drive(now + 2 * minute), "with no list: PATROL is not read")
        left = emptyList() // a notice from it
        assertTrue(rounds.tick(true, now + 4 * minute))
        assertEquals(
            listOf("history PATROL 86400", "history RECON 180"),
            rounds.drive(now + 4 * minute),
            "read afresh: it lost what was read",
        )
    }

    @Test
    fun `no server ends the round, and the next one reads the list first`() {
        val rounds = rounds()
        tak.fails["check RECON"] = ReadOutcome.NO_SERVER
        assertTrue(rounds.tick(true, now))
        assertEquals(listOf("list", "check RECON"), rounds.drive())
        tak.fails.clear()
        assertTrue(rounds.tick(true, now + 2 * minute))
        assertEquals(listOf("list", "check PATROL", "check RECON", "history RECON 86400"), rounds.drive(now + 2 * minute))
    }
}
