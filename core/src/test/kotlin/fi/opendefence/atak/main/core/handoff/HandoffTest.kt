package fi.opendefence.atak.main.core.handoff

import fi.opendefence.atak.main.core.item.Activity
import fi.opendefence.atak.main.core.item.Topic
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.parseSidc
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private val KEY = "6b".repeat(16)

class HandoffTest {
    private val offer =
        Offer(
            provider = "fi.example.atak.drone",
            topic = Topic("example"),
            label = "Drone task",
            app = "Drone",
            symbol = parseSidc("10031000001219000000")!!,
            accepts = setOf(Identity.HOSTILE),
            appVersion = "1.0.0+261016",
            key = KEY,
        )

    private val snapshot =
        Snapshot(
            uid = "odmain-1",
            type = "a-h-G-U-C-I",
            sidc = "10061000141211000000",
            name = "PANSSARI",
            lat = 60.1,
            lon = 24.9,
            hae = 12.3,
            ce = 5.0,
            time = 1_792_000_000_000L,
            own = true,
            owner = "KARHU-2",
            unit = "coy2-p1",
            count = 3,
            activity = Activity.MOVING,
        )

    @Test
    fun `an offer is named by its provider and topic`() {
        assertEquals("fi.example.atak.drone/example", offer.id)
        assertEquals(offer.id, Call("0a".repeat(16), offer.provider, offer.topic, "odmain-1", 1, 0, KEY, send = false).offerId)
        assertEquals(HandoffApi.VERSION, offer.version)
    }

    @Test
    fun `a Send to row names the provider's app beside the label, in ODMain's language`() {
        val element = offer.copy(label = "To Element", labelFi = "Elementiin", app = "ODMatrix", send = true, anyItem = true)
        assertEquals("To Element · ODMatrix", element.sendRow(finnish = false))
        assertEquals("Elementiin · ODMatrix", element.sendRow(finnish = true))
        assertEquals("Elementiin", element.labelIn(finnish = true))
        assertEquals("Feed · Drone", offer.copy(label = "Feed").sendRow(finnish = true), "no Finnish label: the English one")
    }

    @Test
    fun `an offer refuses what the API does not allow`() {
        val bad =
            listOf<() -> Offer>(
                { offer.copy(provider = "drone") },
                { offer.copy(provider = "fi.example") },
                { offer.copy(provider = "fi.Example.atak") },
                { offer.copy(provider = "fi.example.atak." + "x".repeat(33)) },
                { offer.copy(label = "") },
                { offer.copy(label = "x".repeat(25)) },
                { offer.copy(labelFi = "evil‮label") },
                { offer.copy(app = "x".repeat(17)) },
                { offer.copy(app = "ODMain") },
                { offer.copy(app = "od main") },
                { offer.copy(app = "\u041EDMain") }, // a Cyrillic O
                { offer.copy(app = "OpenDefence Main") },
                { offer.copy(app = "\u00D3DMain") }, // an O with an acute
                { offer.copy(app = "OD\u00B7Main") },
                { offer.copy(app = "O D M A I N") },
                { offer.copy(app = "OpenD\u00E9fenceMain") },
                { offer.copy(app = "ODMain\u02BC") }, // a letter drawn as an apostrophe
                { offer.copy(app = "\uA78FODMain\uA78F") }, // a Latin letter drawn as a middle dot
                { offer.copy(app = "OD\u02D0Main") }, // a letter drawn as a colon
                { offer.copy(app = "ODMAlN") }, // a lowercase l for a capital I
                { offer.copy(accepts = emptySet()) },
                { offer.copy(roles = setOf("HQ,Medic")) },
                { offer.copy(roles = setOf(" HQ")) },
                { offer.copy(roles = setOf("")) },
                { offer.copy(roles = (1..10).map { "Role $it" }.toSet()) }, // 70 characters joined: over one extra
                { offer.copy(version = 0) },
                { offer.copy(version = 1000) },
                { offer.copy(appVersion = "1.0-beta") },
                { offer.copy(key = "") },
                { offer.copy(key = KEY.uppercase()) },
                { offer.copy(anyItem = true) }, // any item only in Send to…
                { offer.copy(areas = true) }, // areas only in Request fires
                { offer.copy(send = true, areas = true) },
                { offer.copy(send = true, fires = true) }, // one place for a row
                { offer.copy(anyItem = true, fires = true) },
            )
        bad.forEachIndexed { i, build -> assertFailsWith<IllegalArgumentException>("case $i") { build() } }
        assertEquals(9, offer.copy(roles = (1..9).map { "Role $it" }.toSet()).roles.size, "62 characters joined fit")
        assertEquals("ODMain Maps", offer.copy(app = "ODMain Maps").app, "ODMain's names compare whole")
    }

