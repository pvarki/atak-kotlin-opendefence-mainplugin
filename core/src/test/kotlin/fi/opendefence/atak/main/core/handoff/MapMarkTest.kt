package fi.opendefence.atak.main.core.handoff

import fi.opendefence.atak.main.core.item.Activity
import fi.opendefence.atak.main.core.item.Topic
import fi.opendefence.atak.main.core.send.FireTarget
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.parseSidc
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val NONCE = "5a".repeat(16)

private fun HandoffRegistry.offer(offer: Offer) = offer(offer, NONCE)

/** Fixtures for the map items and snapshots of the in-ATAK API, the contract in `contract/IN-ATAK.md`. */
class MapMarkTest {
    private val registry = HandoffRegistry({ 0L }, { "0".repeat(32) }, NONCE)

    private val mark =
        MapMark(
            uid = "odmain-0b7f6c1e-5d2a-4f8e-9a31-2c4d6e8f0a1b",
            type = "a-h-G-U-C-I",
            how = "h-g-i-g-o",
            sidc = "10061000141211000000",
            title = "171023OCT26-PANSSARI",
            lat = 60.1,
            lon = 24.9,
            hae = 12.3,
            ce = 5.0,
            time = 1_792_000_000_000L,
            point = true,
            detail = mapOf("v" to "1", "k" to "obs", "o" to "KARHU-2", "u" to "coy2-p1", "n" to "3", "a" to "mov"),
        )

    private fun offer(
        topic: String = "example",
        accepts: Set<Identity> = setOf(Identity.HOSTILE, Identity.UNKNOWN),
    ) = Offer(
        "fi.example.atak.drone",
        Topic(topic),
        "Drone task",
        null,
        "Drone",
        parseSidc("10031000001219000000")!!,
        accepts,
        emptySet(),
        1,
        "1.0.0",
        "6b".repeat(16),
    )

    private val drawing = mark.copy(uid = "u-1", type = "u-d-f", sidc = null, title = "Linja", point = false)
    private val route = drawing.copy(uid = "r-1", type = "b-m-r", title = "Reitti")
    private val bearing = drawing.copy(uid = "rb-1", type = "u-rb-a", title = "R&B")

    private val element = offer("element", Identity.entries.toSet()).copy(send = true, anyItem = true)

    @Test
    fun `Send to shows on points, drawings, R&B lines and routes, never on me, a contact or a machine's track`() {
        listOf(
            mark,
            mark.copy(type = "a-f-G-U-C", sidc = null),
            mark.copy(how = "h-e"),
            mark.copy(how = null),
            mark.copy(type = "b-m-p-s-m", sidc = null), // ATAK's own points
            mark.copy(type = "b-m-p-w", sidc = null, how = "m-g"), // not an a-: no track
            drawing,
            drawing.copy(type = "u-d-c-c"),
            drawing.copy(type = "u-d-r", how = "m-g"),
            bearing, // ATAK's range and bearing line
            route,
        ).forEach { assertTrue(it.sendable(), "$it") }
        listOf(
            mark.copy(contact = true), // this device or a TAK contact
            drawing.copy(contact = true),
            mark.copy(how = "m-g"), // a machine's track
            mark.copy(type = "a-n-A-C-F", sidc = null, how = "m-f"),
            mark.copy(uid = "spaced uid"),
            route.copy(uid = "W".repeat(70)),
            route.copy(type = "b-m-r-x"),
            bearing.copy(contact = true),
            mark.copy(type = "u-r-b-bullseye", sidc = null, point = false), // a bullseye
            mark.copy(type = "b-a-o-tbl", sidc = null), // an alert
            mark.copy(type = "b-i-x-i", sidc = null),
            mark.copy(type = "t-x-d-d", sidc = null),
            mark.copy(type = "", sidc = null),
        ).forEach { assertFalse(it.sendable(), "$it") }
    }

