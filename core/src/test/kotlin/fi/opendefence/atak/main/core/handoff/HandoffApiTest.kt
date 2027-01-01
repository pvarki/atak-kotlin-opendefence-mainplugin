package fi.opendefence.atak.main.core.handoff

import fi.opendefence.atak.main.core.item.Activity
import fi.opendefence.atak.main.core.item.Topic
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.parseSidc
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val KEY = "6b".repeat(16)
private val NONCE = "5a".repeat(16)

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
            "nonce" to NONCE,
            "key" to KEY,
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
            key = KEY,
        )

    private val call = Call("0a".repeat(16), "fi.example.atak.drone", Topic("example"), "odmain-1", 1, 0L, KEY, send = false)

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
        assertEquals(Echoed(offer, NONCE), HandoffApi.decodeOffer(offerExtras))
        assertEquals(offerExtras, HandoffApi.encode(offer, NONCE))
        val plain = offer.copy(labelFi = null, roles = emptySet())
        assertEquals(Echoed(plain, NONCE), HandoffApi.decodeOffer(HandoffApi.encode(plain, NONCE)))
        assertEquals("example", offer.id.substringAfter('/'))
    }

    @Test
    fun `decodes a Send to offer, and encodes it back`() {
        val anyItem = offerExtras + mapOf("where" to "send", "any" to "1")
        assertEquals(Echoed(offer.copy(send = true, anyItem = true), NONCE), HandoffApi.decodeOffer(anyItem))
        assertEquals(anyItem, HandoffApi.encode(offer.copy(send = true, anyItem = true), NONCE))
        val marks = offerExtras + ("where" to "send")
        assertEquals(Echoed(offer.copy(send = true), NONCE), HandoffApi.decodeOffer(marks), "only marks of ids")
        assertEquals(marks, HandoffApi.encode(offer.copy(send = true), NONCE))
    }

    @Test
    fun `decodes a feed row, with and without any, and encodes it back`() {
        val marks = offerExtras + ("where" to "feed")
        assertEquals(Echoed(offer.copy(feed = true), NONCE), HandoffApi.decodeOffer(marks), "only marks of ids")
        assertEquals(marks, HandoffApi.encode(offer.copy(feed = true), NONCE))
        val anyItem = marks + ("any" to "1")
        assertEquals(Echoed(offer.copy(feed = true, anyItem = true), NONCE), HandoffApi.decodeOffer(anyItem))
        assertEquals(anyItem, HandoffApi.encode(offer.copy(feed = true, anyItem = true), NONCE))
        val noted = anyItem + ("note" to "Ops chat")
        val feedRow = offer.copy(feed = true, anyItem = true, note = "Ops chat")
        assertEquals(Echoed(feedRow, NONCE), HandoffApi.decodeOffer(noted))
        assertEquals(noted, HandoffApi.encode(feedRow, NONCE))
        assertTrue(noted.size + 1 <= HandoffApi.MAX_EXTRAS, "with label_fi and roles, the largest offer has 15 extras")
        assertEquals(Echoed(feedRow.copy(note = "ä".repeat(24)), NONCE), HandoffApi.decodeOffer(noted + ("note" to "ä".repeat(24))))
        assertTrue("note" in HandoffApi.OFFER_KEYS)
        assertNull(HandoffApi.decodeOffer(offerExtras + ("any" to "1")), "any still needs a where")
    }

    @Test
    fun `a note belongs to a feed row, is a text, and drops the offer whole otherwise`() {
        val feed = offerExtras + mapOf("where" to "feed", "note" to "Ops chat")
        assertNotNull(HandoffApi.decodeOffer(feed))
        val bad =
            listOf(
                offerExtras + ("note" to "Ops chat"), // no where
                offerExtras + mapOf("where" to "send", "note" to "Ops chat"), // a Send to… row has no note
                offerExtras + mapOf("where" to "send", "any" to "1", "note" to "Ops chat"),
                feed + ("note" to ""),
                feed + ("note" to "x".repeat(25)),
                feed + ("note" to "a|b"),
                feed + ("note" to "evil‮note"), // bidi override
                feed + ("note" to "tab\there"),
                feed + ("note" to "   "), // draws nothing
                feed + ("note" to "x".repeat(65)),
                feed + ("where" to "Feed"),
                feed + ("where" to "send,feed"),
                feed + ("where" to "fires"),
                feed + ("any" to "0"),
            )
        bad.forEach { assertNull(HandoffApi.decodeOffer(it), it.toString()) }
        assertEquals(offer.copy(feed = true), HandoffApi.decodeOffer(feed - "note")!!.message, "a note is optional")
    }

    @Test
    fun `a fires plugin offers by FIRES_OFFER, so where=fires and areas are not read here`() {
        assertNull(HandoffApi.decodeOffer(offerExtras + ("where" to "fires")), "fires rows are the fires API's now")
        assertNull(HandoffApi.decodeOffer(offerExtras + ("where" to "fires") + ("areas" to "1")))
        assertEquals(Echoed(offer, NONCE), HandoffApi.decodeOffer(offerExtras + ("areas" to "1")), "an areas extra is not listed")
        assertEquals(Echoed(offer, NONCE), HandoffApi.decodeOffer(offerExtras + ("areas" to "yes")), "and never read")
        val send = offerExtras + ("where" to "send")
        assertEquals(Echoed(offer.copy(send = true), NONCE), HandoffApi.decodeOffer(send + ("areas" to "1")))
        assertFalse(HandoffApi.encode(offer.copy(send = true), NONCE).containsKey("areas"))
        assertFalse("areas" in HandoffApi.OFFER_KEYS)
        assertNull(HandoffApi.decodeOffer(offerExtras + ("any" to "1")), "any item only in Send to…, as before")
    }

    @Test
    fun `ids name each identity once`() {
        assertEquals(setOf(Identity.HOSTILE, Identity.UNKNOWN), HandoffApi.identities("hu"))
        assertEquals("ufnh", HandoffApi.ids(Identity.entries.toSet()), "written in one order")
        assertEquals(Identity.entries.toSet(), HandoffApi.identities("hunf"))
        listOf("hh", "hx", "H", "h,u", " h").forEach { assertNull(HandoffApi.identities(it), it) }
        assertNull(HandoffApi.identities(""))
    }

    @Test
    fun `takes an offer whose symbol is in version 11, as the same offer`() {
        val (taken, _) = assertNotNull(HandoffApi.decodeOffer(offerExtras + ("symbol" to "11031000001219000000")))
        assertEquals(offer, taken)
        assertEquals("10031000001219000000", taken.symbol.sidc)
    }

    @Test
    fun `takes ODMatrix's To Element offer`() {
        val matrix =
            mapOf(
                "v" to "1",
                "provider" to "fi.opendefence.atak.matrix",
                "topic" to "element",
                "label" to "To Element",
                "label_fi" to "Elementiin",
                "app" to "ODMatrix",
                "symbol" to "10031000000000000000",
                "ids" to "hunf", // letters, no separator
                "where" to "send",
                "any" to "1",
                "ver" to "1.0.0+261015",
                "nonce" to NONCE,
                "key" to KEY,
            )
        val (taken, nonce) = assertNotNull(HandoffApi.decodeOffer(matrix))
        assertEquals(NONCE, nonce)
        assertTrue(taken.send && taken.anyItem)
        assertEquals(Identity.entries.toSet(), taken.accepts)
        assertEquals("Elementiin", taken.labelFi)
        assertTrue(matrix.size <= HandoffApi.MAX_EXTRAS)
        assertNull(HandoffApi.decodeOffer(matrix + ("ids" to "h,u,n,f")), "a separator is no identity")
    }

    @Test
    fun `passes on a missing or wrong nonce for the registry to refuse as forged`() {
        assertEquals(Echoed(offer, null), HandoffApi.decodeOffer(offerExtras - "nonce"))
        assertEquals(Echoed(offer, "x"), HandoffApi.decodeOffer(offerExtras + ("nonce" to "x")))
        assertNull(HandoffApi.decodeOffer(offerExtras + ("nonce" to "a".repeat(65))), "too long to be any value")
        val withdraw = mapOf("v" to "1", "provider" to offer.provider)
        assertEquals(Echoed(Withdraw(offer.provider), null), HandoffApi.decodeWithdraw(withdraw))
        assertEquals(Echoed(Withdraw(offer.provider), "x"), HandoffApi.decodeWithdraw(withdraw + ("nonce" to "x")))
        assertNull(HandoffApi.decodeWithdraw(withdraw + ("nonce" to "x‮")))
        listOf<() -> Unit>(
            { HandoffApi.encodeDiscover("x") },
            { HandoffApi.encode(offer, NONCE.uppercase()) },
            { HandoffApi.encode(Withdraw(offer.provider), "") },
        ).forEach { assertFailsWith<IllegalArgumentException> { it() } }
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
                offerExtras + ("symbol" to "10031000001219000002"), // a sector modifier ODMain does not draw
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
                offerExtras - "key",
                offerExtras + ("key" to KEY.uppercase()),
                offerExtras + ("key" to KEY.drop(1)),
                offerExtras + ("key" to "g".repeat(32)),
                offerExtras + ("where" to ""),
                offerExtras + ("where" to "Send"),
                offerExtras + ("where" to "dock"),
                offerExtras + mapOf("where" to "send", "any" to "0"),
                offerExtras + mapOf("where" to "send", "any" to "yes"),
                offerExtras + ("any" to "1"), // any item only in Send to…
                offerExtras + ("where" to "Fires"),
                offerExtras + ("where" to "fires,send"),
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
        assertEquals(Echoed(edge, NONCE), HandoffApi.decodeOffer(offerExtras + limits))
        assertEquals(offerExtras + limits, HandoffApi.encode(edge, NONCE))
    }

    @Test
    fun `ignores extras it does not list, so a newer sender's optional extra keeps v`() {
        val unlisted =
            mapOf("inbox" to "1", "request" to "0a".repeat(16), "evil" to "x\u202e".repeat(40)) + (1..16).associate { "x$it" to "y" }
        assertEquals(Echoed(offer, NONCE), HandoffApi.decodeOffer(offerExtras + unlisted))
        assertEquals(
            Echoed(Withdraw(offer.provider), NONCE),
            HandoffApi.decodeWithdraw(mapOf("v" to "1", "provider" to offer.provider, "nonce" to NONCE) + unlisted),
        )
        assertEquals(
            CallResult(call.id, CallState.SENT, KEY),
            HandoffApi.decodeResult(mapOf("v" to "1", "call" to call.id, "state" to "sent", "key" to KEY) + unlisted),
        )
        assertEquals("x", HandoffApi.decodePing(mapOf("v" to "1", "id" to "x") + unlisted))
    }

    @Test
    fun `decodes a withdrawal of one topic or all`() {
        val extras = mapOf("v" to "1", "provider" to "fi.example.atak.drone", "nonce" to NONCE)
        val all = Withdraw("fi.example.atak.drone")
        val one = Withdraw("fi.example.atak.drone", Topic("example"))
        assertEquals(Echoed(all, NONCE), HandoffApi.decodeWithdraw(extras))
        assertEquals(Echoed(one, NONCE), HandoffApi.decodeWithdraw(extras + ("topic" to "example")))
        assertEquals(extras, HandoffApi.encode(all, NONCE))
        assertEquals(Echoed(one, NONCE), HandoffApi.decodeWithdraw(HandoffApi.encode(one, NONCE)))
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
                "key" to KEY,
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
        assertTrue(HandoffApi.encode(offer, NONCE).size <= HandoffApi.MAX_EXTRAS)
        val bare = Snapshot(uid = "odmain-1", type = "a-u-G", lat = -90.0, lon = 180.0, time = 0L, own = false)
        assertEquals(
            mapOf(
                "v" to "1",
                "call" to call.id,
                "provider" to call.provider,
                "topic" to "example",
                "key" to KEY,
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
    fun `a feed row's hand-off carries the feed, and the largest hand-off has exactly 20 extras`() {
        val feed = "f".repeat(64)
        val feedCall = call.copy(send = true, feed = feed)
        val extras = HandoffApi.encode(feedCall, snapshot)
        assertEquals(feed, extras["feed"])
        assertEquals(HandoffApi.MAX_HANDOFF_EXTRAS, extras.size, "every optional extra, and feed")
        assertEquals(20, extras.size)
        assertTrue(extras.values.all { it.length <= HandoffApi.MAX_VALUE })
        assertEquals(extras - "feed", HandoffApi.encode(call.copy(send = true), snapshot), "no feed, no extra")
        assertEquals(19, HandoffApi.encode(call, snapshot).size)
        assertFalse("feed" in HandoffApi.encode(call.copy(send = true), snapshot))
    }

    @Test
    fun `decodes results`() {
        val extras = mapOf("v" to "1", "call" to call.id, "state" to "open", "key" to KEY)
        CallState.entries.forEach {
            val result = CallResult(call.id, it, KEY)
            assertEquals(result, HandoffApi.decodeResult(HandoffApi.encode(result)))
        }
        assertEquals(CallResult(call.id, CallState.OPEN, KEY), HandoffApi.decodeResult(extras))
        val keyless = CallResult(call.id, CallState.OPEN, null)
        assertEquals(keyless, HandoffApi.decodeResult(extras - "key"), "well-formed: the registry refuses it as forged")
        assertEquals(keyless, HandoffApi.decodeResult(HandoffApi.encode(keyless)))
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
            mapOf("v" to "1", "vmin" to "1", "id" to "sensors-1", "ver" to "1.0.0+261016", "nonce" to NONCE, "has" to "feed,pick"),
            HandoffApi.encodePingResult("sensors-1", "1.0.0+261016", NONCE),
        )
        listOf<() -> Unit>(
            { HandoffApi.encodePingResult("a b", "1.0.0", NONCE) },
            { HandoffApi.encodePingResult("x", "1.0-beta", NONCE) },
            { HandoffApi.encodePingResult("x", "1.0.0", NONCE.uppercase()) },
        ).forEach { assertFailsWith<IllegalArgumentException> { it() } }
        assertEquals(mapOf("v" to "1", "vmin" to "1", "nonce" to NONCE), HandoffApi.encodeDiscover(NONCE))
    }

    @Test
    fun `the PING reply lists what this ODMain takes, as the contract's grammar writes it`() {
        assertEquals("feed,pick", HandoffApi.HAS)
        assertTrue(Regex("[a-z]+(,[a-z]+)*").matches(HandoffApi.HAS))
        assertTrue(HandoffApi.HAS.length <= HandoffApi.MAX_VALUE)
        val reply = HandoffApi.encodePingResult("sensors-1", "1.0.0+261016", NONCE)
        assertEquals(HandoffApi.HAS, reply["has"])
        assertTrue(reply.size <= HandoffApi.MAX_EXTRAS && reply.values.all { it.length <= HandoffApi.MAX_VALUE })
        assertFalse("has" in HandoffApi.encodeDiscover(NONCE), "DISCOVER lists nothing")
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
