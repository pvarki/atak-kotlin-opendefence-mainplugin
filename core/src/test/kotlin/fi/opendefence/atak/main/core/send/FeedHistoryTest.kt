package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.inbox.Point
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FeedHistoryTest {
    private val name = "ODMAIN-PROBE-20261018T080841Z"
    private val guid = "2a8951a5-54bc-4ea0-91f1-0fb62c5f59fe"
    private val feed = FeedDirectory.of("tak:8089:ssl", listOf(FeedFacts(name, guid, "public", false)), 1, emptySet()).feeds.single()
    private val now = ServerTime.parse("2026-10-18T08:10:00.000Z")!!

    private fun row(
        type: String?,
        uid: String?,
        creator: String?,
        time: String,
        detailsType: String? = null,
        callsign: String? = null,
        lat: Double? = null,
        lon: Double? = null,
    ) = ChangeFacts(type, uid, creator, name, guid, "2026-10-18T$time", detailsType, callsign, lat = lat, lon = lon)

    // The full history the local TAK 5.8 gave, newest first (round2/probe/10-changes-guid-full-A.json), as FeedAnswers
    // reads it: a removal of a uid never in the feed by a made-up writer, the probe's adds and edits, and the creation.
    private val probe =
        listOf(
            row("REMOVE_CONTENT", "odmain-probe-20261018T080841Z-never", "MADE-UP-UID", "08:09:06.212Z"),
            row("REMOVE_CONTENT", "odmain-probe-20261018T080841Z-2", "ODMAINB-probe", "08:09:06.173Z", "a-f-G-U-C", "Probe friend 2"),
            row(
                "ADD_CONTENT",
                "odmain-probe-20261018T080841Z-1",
                "ODMAINB-probe",
                "08:09:03.131Z",
                "a-h-G-U-C-I",
                "Probe enemy 1 moved",
                60.175,
                24.945,
            ),
            row(
                "ADD_CONTENT",
                "odmain-probe-20261018T080841Z-1",
                "ODMAINC-probe",
                "08:08:51.941Z",
                "a-h-G-U-C-I",
                "Probe enemy 1 moved",
                60.175,
                24.945,
            ),
            row("ADD_CONTENT", "odmain-probe-20261018T080841Z-2", "ODMAINB-probe", "08:08:47.897Z", "a-f-G-U-C", "Probe friend 2"),
            row("ADD_CONTENT", "odmain-probe-20261018T080841Z-1", "ODMAINB-probe", "08:08:47.878Z", "a-h-G-U-C-I", "Probe enemy 1"),
            row("CREATE_MISSION", null, "ODMAINADM-probe", "08:08:42.039Z"),
        )

    private fun page(vararg facts: ChangeFacts) = FeedHistory.page(feed, facts.toList(), facts.size, now)

    @Test
    fun `the probe's history gives its item rows, newest first, the feed's creation and the made-up removal skipped`() {
        val p = FeedHistory.page(feed, probe, probe.size, now)
        assertEquals(5, p.rows.size)
        assertEquals("HistoryPage(5 rows, 0 files, 0 foreign, 2 skipped, 0 not read)", p.toString())
        val first = p.rows.first()
        assertEquals(
            ContentChange(ContentKind.REMOVED, "odmain-probe-20261018T080841Z-2", "ODMAINB-probe", "a-f-G-U-C", "Probe friend 2"),
            first.change,
        )
        assertEquals(ServerTime.parse("2026-10-18T08:09:06.173Z"), first.serverTime)
        val add = p.rows.last().change
        assertEquals(
            ContentChange(ContentKind.ADDED, "odmain-probe-20261018T080841Z-1", "ODMAINB-probe", "a-h-G-U-C-I", "Probe enemy 1"),
            add,
        )
        assertEquals(p.rows.sortedByDescending { it.serverTime }, FeedHistory.page(feed, probe.reversed(), 7, now).rows, "sorted")
    }

    @Test
    fun `rows are left out by reason, and counted`() {
        val ok = probe[2]
        assertEquals(listOf(ServerTime.parse("2026-10-18T08:09:03.131Z")), page(ok.copy(contentUid = null, resource = true)).files)
        listOf(
            ok.copy(type = null, contentUid = null, resource = true),
            ok.copy(resource = true),
            ok.copy(contentUid = null, resource = true, creatorUid = "CN=odmainb, O=TAK"),
            ok.copy(contentUid = null, resource = true, serverTime = "2026-10-18T09:10:00.001Z"),
            ok.copy(type = "CREATE_MISSION_FEED"),
            ok.copy(type = "add_content"),
            ok.copy(contentUid = null),
            ok.copy(contentUid = "odmain 1"),
            ok.copy(creatorUid = "CN=odmainb, O=TAK"),
            ok.copy(serverTime = "2026-10-18T08:09:03Z"),
            ok.copy(serverTime = "2026-10-18T09:10:00.001Z"),
            ok.copy(serverTime = "2026-10-17T07:09:59.999Z"),
        ).forEach { assertEquals(1, page(it).skipped, it.toString()) }
        assertEquals(1, page(ok.copy(missionGuid = "5ecc37dc-c31b-46a3-a631-4653ed3b63b0")).foreign)
        assertEquals(1, page(ok.copy(missionName = "RECON")).foreign)
        assertEquals(1, page(ok.copy(contentUid = null, resource = true, missionName = "RECON")).foreign, "another feed's file")
        assertEquals(1, page(ok.copy(creatorUid = null)).rows.size, "a change with no writer named")
        assertEquals(1, page(ok.copy(serverTime = "2026-10-17T07:10:00.000Z")).rows.size, "25 h back")
    }

    @Test
    fun `a removal TAK gives no details for is skipped, one with either kept`() {
        assertEquals(1, page(probe[0]).skipped, "a uid never in the feed, by a made-up writer")
        assertEquals(1, page(probe[1].copy(detailsType = null)).rows.size)
        assertEquals(1, page(probe[1].copy(detailsCallsign = null)).rows.size)
        assertEquals(1, page(probe[2].copy(detailsType = null, detailsCallsign = null)).rows.size, "an add stays")
    }

    @Test
    fun `a change's location is kept when both its numbers are a WGS 84 position`() {
        assertEquals(Point(60.175, 24.945), page(probe[2]).rows.single().where)
        assertEquals("HistoryRow(ADDED, ${ServerTime.parse("2026-10-18T08:09:03.131Z")})", page(probe[2]).rows.single().toString())
        listOf(
            probe[2].copy(lat = null),
            probe[2].copy(lon = null),
            probe[2].copy(lat = 90.5),
            probe[2].copy(lon = -180.5),
            probe[2].copy(lat = Double.NaN),
            probe[2].copy(lon = Double.POSITIVE_INFINITY),
        ).forEach { assertNull(page(it).rows.single().where, it.toString()) }
    }

    @Test
    fun `display text that fails its check is left out, and the row stays`() {
        val change = page(probe[2].copy(detailsType = "a h", detailsCallsign = "Probe‮1")).rows.single().change
        assertNull(change.type)
        assertNull(change.callsign)
    }

    @Test
    fun `a change given twice is kept once, and only the newest 500 rows are read`() {
        assertEquals(1, page(probe[2], probe[2]).rows.size)
        val twice = page(probe[2], probe[2].copy(detailsType = null, detailsCallsign = "Other")).rows
        assertEquals("Probe enemy 1 moved", twice.single().change.callsign, "the first copy, whatever the details")
        assertEquals(2, page(probe[2], probe[2].copy(creatorUid = "ODMAINC-probe")).rows.size, "another writer")
        val many = List(600) { probe[2].copy(contentUid = "u$it") }
        val p = FeedHistory.page(feed, many, 600, now)
        assertEquals(FeedHistory.MAX_ROWS, p.rows.size)
        assertEquals(100, p.notRead)
    }

    @Test
    fun `server times read exactly TAK's form, in UTC`() {
        assertEquals(1_792_240_985_123L, ServerTime.parse("2026-10-17T12:43:05.123Z"))
        assertEquals(1_709_164_800_000L, ServerTime.parse("2024-02-29T00:00:00.000Z"))
        assertEquals(946_684_800_000L, ServerTime.parse("2000-01-01T00:00:00.000Z"))
        assertEquals(4_102_444_799_999L, ServerTime.parse("2099-12-31T23:59:59.999Z"))
        listOf(
            null,
            "2026-02-29T00:00:00.000Z",
            "2026-04-31T00:00:00.000Z",
            "2026-13-01T00:00:00.000Z",
            "2026-00-01T00:00:00.000Z",
            "2026-01-00T00:00:00.000Z",
            "2026-10-17T24:00:00.000Z",
            "2026-10-17T12:60:00.000Z",
            "2026-10-17T12:00:60.000Z",
            "2026-10-17T12:43:05.123z",
            "2026-10-17T12:43:05.123+00:00",
            "2026-10-17T12:43:05.12Z",
            "2026-10-17T12:43:05.1234Z",
            "2026-10-17T12:43:05.123Z ",
            "1999-12-31T23:59:59.999Z",
            "2100-01-01T00:00:00.000Z",
            "2026-10-17T12:43:0٥.123Z",
            "2026-10-17T12:43:0５.123Z",
        ).forEach { assertNull(ServerTime.parse(it), it) }
    }
}