    @Test
    fun `an offer is an entry, or a row in Send to or in Request fires`() {
        assertFalse(offer.row)
        assertTrue(offer.copy(send = true).row)
        val fires = offer.copy(fires = true)
        assertTrue(fires.row)
        assertFalse(fires.send)
        assertTrue(offer.copy(fires = true, areas = true).areas)
        assertEquals("Drone task · Drone", fires.sendRow(finnish = false), "a Request fires row is drawn as a Send to row")
    }

    @Test
    fun `a withdrawal names a provider`() {
        assertEquals(null, Withdraw("fi.example.atak.drone").topic)
        assertFailsWith<IllegalArgumentException> { Withdraw("not a provider") }
    }

    @Test
    fun `a snapshot refuses what cannot be on the wire`() {
        val bad =
            listOf<() -> Snapshot>(
                { snapshot.copy(uid = "has space") },
                { snapshot.copy(uid = "x".repeat(65)) },
                { snapshot.copy(type = "A-h-G") },
                { snapshot.copy(type = "a-h-") },
                { snapshot.copy(type = "a-" + "h".repeat(63)) },
                { snapshot.copy(sidc = "1006100014121100000") },
                { snapshot.copy(sidc = "1006100014121100000x") },
                { snapshot.copy(name = "x".repeat(25)) },
                { snapshot.copy(lat = 90.5) },
                { snapshot.copy(lat = Double.NaN) },
                { snapshot.copy(lon = -180.1) },
                { snapshot.copy(lon = Double.POSITIVE_INFINITY) },
                { snapshot.copy(hae = Double.NaN) },
                { snapshot.copy(hae = 1e300) },
                { snapshot.copy(ce = -1.0) },
                { snapshot.copy(ce = 9_999_999.0) }, // CoT's unknown: null instead
                { snapshot.copy(time = -1L) },
                { snapshot.copy(owner = "bell\u0007") },
                { snapshot.copy(unit = "no/slash") },
                { snapshot.copy(count = 0) },
            )
        bad.forEachIndexed { i, build -> assertFailsWith<IllegalArgumentException>("case $i") { build() } }
        val edges = Snapshot(uid = "x", type = "a-u-G", lat = -90.0, lon = 180.0, hae = -100_000.0, ce = 0.0, time = 0L, own = false)
        assertEquals(-100_000.0, edges.hae)
    }

    @Test
    fun `tokens and plugin versions have a grammar`() {
        assertTrue(HandoffApi.isToken("0a".repeat(16)))
        listOf("", "0A".repeat(16), "0a".repeat(16).drop(1), "0a".repeat(16) + "0", "g".repeat(32))
            .forEach { assertFalse(HandoffApi.isToken(it), it) }
        listOf("1", "1.0.0", "1.10.0+261013").forEach { assertTrue(HandoffApi.isVer(it), it) }
        listOf("", "v1", "1.0-rc1", "1".repeat(17)).forEach { assertFalse(HandoffApi.isVer(it), it) }
    }
}