    @Test
    fun `Send to rows are the Send to offers that take the item, apart from HAND TO entries`() {
        val hostiles = offer("hostiles").copy(send = true)
        val card = offer()
        listOf(element, hostiles, card).forEach(registry::offer)
        assertEquals(listOf(element, hostiles), registry.destinationsFor(mark, null))
        assertEquals(listOf(card), registry.offersFor(mark, null, null))
        val friend = mark.copy(type = "a-f-G", sidc = null)
        listOf(drawing, route, bearing, friend, friend.copy(point = false)).forEach {
            assertEquals(listOf(element), registry.destinationsFor(it, null), "only an offer that takes any item: $it")
        }
        listOf(mark.copy(how = "m-g"), mark.copy(contact = true), route.copy(contact = true), mark.copy(uid = "spaced uid"))
            .forEach { assertEquals(emptyList(), registry.destinationsFor(it, null), "$it") }
        registry.offer(element.copy(roles = setOf("HQ")))
        assertEquals(emptyList(), registry.destinationsFor(drawing, "Team Member"))
        assertEquals(listOf(element.copy(roles = setOf("HQ"))), registry.destinationsFor(drawing, "HQ"))
    }

    private val area = drawing.copy(uid = "a-1", type = "u-d-r", title = "Alue", closed = true, how = "h-e")
    private val freeform = drawing.copy(uid = "a-2", closed = true)
    private val hostileArea = area.copy(uid = "a-3", sidc = "10062500001101000000") // the identity digit 6: hostile
    private val friendlyArea = area.copy(uid = "a-4", sidc = "10032500001101000000") // 3: friend
    private val fireRow = offer("fires", setOf(Identity.HOSTILE)).copy(app = "Drones", fires = true)
    private val areaRow = offer("areas", setOf(Identity.UNKNOWN)).copy(provider = "fi.example.atak.area", fires = true, areas = true)

    @Test
    fun `a request may be about a hostile or unknown mark or a closed area, nothing else`() {
        listOf(
            mark,
            mark.copy(type = "a-u-G", sidc = null),
            mark.copy(how = null),
            area,
            freeform,
            hostileArea,
            area.copy(type = "u-d-c-c"),
        ).forEach { assertNotNull(it.fireTarget(), "$it") }
        assertEquals(FireTarget.MARK, mark.fireTarget())
        listOf(area, freeform, hostileArea, area.copy(type = "u-d-c-e", sidc = null)).forEach {
            assertEquals(FireTarget.AREA, it.fireTarget(), "$it")
        }
        listOf(
            mark.copy(contact = true), // this device or a TAK contact
            mark.copy(how = "m-g"), // a machine's track
            mark.copy(type = "a-f-G", sidc = null),
            mark.copy(uid = "spaced uid"),
            area.copy(uid = "spaced uid"),
            drawing, // an open u-d-f line
            freeform.copy(closed = false),
            friendlyArea,
            area.copy(sidc = "10042500001101000000"), // 4: neutral
            route,
            bearing,
            mark.copy(type = "b-m-p-s-m", sidc = null),
        ).forEach { assertNull(it.fireTarget(), "$it") }
    }

    @Test
    fun `Request fires rows are the live fires offers that take the item, apart from every other place`() {
        val entry = offer("entry")
        val share = offer("share").copy(provider = "fi.example.atak.share", send = true, anyItem = true)
        listOf(share, fireRow, areaRow, entry.copy(provider = "fi.example.atak.entry")).forEach(registry::offer)
        assertEquals(listOf(fireRow), registry.firesRows(mark, null), "a mark whose identity its ids take")
        assertEquals(listOf(areaRow), registry.firesRows(mark.copy(type = "a-u-G", sidc = null), null))
        assertEquals(listOf(areaRow), registry.firesRows(area, null), "an area only with areas=1")
        assertEquals(listOf(areaRow), registry.firesRows(hostileArea, null))
        assertEquals(emptyList(), registry.firesRows(friendlyArea, null))
        assertEquals(emptyList(), registry.firesRows(drawing, null), "an open line")
        assertEquals(emptyList(), registry.firesRows(route, null))
        assertEquals(emptyList(), registry.firesRows(mark.copy(how = "m-g"), null))
        assertEquals(emptyList(), registry.firesRows(mark.copy(contact = true), null))
        assertEquals(emptyList(), registry.firesRows(mark.copy(uid = "spaced uid"), null))
        assertEquals(
            emptyList(),
            registry.firesRows(mark.copy(type = "a-h-G-U-C-I", sidc = "10031000141211000000"), null),
            "type and code disagree",
        )
        assertEquals(listOf(share), registry.destinationsFor(mark, null), "never a Send to row")
        assertEquals(listOf(entry.copy(provider = "fi.example.atak.entry")), registry.offersFor(mark, null, null), "never a HAND TO entry")
        assertEquals(listOf(share), registry.destinationsFor(area, null))
        assertEquals(emptyList(), registry.offersFor(area, null, null))
    }

