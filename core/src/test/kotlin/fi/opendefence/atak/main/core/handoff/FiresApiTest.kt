package fi.opendefence.atak.main.core.handoff

import fi.opendefence.atak.main.core.item.Effect
import fi.opendefence.atak.main.core.item.Priority
import fi.opendefence.atak.main.core.item.RequestState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val KEY = "6b".repeat(16)
private val NONCE = "5a".repeat(16)
private val CALL = "0a".repeat(16)

class FiresApiTest {
    private val offerExtras =
        mapOf(
            "v" to "1",
            "provider" to "fi.example.atak.drones",
            "label" to "Drones",
            "effects" to "uas",
            "nonce" to NONCE,
            "key" to KEY,
        )

    private val offer = FiresOffer("fi.example.atak.drones", "Drones", setOf(Effect.UAS), key = KEY)

    private val askExtras =
        mapOf(
            "v" to "1",
            "provider" to "fi.example.atak.drones",
            "nonce" to NONCE,
            "id" to CALL,
            "t" to "odmain-enemy-3",
            "p" to "high",
            "e" to "uas",
        )

    private val statusExtras =
        mapOf(
            "v" to "1",
            "provider" to "fi.example.atak.drones",
            "nonce" to NONCE,
            "id" to "odmain-req-1",
            "s" to "acc",
            "line" to "Launched 14:12",
        )

    private val delivery =
        FiresDelivery(
            offer,
            "req.1",
            "odmain-enemy-3",
            Priority.HIGH,
            Effect.ANY,
            1_792_490_400L,
            by = "KILO-4",
            unit = "k-j1",
            name = "PANSSARI",
            lat = 60.17,
            lon = 24.9,
            mine = true,
        )

    @Test
    fun `the actions are fixed`() {
        assertEquals("fi.opendefence.atak.main.api.FIRES_OFFER", FiresApi.OFFER)
        assertEquals("fi.opendefence.atak.main.api.FIRES_REQUEST", FiresApi.REQUEST)
        assertEquals("fi.opendefence.atak.main.api.FIRES_ASK", FiresApi.ASK)
        assertEquals("fi.opendefence.atak.main.api.FIRES_ASK.result", FiresApi.ASK_RESULT)
        assertEquals("fi.opendefence.atak.main.api.FIRES_STATUS", FiresApi.STATUS)
        assertEquals("fi.opendefence.atak.main.api.FIRES_WITHDRAW", FiresApi.WITHDRAW)
    }

    @Test
    fun `decodes an offer and encodes it back, the effects in either order`() {
        assertEquals(Echoed(offer, NONCE), FiresApi.decodeOffer(offerExtras))
        assertEquals(offerExtras, FiresApi.encode(offer, NONCE))
        val both = offer.copy(effects = setOf(Effect.IND, Effect.UAS))
        assertEquals(Echoed(both, NONCE), FiresApi.decodeOffer(offerExtras + ("effects" to "ind,uas")))
        assertEquals("uas,ind", FiresApi.encode(both, NONCE)["effects"], "written in one order")
        assertEquals(Echoed(both, NONCE), FiresApi.decodeOffer(FiresApi.encode(both, NONCE)))
        assertTrue(offer.serves(Effect.ANY) && offer.serves(Effect.UAS) && !offer.serves(Effect.IND))
    }

    @Test
    fun `passes on a missing or wrong nonce for the registry to refuse as forged`() {
        assertEquals(Echoed(offer, null), FiresApi.decodeOffer(offerExtras - "nonce"))
        assertEquals(Echoed(offer, "x"), FiresApi.decodeOffer(offerExtras + ("nonce" to "x")))
        assertNull(FiresApi.decodeOffer(offerExtras + ("nonce" to "a".repeat(65))), "too long to be any value")
        assertEquals(null, FiresApi.decodeAsk(askExtras - "nonce")?.nonce)
        assertEquals(null, FiresApi.decodeStatus(statusExtras - "nonce")?.nonce)
        assertEquals(null, FiresApi.decodeWithdraw(mapOf("v" to "1", "provider" to offer.provider))?.nonce)
        listOf<() -> Unit>(
            { FiresApi.encode(offer, "") },
            { FiresApi.encode(FiresStatus(offer.provider, "a", RequestState.DONE, "x"), "no") },
            { FiresApi.encodeWithdraw(offer.provider, "no") },
            { FiresApi.encodeWithdraw("x", NONCE) },
        ).forEach { assertFailsWith<IllegalArgumentException> { it() } }
    }

