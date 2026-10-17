package fi.opendefence.atak.main.core.handoff

import fi.opendefence.atak.main.core.item.Activity
import fi.opendefence.atak.main.core.item.Topic
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.parseSidc
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HandoffApiTest {
    private val offerExtras =
        mapOf(
            "v" to "1",
            "provider" to "fi.example.atak.drone",
            "topic" to "example",
            "label" to "Drone task",
            "label_fi" to "Lennokkitehtävä",
            "app" to "Drone",
            "symbol" to "10031000001219000000",
            "ids" to "uh",
            "roles" to "Team Lead,HQ",
            "ver" to "1.0.0+261016",
        )

    private val offer =
        Offer(
            provider = "fi.example.atak.drone",
            topic = Topic("example"),
            label = "Drone task",
            labelFi = "Lennokkitehtävä",
            app = "Drone",
            symbol = parseSidc("10031000001219000000")!!,
            accepts = setOf(Identity.UNKNOWN, Identity.HOSTILE),
            roles = setOf("Team Lead", "HQ"),
            appVersion = "1.0.0+261016",
        )

    private val call = Call("0a".repeat(16), "fi.example.atak.drone", Topic("example"), "odmain-1", 1, 0L)

    private val snapshot =
        Snapshot(
            uid = "odmain-1",
            type = "a-h-G-U-C-I",
            sidc = "10061000141211000000",
            name = "PANSSARI",
            lat = 60.123456789,
            lon = -24.5,
            hae = 12.34,
            ce = 5.0,
            time = 1_792_000_000_000L,
            own = true,
            owner = "KARHU-2",
            unit = "coy2-p1",
            count = 3,
            activity = Activity.MOVING,
        )

    @Test
    fun `decodes an offer, and encodes it back`() {
        assertEquals(offer, HandoffApi.decodeOffer(offerExtras))
        assertEquals(offerExtras, HandoffApi.encode(offer))
        val plain = offer.copy(labelFi = null, roles = emptySet())
        assertEquals(plain, HandoffApi.decodeOffer(HandoffApi.encode(plain)))
        assertEquals("example", offer.key.substringAfter('/'))
    }

    @Test
    fun `rejects malformed offers whole`() {
        val bad =
            listOf(
                offerExtras - "v",
                offerExtras + ("v" to "0"),
                offerExtras + ("v" to "01"),
                offerExtras + ("v" to "1000"),
                offerExtras + ("v" to "x"),
                offerExtras - "provider",
                offerExtras + ("provider" to "drone"),
                offerExtras + ("provider" to "fi.example"),
                offerExtras + ("provider" to "Fi.example.atak"),
                offerExtras + ("provider" to "fi.example.atak." + "x".repeat(33)),
                offerExtras - "topic",
                offerExtras + ("topic" to "Example"),
                offerExtras - "label",
                offerExtras + ("label" to ""),
                offerExtras + ("label" to "x".repeat(25)),
                offerExtras + ("label" to "a|b"),
                offerExtras + ("label" to "evil‮label"), // bidi override
                offerExtras + ("label_fi" to "tab\there"),
                offerExtras + ("label_fi" to "x".repeat(25)),
                offerExtras - "app",
                offerExtras + ("app" to "x".repeat(17)),
                offerExtras - "symbol",
                offerExtras + ("symbol" to "1003100000121900000"),
                offerExtras + ("symbol" to "S-F-G-U-C-I-------"),
                offerExtras + ("symbol" to "10031000001219000001"),
                offerExtras - "ids",
                offerExtras + ("ids" to ""),
                offerExtras + ("ids" to "hh"),
                offerExtras + ("ids" to "hx"),
                offerExtras + ("ids" to "H"),
                offerExtras + ("roles" to ""),
                offerExtras + ("roles" to "HQ,HQ"),
                offerExtras + ("roles" to "HQ, Medic"),
                offerExtras + ("roles" to "HQ,,Medic"),
                offerExtras + ("roles" to "a".repeat(24) + "," + "b".repeat(24) + "," + "c".repeat(15)),
                offerExtras - "ver",
                offerExtras + ("ver" to "1.0-beta"),
                offerExtras + ("ver" to "1".repeat(17)),
                offerExtras + ("label_fi" to "x".repeat(65)),
            )
        bad.forEach { assertNull(HandoffApi.decodeOffer(it), it.toString()) }
    }

    @Test
    fun `takes every field at its limit`() {
        val limits =
            mapOf(
                "provider" to "fi.example.atak." + "x".repeat(32),
                "app" to "a".repeat(16),
                "label" to "l".repeat(24),
                "label_fi" to "ä".repeat(24),
                "roles" to "a".repeat(24) + "," + "b".repeat(24) + "," + "c".repeat(14),
                "ver" to "1.0.0+2610160000",
            )
        val edge =
            offer.copy(
                provider = limits.getValue("provider"),
                app = limits.getValue("app"),
                label = limits.getValue("label"),
                labelFi = limits.getValue("label_fi"),
                roles = limits.getValue("roles").split(',').toSet(),
                appVersion = limits.getValue("ver"),
            )
        assertEquals(listOf(48, 16, 24, 24, 64, 16), limits.values.map { it.length })
        assertEquals(edge, HandoffApi.decodeOffer(offerExtras + limits))
        assertEquals(offerExtras + limits, HandoffApi.encode(edge))
    }

    @Test
    fun `ignores extras it does not list, so a newer sender's optional extra keeps v`() {
        val unlisted =
            mapOf("inbox" to "1", "request" to "0a".repeat(16), "evil" to "x\u202e".repeat(40)) + (1..16).associate { "x$it" to "y" }
        assertEquals(offer, HandoffApi.decodeOffer(offerExtras + unlisted))
        assertEquals(Withdraw(offer.provider), HandoffApi.decodeWithdraw(mapOf("v" to "1", "provider" to offer.provider) + unlisted))
        assertEquals(
            CallResult(call.id, CallState.SENT),
            HandoffApi.decodeResult(mapOf("v" to "1", "call" to call.id, "state" to "sent") + unlisted),
        )
        assertEquals("x", HandoffApi.decodePing(mapOf("v" to "1", "id" to "x") + unlisted))
    }

    @Test
    fun `decodes a withdrawal of one topic or all`() {
        val extras = mapOf("v" to "1", "provider" to "fi.example.atak.drone")
        assertEquals(Withdraw("fi.example.atak.drone"), HandoffApi.decodeWithdraw(extras))
        assertEquals(Withdraw("fi.example.atak.drone", Topic("example")), HandoffApi.decodeWithdraw(extras + ("topic" to "example")))
        listOf(
            extras - "v",
            extras - "provider",
            extras + ("provider" to "x"),
            extras + ("topic" to "A"),
            extras + ("topic" to "a".repeat(65)),
        ).forEach { assertNull(HandoffApi.decodeWithdraw(it), it.toString()) }
    }

    @Test
    fun `encodes the hand-off with the snapshot`() {
        val extras = HandoffApi.encode(call, snapshot)
        assertEquals(
            mapOf(
                "v" to "1",
                "call" to call.id,
                "provider" to "fi.example.atak.drone",
                "topic" to "example",
                "uid" to "odmain-1",
                "type" to "a-h-G-U-C-I",
                "sidc" to "10061000141211000000",
                "name" to "PANSSARI",
                "lat" to "60.123457",
                "lon" to "-24.500000",
                "hae" to "12.3",
                "ce" to "5.0",
                "time" to "1792000000000",
                "own" to "1",
                "owner" to "KARHU-2",
                "unit" to "coy2-p1",
                "n" to "3",
                "a" to "mov",
            ),
            extras,
        )
        assertTrue(extras.size <= HandoffApi.MAX_HANDOFF_EXTRAS && extras.values.all { it.length <= HandoffApi.MAX_VALUE })
        assertTrue(HandoffApi.encode(offer).size <= HandoffApi.MAX_EXTRAS)
        val bare = Snapshot(uid = "odmain-1", type = "a-u-G", lat = -90.0, lon = 180.0, time = 0L, own = false)
        assertEquals(
            mapOf(
                "v" to "1",
                "call" to call.id,
                "provider" to call.provider,
                "topic" to "example",
                "uid" to "odmain-1",
                "type" to "a-u-G",
                "lat" to "-90.000000",
                "lon" to "180.000000",
                "time" to "0",
                "own" to "0",
            ),
            HandoffApi.encode(call, bare),
        )
        assertFailsWith<IllegalArgumentException> { HandoffApi.encode(call.copy(uid = "other"), snapshot) }
    }

    @Test
    fun `decodes results`() {
        val extras = mapOf("v" to "1", "call" to call.id, "state" to "open")
        CallState.entries.forEach {
            val result = CallResult(call.id, it)
            assertEquals(result, HandoffApi.decodeResult(HandoffApi.encode(result)))
        }
        assertEquals(CallResult(call.id, CallState.OPEN), HandoffApi.decodeResult(extras))
        listOf(
            extras - "v",
            extras - "call",
            extras - "state",
            extras + ("state" to "OPEN"),
            extras + ("state" to "done"),
            extras + ("call" to call.id.uppercase()),
            extras + ("call" to call.id.drop(1)),
        ).forEach { assertNull(HandoffApi.decodeResult(it), it.toString()) }
    }

    @Test
    fun `answers a ping and announces its versions`() {
        assertEquals("sensors-1", HandoffApi.decodePing(mapOf("v" to "1", "id" to "sensors-1")))
        assertEquals("x", HandoffApi.decodePing(mapOf("v" to "7", "id" to "x")), "any version gets an answer")
        listOf(mapOf("id" to "x"), mapOf("v" to "1"), mapOf("v" to "1", "id" to "a b"), mapOf("v" to "1", "id" to "x\u202e"))
            .forEach { assertNull(HandoffApi.decodePing(it), it.toString()) }
        assertEquals(
            mapOf("v" to "1", "vmin" to "1", "id" to "sensors-1", "ver" to "1.0.0+261016"),
            HandoffApi.encodePingResult("sensors-1", "1.0.0+261016"),
        )
        assertFailsWith<IllegalArgumentException> { HandoffApi.encodePingResult("a b", "1.0.0") }
        assertEquals(mapOf("v" to "1", "vmin" to "1"), HandoffApi.encodeDiscover())
    }

    @Test
    fun `actions share the prefix and replies add result`() {
        assertEquals("fi.opendefence.atak.main.api.HANDOFF_OFFER", HandoffApi.OFFER)
        assertEquals("fi.opendefence.atak.main.api.HANDOFF.result", HandoffApi.RESULT)
        assertEquals("fi.opendefence.atak.main.api.PING.result", HandoffApi.PING_RESULT)
        listOf(HandoffApi.DISCOVER, HandoffApi.WITHDRAW, HandoffApi.HANDOFF, HandoffApi.PING)
            .forEach { assertTrue(it.startsWith(HandoffApi.PREFIX), it) }
    }
}