    @Test
    fun `Request fires rows are in arrival order and keep to the offer's roles`() {
        val second = fireRow.copy(provider = "fi.example.atak.second", roles = setOf("HQ"))
        listOf(second, fireRow).forEach(registry::offer)
        assertEquals(listOf(second, fireRow), registry.firesRows(mark, "HQ"))
        assertEquals(listOf(fireRow), registry.firesRows(mark, "Team Member"))
        assertEquals(listOf(fireRow), registry.firesRows(mark, null))
        registry.withdraw(Withdraw(second.provider, second.topic), NONCE)
        assertEquals(listOf(fireRow), registry.firesRows(mark, "HQ"))
    }

    @Test
    fun `a tap on a Request fires row finds the live offer again, only while it takes the item`() {
        listOf(fireRow, areaRow).forEach(registry::offer)
        assertEquals(fireRow, registry.offerFor(mark, null, fireRow.id))
        assertEquals(areaRow, registry.offerFor(area, null, areaRow.id))
        assertNull(registry.offerFor(area, null, fireRow.id), "no areas")
        assertNull(registry.offerFor(mark.copy(how = "m-g"), null, fireRow.id), "now a track")
        assertNull(registry.offerFor(friendlyArea, null, areaRow.id))
        assertFalse(registry.noLongerTakes(mark, fireRow.id))
        assertTrue(registry.noLongerTakes(area, fireRow.id), "an area it does not take")
        assertTrue(registry.noLongerTakes(mark.copy(type = "a-f-G", sidc = null), fireRow.id), "no longer an enemy")
        assertTrue(registry.noLongerTakes(mark.copy(uid = "spaced uid"), fireRow.id))
        assertFalse(registry.noLongerTakes(area, areaRow.id))
        assertFalse(registry.noLongerTakes(area, "fi.example.atak.gone/example"), "a offer that went is not the item's fault")
    }

    @Test
    fun `a Request fires row lost to a bad uid is a refusal to count`() {
        val long = "W".repeat(70)
        assertFalse(registry.refusesUid(mark.copy(uid = long), null))
        registry.offer(fireRow)
        assertTrue(registry.refusesUid(mark.copy(uid = long), null))
        assertFalse(registry.refusesUid(area.copy(uid = long), null), "it takes marks only")
        registry.offer(areaRow)
        assertTrue(registry.refusesUid(area.copy(uid = long), null))
        assertFalse(registry.refusesUid(area, null), "a valid uid")
        assertFalse(registry.refusesUid(mark.copy(uid = long, contact = true), null), "never a request on a contact")
    }

    @Test
    fun `a tap finds the live offer again, a HAND TO entry or a Send to row, only while it takes the item`() {
        val card = offer()
        listOf(element, card).forEach(registry::offer)
        assertEquals(element, registry.offerFor(route, null, element.id))
        assertEquals(card, registry.offerFor(mark, null, card.id))
        assertNull(registry.offerFor(route, null, card.id), "a card takes only marks of its ids")
        assertNull(registry.offerFor(route.copy(contact = true), null, element.id))
        registry.withdraw(Withdraw(element.provider, element.topic), NONCE)
        assertNull(registry.offerFor(route, null, element.id), "withdrawn, as at sign-out")
        registry.offer(element)
        assertEquals(element, registry.offerFor(route, null, element.id), "back at sign-in, with no warning")
    }

    @Test
    fun `a Send to row lost to a bad uid is a refusal to count`() {
        val long = "W".repeat(70)
        registry.offer(offer("hostiles").copy(send = true))
        assertTrue(registry.refusesUid(mark.copy(uid = long), null))
        assertFalse(registry.refusesUid(drawing.copy(uid = long), null), "it takes only marks of ids")
        registry.offer(element)
        assertTrue(registry.refusesUid(drawing.copy(uid = long), null))
        assertFalse(registry.refusesUid(drawing, null), "a valid uid")
        assertFalse(registry.refusesUid(drawing.copy(uid = long, contact = true), null), "never Send to on a contact")
    }

    @Test
    fun `a Send to offer that no longer takes an item says whether the item is why`() {
        val hostiles = offer("hostiles").copy(send = true)
        listOf(element, hostiles).forEach(registry::offer)
        assertFalse(registry.noLongerTakes(drawing, element.id))
        assertFalse(registry.noLongerTakes(mark.copy(type = "a-f-G", sidc = null), element.id))
        assertTrue(registry.noLongerTakes(mark.copy(how = "m-g"), element.id), "now a track")
        assertTrue(registry.noLongerTakes(route.copy(contact = true), element.id))
        assertTrue(registry.noLongerTakes(route.copy(uid = "spaced uid"), element.id))
        assertFalse(registry.noLongerTakes(mark, hostiles.id))
        assertTrue(registry.noLongerTakes(drawing, hostiles.id), "not a mark of its ids")
        assertTrue(registry.noLongerTakes(mark.copy(how = "m-g"), hostiles.id), "a track gets no Send to")
    }