    @Test
    fun `rejects malformed offers whole`() {
        val bad =
            listOf(
                offerExtras - "v",
                offerExtras + ("v" to "0"),
                offerExtras + ("v" to "01"),
                offerExtras - "provider",
                offerExtras + ("provider" to "drones"),
                offerExtras + ("provider" to "Fi.example.atak.drones"),
                offerExtras - "label",
                offerExtras + ("label" to ""),
                offerExtras + ("label" to "x".repeat(25)),
                offerExtras + ("label" to "a|b"),
                offerExtras + ("label" to "evil‮label"),
                offerExtras + ("label" to "   "),
                offerExtras + ("label" to "Drones 🚁"),
                offerExtras - "effects",
                offerExtras + ("effects" to ""),
                offerExtras + ("effects" to "any"),
                offerExtras + ("effects" to "uas,uas"),
                offerExtras + ("effects" to "uas,"),
                offerExtras + ("effects" to ",uas"),
                offerExtras + ("effects" to "uas, ind"),
                offerExtras + ("effects" to "UAS"),
                offerExtras + ("effects" to "uas;ind"),
                offerExtras + ("effects" to "uas,any"),
                offerExtras - "key",
                offerExtras + ("key" to KEY.uppercase()),
                offerExtras + ("key" to KEY.drop(1)),
            )
        bad.forEach { assertNull(FiresApi.decodeOffer(it), it.toString()) }
    }

    @Test
    fun `takes a label at its limit and ignores extras it does not list`() {
        val label = "ä".repeat(24)
        assertEquals(Echoed(offer.copy(label = label), NONCE), FiresApi.decodeOffer(offerExtras + ("label" to label)))
        val unlisted = mapOf("image" to "x".repeat(64), "evil" to "x‮".repeat(40)) + (1..16).associate { "x$it" to "y" }
        assertEquals(Echoed(offer, NONCE), FiresApi.decodeOffer(offerExtras + unlisted))
        val status = FiresStatus(offer.provider, "odmain-req-1", RequestState.ACCEPTED, "Launched 14:12")
        assertEquals(Echoed(status, NONCE), FiresApi.decodeStatus(statusExtras + unlisted))
        assertFailsWith<IllegalArgumentException> { offer.copy(effects = emptySet()) }
        assertFailsWith<IllegalArgumentException> { offer.copy(effects = setOf(Effect.ANY)) }
        assertFailsWith<IllegalArgumentException> { offer.copy(version = 1000) }
    }

    @Test
    fun `encodes the request to a plugin with its provider and key and what is known`() {
        assertEquals(
            mapOf(
                "v" to "1",
                "provider" to "fi.example.atak.drones",
                "key" to KEY,
                "id" to "req.1",
                "t" to "odmain-enemy-3",
                "p" to "high",
                "e" to "any",
                "ts" to "1792490400",
                "by" to "KILO-4",
                "u" to "k-j1",
                "name" to "PANSSARI",
                "lat" to "60.170000",
                "lon" to "24.900000",
                "mine" to "1",
            ),
            FiresApi.encode(delivery),
        )
        val area = FiresApi.encode(delivery.copy(area = true))
        assertEquals(FiresApi.encode(delivery) + ("g" to "area"), area)
        assertEquals(15, area.size, "every extra at once still fits the 16")
        assertTrue(area.size <= HandoffApi.MAX_EXTRAS)
        assertFalse("g" in FiresApi.encode(delivery), "a mark has no g")
        val bare = delivery.copy(by = null, unit = null, name = null, lat = null, lon = null, mine = false)
        assertEquals(setOf("v", "provider", "key", "id", "t", "p", "e", "ts"), FiresApi.encode(bare).keys)
        assertTrue(FiresApi.encode(delivery).size <= HandoffApi.MAX_EXTRAS)
        val edge = FiresApi.encode(delivery.copy(lat = -0.000001, lon = -179.9999999))
        assertEquals("-0.000001", edge["lat"])
        assertEquals("-180.000000", edge["lon"])
    }

    @Test
    fun `a request to a plugin refuses what the grammar does not allow`() {
        listOf<() -> Unit>(
            { delivery.copy(id = "has space") },
            { delivery.copy(id = "a".repeat(33)) },
            { delivery.copy(target = "a/b") },
            { delivery.copy(asked = -1) },
            { delivery.copy(by = "") },
            { delivery.copy(by = "a|b") },
            { delivery.copy(by = "x".repeat(25)) },
            { delivery.copy(unit = "a b") },
            { delivery.copy(name = "bad‮name") },
            { delivery.copy(name = "x".repeat(25)) },
            { delivery.copy(lat = 91.0) },
            { delivery.copy(lon = -180.5) },
            { delivery.copy(lat = null) },
            { delivery.copy(lon = null) },
        ).forEachIndexed { i, make -> assertFailsWith<IllegalArgumentException>("case $i") { make() } }
    }

