package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.inbox.Author.How
import fi.opendefence.atak.main.core.send.ContentChange
import fi.opendefence.atak.main.core.send.ContentKind
import fi.opendefence.atak.main.core.send.FeedTags
import fi.opendefence.atak.main.core.send.HistoryRow
import fi.opendefence.atak.main.core.send.ListedFeed
import fi.opendefence.atak.main.core.symbol.Identity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReceivedTest {
    private val t0 = 1_800_000_000_000L
    private val minute = 60_000L
    private val alfa = "ANDROID-alfa"
    private val hq = "ANDROID-hq"
    private val me = "ANDROID-me"
    private val names = mapOf(alfa to "ALFA-2", hq to "HQ")
    private val tags = FeedTags()
    private val recon = ListedFeed("tak:8089:ssl", "RECON", "00000000-0000-0000-0000-000000000001")
    private val plan = ListedFeed("tak:8089:ssl", "PLAN", "00000000-0000-0000-0000-000000000002")

    private fun item(
        uid: String,
        since: Long = t0,
        identity: Identity? = Identity.FRIEND,
        unit: String? = null,
        direct: Boolean = true,
        unread: Boolean = true,
        parent: String? = alfa,
        at: Point = HOME.at(north = 1_000.0),
        edit: FeedEdit = FeedEdit.ADDED,
        caughtUp: Boolean = false,
    ) = FeedItem(
        Sighting(uid, identity, cotType = "a-f-G", points = listOf(at), observedAt = since, receivedAt = since, reporterUnit = unit),
        null,
        edit,
        unread,
        since,
        caughtUp,
        direct = direct,
        facts = AuthorFacts(point = true, parentUid = parent, contacts = names.filterKeys { it == parent }),
    )

    private fun change(
        uid: String,
        at: Long,
        by: String? = alfa,
        kind: ContentKind = ContentKind.ADDED,
        type: String? = "a-h-G",
        where: Point? = null,
    ) = HistoryRow(ContentChange(kind, uid, by, type, "T-72"), at, where)

    private fun state(
        feed: ListedFeed,
        rows: List<HistoryRow>,
        unread: Set<HistoryRow> = emptySet(),
    ) = FeedState(feed, FeedTimeline(rows.sortedByDescending { it.serverTime }, unread, t0, t0 - 24 * 60 * minute))

    private fun rows(
        items: List<FeedItem> = emptyList(),
        history: List<FeedState> = emptyList(),
        from: Point? = HOME,
        known: Set<String> = setOf("2J"),
        mine: Set<String> = emptySet(),
        now: Long = t0,
    ) = Received.rows(items, history, tags, from, { it in known }, names::get, { it in mine }, me, now)

    @Test
    fun `what came and what only my feeds' history holds are one list, newest first`() {
        val seen = change("hist-1", t0 - 2 * minute, where = HOME.at(east = 500.0))
        val rows =
            rows(
                listOf(item("item-1", since = t0 - minute), item("item-2", since = t0 - 3 * minute, direct = false)),
                listOf(state(recon, listOf(seen, change("item-2", t0 - 9 * minute, by = hq)), unread = setOf(seen))),
            )
        assertEquals(listOf("item-1", "hist-1", "item-2"), rows.map { it.key })
        val history = rows[1]
        assertEquals(seen, history.change)
        assertNull(history.item)
        assertTrue(history.unread)
        assertEquals("RECON", history.feed)
        assertEquals(ReceivedKind.ENEMY, history.kind)
        assertEquals(Author(How.BY, Who("ALFA-2")), history.author, "its first adder, for a feed's point")
        assertNear(500.0, history.distance)
        assertEquals(90, history.bearing)
        assertEquals(HOME.at(east = 500.0), history.where)
        val direct = rows[0]
        assertTrue(direct.direct)
        assertNull(direct.feed)
        assertEquals(Author(How.BY, Who("ALFA-2")), direct.author, "by its parent")
        assertNear(1_000.0, direct.distance)
        assertEquals(0, direct.bearing)
        assertEquals(Author(How.BY, Who("HQ")), rows[2].author, "a feed's point: whoever first added it, over its parent")
    }

    @Test
    fun `a mark only my feeds' history holds is a row for a day, though the history holds 7 days`() {
        val day = 24 * 60 * minute
        val history = listOf(state(recon, listOf(change("hist-new", t0 - day + minute), change("hist-old", t0 - day - minute))))
        assertEquals(listOf("hist-new"), rows(history = history).map { it.key })
        assertEquals(emptyList(), rows(history = history, now = t0 + 2 * minute).map { it.key }, "a day on, neither")
        val held = rows(listOf(item("hist-old", since = t0 - 2 * day, direct = false)), history)
        assertEquals(listOf("hist-new", "hist-old"), held.map { it.key }, "on the map, a row whatever its history's age")
    }

    @Test
    fun `a feed item is named by the feed its tags give, unless it came directly`() {
        tags.listed("PLAN", listOf(change("item-1", t0)), t0)
        val rows = rows(listOf(item("item-1", direct = false), item("item-2")))
        assertEquals("PLAN", rows.first { it.key == "item-1" }.feed)
        assertNull(rows.first { it.key == "item-2" }.feed)
    }

    @Test
    fun `history leaves out my marks, what I first added, what was removed and what came here`() {
        val history =
            state(
                recon,
                listOf(
                    change("mine-1", t0),
                    change("added-by-me", t0, by = me),
                    change("removed", t0 - minute),
                    change("removed", t0, kind = ContentKind.REMOVED),
                    change("item-1", t0),
                    change("kept", t0),
                ),
            )
        val rows = rows(listOf(item("item-1")), listOf(history), mine = setOf("mine-1"))
        assertEquals(listOf("item-1", "kept"), rows.map { it.key }.sorted())
        assertTrue(rows.first { it.key == "item-1" }.item != null, "the live copy, not its history")
    }

    @Test
    fun `history never lists a carrier, so the badge never counts one`() {
        val answer = change("odmain-ans-r1-abcd1234", t0, type = "b-m-p-s-m")
        val card = change("uavops-card-1", t0 - minute, type = "b-m-p-s-m")
        val mark = change("hist-1", t0 - 2 * minute, type = "b-m-p-s-m")
        val history = listOf(state(recon, listOf(answer, card, mark), unread = setOf(answer, card, mark)))
        val carriers = setOf(answer.change.uid, card.change.uid)
        val rows = Received.rows(emptyList(), history, tags, HOME, { false }, names::get, { false }, me, t0, carrier = { it in carriers })
        assertEquals(listOf("hist-1"), rows.map { it.key })
        assertTrue(rows.single().unread)
        assertEquals(1, BadgeCount.count(Inbox(), FeedInbox(), rows), "the mark alone")
        assertEquals(3, rows(history = history).size, "told of none, each is a row")
        val find = { uid: String -> Received.find(uid, history, HOME, names::get, { false }, me) { it in carriers } }
        assertNull(find(answer.change.uid))
        assertEquals("hist-1", find("hist-1")?.key)
    }

    @Test
    fun `history and the card take this device's own adds by one rule, only a uid is this device`() {
        val history = listOf(state(recon, listOf(change("odd", t0, by = "bad uid"), change("mine-by-me", t0, by = me))))

        fun keys(self: String?) = Received.rows(emptyList(), history, tags, HOME, { false }, names::get, { false }, self, t0).map { it.key }

        assertEquals(listOf("odd"), keys(me), "added by this device: left out")
        assertEquals(listOf("mine-by-me", "odd"), keys(null).sorted(), "this device unknown: left out of nothing")
        assertEquals(listOf("mine-by-me", "odd"), keys("bad uid").sorted(), "no uid, so no one is this device")

        fun you(self: String?) = Received.find("mine-by-me", history, HOME, names::get, { false }, self)?.author
        assertEquals(Author(How.YOU), you(me), "the card names this device")
        assertTrue(you(null)?.how != How.YOU && you("bad uid")?.how != How.YOU)
    }

    @Test
    fun `no history row shows for an item whose catch-up copy waits for the history, and the row it settles into is one`() {
        val history = listOf(state(recon, listOf(change("waits", t0, by = hq), change("kept", t0))))
        assertEquals(listOf("kept", "waits"), rows(history = history).map { it.key }.sorted())
        val feeds = FeedInbox()
        feeds.seen(item("waits").sighting, null, tagged = false, catchUp = true, now = t0)

        fun received() =
            Received.rows(
                feeds.rows(emptySet()) + feeds.caughtUp(),
                history,
                tags,
                HOME,
                { false },
                names::get,
                { false },
                me,
                t0,
                feeds.waiting(),
            )

        assertEquals(listOf("kept"), received().map { it.key }, "waiting: no row at all")
        feeds.settle(t0 + minute, { true }, mapOf("waits" to false))
        val settled = received()
        assertEquals(listOf("kept", "waits"), settled.map { it.key }.sorted(), "one row for it, from its copy")
        assertTrue(settled.first { it.key == "waits" }.item?.caughtUp == true)
    }

    @Test
    fun `its card finds what my feeds' history holds of any item, mine, a device's or removed`() {
        val added = change("mine-1", t0 - 2 * minute, where = HOME.at(north = 200.0))
        val history =
            listOf(
                state(
                    recon,
                    listOf(
                        added,
                        change("mine-1", t0 - minute, by = hq),
                        change(alfa, t0, type = "a-f-G-U-C"),
                        change("gone", t0 - 2 * minute),
                        change("gone", t0 - minute, kind = ContentKind.REMOVED),
                        change("only-removal", t0, kind = ContentKind.REMOVED, by = hq),
                    ),
                    unread = setOf(added),
                ),
            )
        val find = { uid: String -> Received.find(uid, history, HOME, names::get, { it == "mine-1" }, me) }
        val mine = find("mine-1") ?: error("mine-1")
        assertEquals(Author(How.YOU), mine.author)
        assertEquals(FeedEdit.CHANGED, mine.edit)
        assertTrue(mine.unread)
        assertEquals(HOME.at(north = 200.0), mine.where)
        assertNear(200.0, mine.distance)
        assertEquals("RECON", find(alfa)?.feed, "a device ATAK's contacts know")
        val gone = find("gone") ?: error("gone")
        assertEquals(FeedEdit.REMOVED, gone.edit)
        assertEquals(t0 - minute, gone.since)
        val removal = find("only-removal") ?: error("only-removal")
        assertEquals(FeedEdit.REMOVED, removal.edit)
        assertEquals(How.NONE, removal.author.how, "no add, so no first adder")
        assertNull(find("absent"))
        assertNull(Received.find("mine-1", history, Point(91.0, 0.0), names::get, { false }, me)?.distance, "a bad fix is none")
    }

    @Test
    fun `authors are looked up as the card finds them, a row's first, each worked out once`() {
        val history =
            listOf(
                state(recon, listOf(change("mine-1", t0 - 2 * minute), change("both", t0 - 3 * minute, by = hq))),
                state(plan, listOf(change("both", t0 - minute), change("only-removal", t0, kind = ContentKind.REMOVED))),
            )
        val asked = ArrayList<String>()
        val contact = { uid: String -> names[uid].also { asked.add(uid) } }
        val received = rows(listOf(item("item-1", direct = false)), history, mine = setOf("mine-1"))
        val authors = Received.authors(received, history, contact, { it == "mine-1" }, me)
        val find = { uid: String -> Received.find(uid, history, HOME, names::get, { it == "mine-1" }, me)?.author }
        assertEquals(received.first { it.key == "item-1" }.author, authors("item-1"), "a row's author")
        for (uid in listOf("mine-1", "both", "only-removal")) assertEquals(find(uid), authors(uid), uid)
        assertEquals(Who("HQ"), authors("both")?.by, "first added in RECON, the oldest")
        assertNull(authors("absent"))
        val times = asked.size
        authors("both")
        assertEquals(times, asked.size, "once each")
    }

    @Test
    fun `history holds only marks someone placed, never a device, chat, a task or an untyped change`() {
        val history =
            state(
                recon,
                listOf(
                    change("point", t0, type = "a-f-G-U-C-I"),
                    change("route", t0, type = "b-m-r"),
                    change(alfa, t0, type = "a-f-G-U-C"), // a device ATAK's contacts know
                    change("chat", t0, type = "b-t-f"),
                    change("task", t0, type = "t-x-d"),
                    change("alarm", t0, type = "b-a-o-tbl"),
                    change("untyped", t0, type = null),
                ),
            )
        assertEquals(listOf("point", "route"), rows(history = listOf(history)).map { it.key }.sorted())
        val retyped = state(recon, listOf(change("x", t0 - minute), change("x", t0, type = null)))
        assertEquals(ReceivedKind.ENEMY, rows(history = listOf(retyped)).single().kind, "by its newest type")
    }

    @Test
    fun `at most 200 rows, the newest`() {
        val items = (0 until 150).map { item("item-$it", since = t0 - 2 * it) }
        val history = state(recon, (0 until 150).map { change("hist-$it", t0 - 2 * it - 1) })
        val rows = rows(items, listOf(history))
        assertEquals(FeedInbox.MAX_ROWS, rows.size)
        assertEquals(t0 - 199, rows.last().since)
    }

    @Test
    fun `check marks Received's unread rows, never a band's enemy`() {
        val rows = rows(listOf(item("a"), item("b", unread = false), item("band"), item("c")))
        assertEquals(listOf("a", "c"), Received.toMark(rows, setOf("band"), { it.unread }).map { it.key }.sorted())
        assertEquals(listOf("a"), Received.toMark(rows, setOf("band"), { it.key == "a" }).map { it.key }, "as the sheet reads them")
    }

    @Test
    fun `an item in two feeds is one row, of the feed that changed it last, changed when added again`() {
        val rows =
            rows(
                history =
                    listOf(
                        state(recon, listOf(change("hist-1", t0 - 5 * minute))),
                        state(plan, listOf(change("hist-1", t0 - minute, by = hq))),
                    ),
            )
        val row = rows.single()
        assertEquals("PLAN", row.feed)
        assertEquals(FeedEdit.CHANGED, row.edit)
        assertEquals(t0 - minute, row.since)
        assertEquals(Author(How.BY, Who("ALFA-2"), changedBy = Who("HQ")), row.author)
        assertEquals(FeedEdit.ADDED, rows(history = listOf(state(recon, listOf(change("x", t0))))).single().edit)
        val readded =
            rows(
                history =
                    listOf(
                        state(
                            recon,
                            listOf(change("x", t0 - 2 * minute), change("x", t0 - minute, kind = ContentKind.REMOVED), change("x", t0)),
                        ),
                    ),
            ).single()
        assertEquals(FeedEdit.ADDED, readded.edit, "new again after its removal")
    }

    @Test
    fun `a drawing in history has no author to name, and no place gives no distance`() {
        val row = rows(history = listOf(state(recon, listOf(change("draw-1", t0, type = "u-d-f"))))).single()
        assertEquals(How.NONE, row.author.how)
        assertEquals(ReceivedKind.OTHER, row.kind)
        assertNull(row.distance)
        assertNull(row.where)
    }

    @Test
    fun `kinds, units this ORBAT knows, and no fix gives no distance`() {
        val rows =
            rows(
                listOf(
                    item("enemy", identity = Identity.HOSTILE),
                    item("unknown", identity = Identity.UNKNOWN),
                    item("friend", unit = "2J"),
                    item("neutral", identity = Identity.NEUTRAL, unit = "9X"),
                    item("none", identity = null),
                ),
                from = null,
            ).associateBy { it.key }
        assertEquals(ReceivedKind.ENEMY, rows.getValue("enemy").kind)
        assertEquals(ReceivedKind.ENEMY, rows.getValue("unknown").kind)
        assertEquals(ReceivedKind.FRIENDLY, rows.getValue("friend").kind)
        assertEquals(ReceivedKind.OTHER, rows.getValue("neutral").kind)
        assertEquals(ReceivedKind.OTHER, rows.getValue("none").kind)
        assertEquals("2J", rows.getValue("friend").unit)
        assertNull(rows.getValue("neutral").unit, "a unit this ORBAT does not have is one of the Others")
        assertTrue(rows.values.all { it.distance == null && it.bearing == null })
        assertNull(rows(listOf(item("x")), from = Point(91.0, 0.0)).single().distance, "a bad fix is none")
    }

    @Test
    fun `an item with no facts has no author`() {
        val bare = item("x").copy(facts = null)
        assertEquals(How.NONE, rows(listOf(bare)).single().author.how)
    }

    @Test
    fun `four or more from one sender in one source within 10 min are a burst`() {
        val four = (0 until 4).map { item("a$it", since = t0 - it * 3 * minute) }
        assertEquals(listOf(four.map { it.key }), Received.lines(rows(four), emptySet()).map { line -> line.map { it.key } })
        val three = four.take(3)
        assertEquals(3, Received.lines(rows(three), emptySet()).size, "three stay rows")
        val late = four.take(3) + item("a3", since = t0 - 10 * minute - 1)
        assertEquals(4, Received.lines(rows(late), emptySet()).size, "the fourth over 10 min after the newest")
        val other = four.take(3) + item("b", since = t0 - minute, parent = hq)
        assertEquals(4, Received.lines(rows(other), emptySet()).size, "another sender")
        val elsewhere = four.take(3) + item("c", since = t0 - minute, direct = false)
        assertEquals(4, Received.lines(rows(elsewhere), emptySet()).size, "another source")
        val nameless = (0 until 5).map { item("n$it", since = t0 - it, parent = null) }
        assertEquals(5, Received.lines(rows(nameless), emptySet()).size, "no sender named: never a burst")
    }

    @Test
    fun `no burst within 10 min of a close enemy of its source, and a burst takes only rows after its first`() {
        val rows = rows((0 until 5).map { item("a$it", since = t0 - it * minute) })
        val keys = { close: Set<String> -> Received.lines(rows, close).map { line -> line.map { it.key } } }
        assertEquals(5, keys(setOf("a0")).size, "the newest close: every row stands alone")
        assertEquals(5, keys(setOf("a2")).size, "one close among them")
        val later = rows(listOf(item("a0", since = t0)) + (1 until 5).map { item("a$it", since = t0 - (10 + it) * minute) })
        assertEquals(
            listOf(listOf("a0"), listOf("a1", "a2", "a3", "a4")),
            Received.lines(later, setOf("a0")).map { line -> line.map { it.key } },
            "four over 10 min after it",
        )
        val mixed = rows((0 until 4).map { item("a$it", since = t0 - it * minute) } + item("b", since = t0 - 90_000L, parent = hq))
        assertEquals(
            listOf(listOf("a0", "a1", "a2", "a3"), listOf("b")),
            Received.lines(mixed, emptySet()).map { line -> line.map { it.key } },
            "a burst gathers its sender's rows past another's; the line stands where its newest was",
        )
    }

    @Test
    fun `rows are newest first by the time a row states, its last change with a removal, never its copy observation`() {
        val quota = item("quota", since = t0)
        val strike = item("strike", since = t0 - 2 * minute).let { it.copy(sighting = it.sighting.copy(observedAt = t0 - 180 * minute)) }
        val harju = item("harju", since = t0 - 30 * minute).copy(edit = FeedEdit.REMOVED, goneAt = t0 - minute)
        val ridge = item("ridge", since = t0 - 5 * minute)
        val rows = rows(listOf(ridge, harju, strike, quota))
        assertEquals(listOf("quota", "harju", "strike", "ridge"), rows.map { it.key })
        assertEquals(listOf(t0, t0 - minute, t0 - 2 * minute, t0 - 5 * minute), rows.map { it.since })
        assertEquals(rows.map { it.since }.sortedDescending(), rows.map { it.since })
    }

    @Test
    fun `a burst whose marks are all removed reads as removed, at the last removal`() {
        val four = (0 until 4).map { item("a$it", since = t0 - it * minute) }
        val burst = Received.lines(rows(four), emptySet()).single()
        assertNull(Received.removedAt(burst), "live")
        val gone = burst.mapIndexed { i, r -> r.copy(edit = FeedEdit.REMOVED, item = r.item?.copy(goneAt = t0 + i * minute)) }
        assertNull(Received.removedAt(gone.take(3) + burst.last()), "one still there")
        assertEquals(t0 + 3 * minute, Received.removedAt(gone))
        val history = rows(history = listOf(state(recon, listOf(change("h1", t0))))).single()
        assertEquals(
            t0 + minute,
            Received.removedAt(listOf(history.copy(edit = FeedEdit.REMOVED, since = t0 + minute))),
            "history's own time",
        )
        assertNull(Received.removedAt(emptyList()))
    }

    @Test
    fun `a freehand line u-d-f-m lists from its lines' points`() {
        // ATAK 5.6 sends a freehand line as `u-d-f-m`, its event point at 0,0 and each line nested as a `u-d-f` event.
        // The values are copied by hand from a captured event, as `:core` reads no CoT. That `:app`'s reader takes
        // these points from ATAK's map item, never the event's 0,0, is checked by hand in ATAK, as `:app` has no tests.
        assertTrue(Incoming.isMark("u-d-f-m", "h-e"))
        val omega = Point(59.7820172, 24.6863168)
        val line = listOf(Point(59.699592, 24.6014846), Point(59.6811875, 24.7474165))
        val freehand =
            Sighting(
                "d7a8d0da-b306-444e-9386-c9ed47a2439f",
                null,
                cotType = "u-d-f-m",
                points = line,
                observedAt = t0,
                receivedAt = t0,
                title = "Freehand 1",
            )
        assertTrue(freehand.shape.valid)
        val feeds = FeedInbox()
        feeds.seen(freehand, null, tagged = false, catchUp = false, now = t0)
        feeds.tick(t0 + FeedInbox.PENDING_MS, { true }, { false })
        val row = Received.rows(feeds.rows(emptySet()), emptyList(), tags, omega, { false }, names::get, { false }, me, t0).single()
        assertTrue(row.direct)
        assertEquals(ReceivedKind.OTHER, row.kind)
        val metres = row.distance!!
        assertTrue(metres in 9_000.0..12_000.0, "about 10 km from OMEGA, not 6,600 km to 0,0: $metres")
        assertTrue(row.bearing!! in 170..200, "south of OMEGA: ${row.bearing}")
    }

    @Test
    fun `the Inbox leaves out what its bands list, after a close enemy kept its source's rows apart`() {
        val rows = rows((0 until 5).map { item("a$it", since = t0 - it * minute) })
        val keys = { close: Set<String>, listed: Set<String> ->
            Received.lines(rows, close, listed).map { line -> line.map { it.key } }
        }
        assertEquals(listOf("a1", "a2", "a3", "a4"), keys(setOf("a0"), setOf("a0")).flatten(), "the close enemy is in its band")
        assertEquals(4, keys(setOf("a0"), setOf("a0")).size, "no burst beside it, as in All received")
        assertEquals(listOf(listOf("a0", "a2", "a3", "a4")), keys(emptySet(), setOf("a1")), "a near one listed: the rest a burst")
        assertEquals(3, keys(emptySet(), setOf("a1", "a2")).size, "three left stay rows")
    }

    @Test
    fun `unit chips by their newest row, Others last, and the filters`() {
        val rows =
            rows(
                listOf(
                    item("a", since = t0, unit = "1J", identity = Identity.HOSTILE),
                    item("b", since = t0 - 1, unit = null),
                    item("c", since = t0 - 2, unit = "2J"),
                    item("d", since = t0 - 3, unit = "1J"),
                ),
                known = setOf("1J", "2J"),
            )
        assertEquals(listOf("1J", "2J", Received.OTHERS), Received.units(rows))
        assertEquals(listOf("1J"), Received.units(rows.filter { it.unit == "1J" }), "no Others when every row has a unit")
        assertEquals(listOf("a", "d"), Received.filter(rows, null, "1J").map { it.key })
        assertEquals(listOf("b"), Received.filter(rows, null, Received.OTHERS).map { it.key })
        assertEquals(listOf("a"), Received.filter(rows, ReceivedKind.ENEMY, null).map { it.key })
        assertEquals(listOf("d"), Received.filter(rows, ReceivedKind.FRIENDLY, "1J").map { it.key })
        assertEquals(rows, Received.filter(rows, null, null))
    }

    @Test
    fun `lines stand under the phone's days`() {
        val offset = 3 * 60 * minute // the phone runs 3 h ahead of UTC
        val day = 24 * 60 * minute
        val midnight = LocalClock({ offset }, t0, t0).start(t0, day)
        val rows =
            rows(
                listOf(
                    item("today", since = midnight),
                    item("yesterday", since = midnight - 1, parent = hq),
                    item("yesterday-2", since = midnight - day, parent = null),
                    item("before", since = midnight - day - 1, parent = null),
                ),
            )
        val days = Received.days(Received.lines(rows, emptySet()), LocalClock({ offset }, midnight - 2 * day, midnight))
        assertEquals(listOf(midnight, midnight - day, midnight - 2 * day), days.keys.toList())
        assertEquals(listOf("yesterday", "yesterday-2"), days.getValue(midnight - day).map { it.single().key })
    }

    @Test
    fun `lines stand under the day they fell on, across a summer-time change`() {
        val hour = 60 * minute
        val day = 24 * hour
        val change = t0 / day * day + 1 * hour // the clock goes from 2 h to 3 h ahead of UTC
        val clock = LocalClock({ if (it < change) 2 * hour else 3 * hour }, change - 2 * day, change + day)
        val lastNight = change - 1 * hour - 2 * hour // midnight before the change, at 2 h
        val rows =
            rows(
                listOf(
                    item("after", since = change + 30 * minute),
                    item("before-midnight", since = lastNight - 30 * minute, parent = null),
                    item("after-midnight", since = lastNight + 30 * minute, parent = hq),
                ),
            )
        val days = Received.days(Received.lines(rows, emptySet()), clock)
        assertEquals(listOf(lastNight, lastNight - day), days.keys.toList())
        assertEquals(listOf("after", "after-midnight"), days.getValue(lastNight).map { it.single().key })
        assertEquals(listOf("before-midnight"), days.getValue(lastNight - day).map { it.single().key })
    }

    @Test
    fun `a row never logs a uid or a name`() {
        val text = rows(listOf(item("odmain-secret"))).single().toString()
        assertTrue("odmain-secret" !in text && "ALFA" !in text, text)
    }
}