    @Test
    fun `a drawing, an R&B line or a route hands on its centre, without a code, a height or an error`() {
        val coded = drawing.copy(sidc = "10062500001101000000")
        val shape = assertNotNull(coded.snapshot(own = false))
        assertEquals("u-d-f", shape.type)
        assertNull(shape.sidc, "a code is a point's only")
        assertEquals("Linja", shape.name)
        assertEquals(60.1 to 24.9, shape.lat to shape.lon)
        assertNull(shape.hae, "a height is a point's only")
        assertNull(shape.ce, "an error is a point's only")
        assertEquals("b-m-r", assertNotNull(route.snapshot(own = false)).type)
        assertEquals("u-rb-a", assertNotNull(bearing.snapshot(own = false)).type)
    }

    @Test
    fun `no offer means no entry, for any mark`() {
        assertEquals(emptyList(), registry.offersFor(mark, null, null))
        assertEquals(emptyList(), registry.offersFor(mark.copy(type = "a-f-G"), "Team Member", null))
    }

    @Test
    fun `only a point that is not me or a contact, with a valid uid and a known identity, gets an entry`() {
        val enemy = offer()
        registry.offer(enemy)
        assertEquals(listOf(enemy), registry.offersFor(mark, null, null))
        assertEquals(listOf(enemy), registry.offersFor(mark.copy(type = "a-u-G", sidc = null), null, null))
        listOf(
            mark.copy(point = false),
            mark.copy(contact = true),
            mark.copy(uid = "x".repeat(65)),
            mark.copy(uid = "spaced uid"),
            mark.copy(type = "a-f-G-U-C", sidc = null),
            mark.copy(type = "b-m-p-s-m", sidc = null),
            mark.copy(type = "a-h-G", sidc = "10031000001211000000"), // the code says friend: they disagree
        ).forEach { assertEquals(emptyList(), registry.offersFor(it, null, null), "$it") }
        assertEquals(Identity.HOSTILE, mark.handoffIdentity())
        assertNull(mark.copy(point = false).handoffIdentity())
    }

    @Test
    fun `a uid that fails the grammar is a refusal to count, only where an offer would take the mark`() {
        val long = mark.copy(uid = "W".repeat(70)) // a WinTAK-style uid
        assertFalse(registry.refusesUid(long, null), "no offer: nothing to count")
        registry.offer(offer())
        assertTrue(registry.refusesUid(long, null))
        assertTrue(registry.refusesUid(mark.copy(uid = "spaced uid"), null))
        assertFalse(registry.refusesUid(mark, null), "a valid uid")
        assertFalse(registry.refusesUid(long.copy(type = "a-f-G", sidc = null), null), "no offer takes a friend")
        assertFalse(registry.refusesUid(long.copy(point = false), null), "not a point")
    }

    @Test
    fun `an offer that no longer takes a mark says whether the mark is why`() {
        val enemy = offer()
        assertFalse(registry.noLongerTakes(mark, enemy.id), "not held: the offer went")
        registry.offer(enemy)
        assertFalse(registry.noLongerTakes(mark, enemy.id), "it takes the mark")
        assertTrue(registry.noLongerTakes(mark.copy(type = "a-f-G", sidc = null), enemy.id), "now a friend")
        assertTrue(registry.noLongerTakes(mark.copy(point = false), enemy.id), "no longer a mark ODMain hands on")
        registry.offer(enemy.copy(roles = setOf("HQ")))
        assertEquals(emptyList(), registry.offersFor(mark, "Team Member", null))
        assertFalse(registry.noLongerTakes(mark, enemy.id), "the role, not the mark")
        registry.offer(enemy.copy(accepts = setOf(Identity.UNKNOWN)))
        assertTrue(registry.noLongerTakes(mark, enemy.id), "no longer hostile marks")
    }