    @Test
    fun `decodes an ask, and rejects each malformed extra`() {
        val ask = FiresAsk(offer.provider, CALL, "odmain-enemy-3", Priority.HIGH, Effect.UAS)
        assertEquals(Echoed(ask, NONCE), FiresApi.decodeAsk(askExtras))
        assertEquals(askExtras, FiresApi.encode(ask, NONCE))
        Priority.entries.forEach { p ->
            Effect.entries.forEach { e ->
                val one = ask.copy(priority = p, effect = e)
                assertEquals(Echoed(one, NONCE), FiresApi.decodeAsk(FiresApi.encode(one, NONCE)), "$p $e")
            }
        }
        val bad =
            listOf(
                askExtras - "v",
                askExtras + ("v" to "2"),
                askExtras + ("v" to "x"),
                askExtras - "provider",
                askExtras + ("provider" to "x"),
                askExtras - "id",
                askExtras + ("id" to "short"),
                askExtras + ("id" to CALL.uppercase()),
                askExtras - "t",
                askExtras + ("t" to ""),
                askExtras + ("t" to "a/b"),
                askExtras + ("t" to "x".repeat(65)),
                askExtras - "p",
                askExtras + ("p" to "HIGH"),
                askExtras + ("p" to "urgent"),
                askExtras - "e",
                askExtras + ("e" to "drone"),
                askExtras + ("e" to ""),
                askExtras + ("e" to "uas‮"),
            )
        bad.forEach { assertNull(FiresApi.decodeAsk(it), it.toString()) }
        assertFailsWith<IllegalArgumentException> { FiresApi.encode(ask.copy(id = "x"), NONCE) }
        assertFailsWith<IllegalArgumentException> { FiresApi.encode(ask.copy(target = "a/b"), NONCE) }
    }

    @Test
    fun `the reply to an ask says sent with the request or refused and why`() {
        assertEquals(mapOf("v" to "1", "id" to CALL, "state" to "sent", "req" to "abc"), FiresApi.askSent(CALL, "abc"))
        assertEquals(mapOf("v" to "1", "id" to CALL, "state" to "refused", "why" to "feed"), FiresApi.askRefused(CALL, AskWhy.FEED))
        assertEquals("mark", FiresApi.askRefused(CALL, AskWhy.MARK)["why"])
        listOf<() -> Unit>(
            { FiresApi.askSent("x", "abc") },
            { FiresApi.askSent(CALL, "has space") },
            { FiresApi.askRefused("x", AskWhy.FEED) },
        ).forEach { assertFailsWith<IllegalArgumentException> { it() } }
    }

    @Test
    fun `decodes a status of any state but snt, and rejects each malformed extra`() {
        val status = FiresStatus(offer.provider, "odmain-req-1", RequestState.ACCEPTED, "Launched 14:12")
        assertEquals(Echoed(status, NONCE), FiresApi.decodeStatus(statusExtras))
        assertEquals(statusExtras, FiresApi.encode(status, NONCE))
        RequestState.entries.filter { it != RequestState.SENT }.forEach {
            val one = status.copy(state = it)
            assertEquals(Echoed(one, NONCE), FiresApi.decodeStatus(FiresApi.encode(one, NONCE)), "$it")
        }
        val line48 = "l".repeat(48)
        assertEquals(line48, FiresApi.decodeStatus(statusExtras + ("line" to line48))?.message?.line)
        val bad =
            listOf(
                statusExtras - "v",
                statusExtras + ("v" to "0"),
                statusExtras - "provider",
                statusExtras + ("provider" to "x"),
                statusExtras - "id",
                statusExtras + ("id" to "has space"),
                statusExtras + ("id" to "a".repeat(33)),
                statusExtras - "s",
                statusExtras + ("s" to "snt"),
                statusExtras + ("s" to "fired"),
                statusExtras + ("s" to "ACC"),
                statusExtras - "line",
                statusExtras + ("line" to ""),
                statusExtras + ("line" to "   "),
                statusExtras + ("line" to "a|b"),
                statusExtras + ("line" to "x".repeat(49)),
                statusExtras + ("line" to "tab\there"),
                statusExtras + ("line" to "bad‮line"),
                statusExtras + ("line" to "Launched 🚁"),
            )
        bad.forEach { assertNull(FiresApi.decodeStatus(it), it.toString()) }
        assertFailsWith<IllegalArgumentException> { status.copy(state = RequestState.SENT) }
        assertFailsWith<IllegalArgumentException> { status.copy(line = "x".repeat(49)) }
    }

    @Test
    fun `decodes a withdrawal`() {
        val extras = mapOf("v" to "1", "provider" to offer.provider, "nonce" to NONCE)
        assertEquals(Echoed(Withdraw(offer.provider), NONCE), FiresApi.decodeWithdraw(extras))
        assertEquals(extras, FiresApi.encodeWithdraw(offer.provider, NONCE))
        listOf(extras - "v", extras - "provider", extras + ("provider" to "x"), extras + ("v" to "1000"), extras + ("v" to "2"))
            .forEach { assertNull(FiresApi.decodeWithdraw(it), it.toString()) }
    }

    @Test
    fun `the key sets are the contract's`() {
        assertEquals(setOf("v", "provider", "label", "effects", "nonce", "key"), FiresApi.OFFER_KEYS)
        assertEquals(setOf("v", "provider", "nonce", "id", "t", "p", "e"), FiresApi.ASK_KEYS)
        assertEquals(setOf("v", "provider", "nonce", "id", "s", "line"), FiresApi.STATUS_KEYS)
        assertEquals(setOf("v", "provider", "nonce"), FiresApi.WITHDRAW_KEYS)
    }
}