    @Test
    fun `the snapshot is the mark as seen, with its validated ODMain detail`() {
        val snapshot = assertNotNull(mark.snapshot(own = true))
        assertEquals(mark.uid, snapshot.uid)
        assertEquals("a-h-G-U-C-I", snapshot.type)
        assertEquals("10061000141211000000", snapshot.sidc)
        assertEquals("171023OCT26-PANSSARI", snapshot.name)
        assertEquals(12.3, snapshot.hae)
        assertEquals(5.0, snapshot.ce)
        assertEquals(1_792_000_000_000L, snapshot.time)
        assertEquals("KARHU-2", snapshot.owner)
        assertEquals("coy2-p1", snapshot.unit)
        assertEquals(3, snapshot.count)
        assertEquals(Activity.MOVING, snapshot.activity)
        assertTrue(snapshot.own, "this device placed it")
    }

    @Test
    fun `it is mine only when this device placed it, whatever its sender says`() {
        // The owner is the sender's word: anyone can send my callsign, so it never makes a mark mine.
        val claimed = assertNotNull(mark.snapshot(own = false))
        assertFalse(claimed.own)
        assertEquals("KARHU-2", claimed.owner)
        assertTrue(assertNotNull(mark.copy(detail = emptyMap()).snapshot(own = true)).own)
    }

    @Test
    fun `optional values that fail are left out`() {
        val odd =
            mark.copy(
                sidc = "SHGPUCI----",
                title = "evil‮name",
                hae = 9_999_999.0,
                ce = Double.NaN,
                detail = mapOf("v" to "1", "k" to "obs", "o" to "bad|owner"),
            )
        val snapshot = assertNotNull(odd.snapshot(own = false))
        assertNull(snapshot.sidc)
        assertNull(snapshot.name)
        assertNull(snapshot.hae)
        assertNull(snapshot.ce)
        assertNull(snapshot.owner, "a malformed detail gives nothing")
        assertNull(mark.copy(hae = Double.POSITIVE_INFINITY, ce = -1.0).snapshot(own = false)?.hae)
        assertNull(mark.copy(hae = null, ce = null).snapshot(own = false)?.ce, "none known")
    }

    @Test
    fun `a name or an owner that would draw blank, break a line or hide is left out`() {
        listOf(
            "Two\u2028lines",
            "Look\u3164here",
            "Private\uE000",
            "   ",
            "a\u0301\u0301\u0301",
            "\u0301first",
            "Unassigned\u0378",
            "Blank\u2800",
        ).forEach { text ->
            val odd = mark.copy(title = text, detail = mark.detail + ("o" to text))
            val snapshot = assertNotNull(odd.snapshot(own = false), text)
            assertNull(snapshot.name, text)
            assertNull(snapshot.owner, text)
            assertFalse(Snapshot.isText(text), text)
        }
        assertEquals("KARHU-2", mark.snapshot(own = false)?.owner)
        assertTrue(Snapshot.isText("Ääkköset ja кириллица"))
    }

    @Test
    fun `a title too long for a label goes without its stamp`() {
        assertEquals("JALKAVÄKIRYHMÄ-PUOLUSTUS", mark.copy(title = "171023OCT26-JALKAVÄKIRYHMÄ-PUOLUSTUS").snapshot(own = false)?.name)
        assertNull(mark.copy(title = "x".repeat(30)).snapshot(own = false)?.name)
        assertNull(mark.copy(title = null).snapshot(own = false)?.name)
    }

    @Test
    fun `an air mark's name too long with its count before it goes without the count`() {
        val long = "N".repeat(24)
        val drones = mark.copy(title = "171023OCT26-3× $long")
        assertEquals(long, drones.snapshot(own = false)?.name)
        assertEquals(3, drones.snapshot(own = false)?.count)
        assertEquals("171023OCT26-3× Lancet", mark.copy(title = "171023OCT26-3× Lancet").snapshot(own = false)?.name)
        val shorter = "171023OCT26-3× " + "N".repeat(12)
        assertEquals("3× " + "N".repeat(12), mark.copy(title = shorter).snapshot(own = false)?.name, "the count stays where it fits")
        assertNull(mark.copy(title = "171023OCT26-2× $long").snapshot(own = false)?.name, "not its count")
    }

    @Test
    fun `a mark that fails the contract has no snapshot`() {
        listOf(
            mark.copy(uid = "spaced uid"),
            mark.copy(type = "A-h-G"),
            mark.copy(lat = Double.NaN),
            mark.copy(lon = 181.0),
            mark.copy(time = -1),
        ).forEach { assertNull(it.snapshot(own = false), "$it") }
    }
}
