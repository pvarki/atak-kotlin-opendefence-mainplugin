package fi.opendefence.atak.main.core.handoff

import fi.opendefence.atak.main.core.item.Topic
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val KEY = "6b".repeat(16)
private val NONCE = "5a".repeat(16)
private val CALL = "0a".repeat(16)

class BarApiTest {
    private val offerExtras =
        mapOf(
            "v" to "1",
            "provider" to "fi.example.atak.chat",
            "topic" to "chat",
            "label" to "Chat",
            "label_fi" to "Keskustelu",
            "app" to "Chatter",
            "icon" to "fi.example.atak.chat.bar",
            "ver" to "1.0.0+261021",
            "nonce" to NONCE,
            "key" to KEY,
        )

    private val offer =
        BarOffer(
            provider = "fi.example.atak.chat",
            topic = Topic("chat"),
            label = "Chat",
            labelFi = "Keskustelu",
            app = "Chatter",
            icon = "fi.example.atak.chat.bar",
            appVersion = "1.0.0+261021",
            key = KEY,
        )

    @Test
    fun `the actions are fixed`() {
        assertEquals("fi.opendefence.atak.main.api.BAR_OFFER", BarApi.OFFER)
        assertEquals("fi.opendefence.atak.main.api.BAR_WITHDRAW", BarApi.WITHDRAW)
        assertEquals("fi.opendefence.atak.main.api.BAR_BADGE", BarApi.BADGE)
        assertEquals("fi.opendefence.atak.main.api.BAR_TAP", BarApi.TAP)
    }

    @Test
    fun `decodes a bar offer, and encodes it back`() {
        assertEquals(Echoed(offer, NONCE), BarApi.decodeOffer(offerExtras))
        assertEquals(offerExtras, BarApi.encode(offer, NONCE))
        val plain = offer.copy(labelFi = null)
        assertEquals(Echoed(plain, NONCE), BarApi.decodeOffer(BarApi.encode(plain, NONCE)))
        assertEquals("fi.example.atak.chat/chat", offer.id)
        assertEquals("Keskustelu", offer.labelIn(finnish = true))
        assertEquals("Chat", offer.labelIn(finnish = false))
        assertEquals("Chat", plain.labelIn(finnish = true), "no Finnish label: the one there is")
        assertTrue(offerExtras.size <= HandoffApi.MAX_EXTRAS)
    }

    @Test
    fun `takes ODMatrix's Chat with the icon of its own toolbar item, its package name`() {
        val matrix =
            mapOf(
                "v" to "1",
                "provider" to "fi.opendefence.atak.matrix",
                "topic" to "chat",
                "label" to "Chat",
                "label_fi" to "Chat",
                "app" to "ODMatrix",
                "icon" to "fi.opendefence.atak.matrix",
                "ver" to "1.0.0+261021",
                "nonce" to NONCE,
                "key" to KEY,
            )
        val (taken, nonce) = assertNotNull(BarApi.decodeOffer(matrix))
        assertEquals(NONCE, nonce)
        assertEquals("fi.opendefence.atak.matrix", taken.icon)
    }

    @Test
    fun `an offer sent in the turn its provider adds its toolbar item is held, then shown, and one never added refused`() {
        var now = 0L
        val atak = mutableSetOf<String>()
        val registry = BarRegistry({ now }, { CALL }, NONCE, emptySet()) { it in atak }
        val (sent, nonce) = assertNotNull(BarApi.decodeOffer(offerExtras))
        assertEquals(Verdict.HELD, registry.offer(sent, nonce), "ATAK holds no picture for the item yet")
        assertEquals(0L, registry.nextLook())
        atak += sent.icon // ATAK takes the toolbar item in on a later turn
        assertEquals(0, registry.look())
        assertEquals(listOf(BarButton(sent)), registry.buttons, "shown without a DISCOVER")
        registry.withdraw(Withdraw(sent.provider), NONCE)
        atak.clear()
        assertEquals(Verdict.HELD, registry.offer(sent, nonce))
        var refused = 0
        while (true) { // looking whenever nextLook says, as `:app` does
            now += registry.nextLook() ?: break
            refused += registry.look()
        }
        assertEquals(1, refused, "refused once the window ends")
        assertEquals(BarRegistry.HOLD_MS, now)
        assertEquals(emptyList(), registry.buttons)
    }

    @Test
    fun `passes on a missing or wrong nonce for the registry to refuse as forged`() {
        assertEquals(Echoed(offer, null), BarApi.decodeOffer(offerExtras - "nonce"))
        assertEquals(Echoed(offer, "x"), BarApi.decodeOffer(offerExtras + ("nonce" to "x")))
        assertNull(BarApi.decodeOffer(offerExtras + ("nonce" to "a".repeat(65))), "too long to be any value")
        val badge = mapOf("v" to "1", "provider" to offer.provider, "topic" to "chat", "count" to "3")
        assertEquals(Echoed(BarBadge(offer.provider, Topic("chat"), 3), null), BarApi.decodeBadge(badge))
        assertEquals(Echoed(BarBadge(offer.provider, Topic("chat"), 3), "x"), BarApi.decodeBadge(badge + ("nonce" to "x")))
        listOf<() -> Unit>(
            { BarApi.encode(offer, NONCE.uppercase()) },
            { BarApi.encode(BarBadge(offer.provider, Topic("chat"), 1), "") },
            { BarApi.encode(BarTap("x", offer)) },
        ).forEach { assertFailsWith<IllegalArgumentException> { it() } }
    }

    @Test
    fun `rejects malformed bar offers whole`() {
        val bad =
            listOf(
                offerExtras - "v",
                offerExtras + ("v" to "0"),
                offerExtras + ("v" to "01"),
                offerExtras + ("v" to "1000"),
                offerExtras - "provider",
                offerExtras + ("provider" to "chat"),
                offerExtras + ("provider" to "fi.example"),
                offerExtras + ("provider" to "Fi.example.atak.chat"),
                offerExtras - "topic",
                offerExtras + ("topic" to "Chat"),
                offerExtras - "label",
                offerExtras + ("label" to ""),
                offerExtras + ("label" to "x".repeat(13)),
                offerExtras + ("label" to "a|b"),
                offerExtras + ("label" to "evil‮label"), // bidi override
                offerExtras + ("label" to "tab\there"),
                offerExtras + ("label" to "   "), // draws nothing
                offerExtras + ("label" to "Chat​"), // a zero-width space
                offerExtras + ("label" to "́Chat"), // a mark first
                offerExtras + ("label" to "Chat"), // private use
                offerExtras + ("label" to "Chat 💬"), // outside the plane
                offerExtras + ("label_fi" to "x".repeat(13)),
                offerExtras + ("label_fi" to ""),
                offerExtras - "app",
                offerExtras + ("app" to "x".repeat(17)),
                offerExtras + ("app" to "OD Main"),
                offerExtras - "icon",
                offerExtras + ("icon" to ""),
                offerExtras + ("icon" to "fi.opendefence.atak.matrix"), // another plugin's item
                offerExtras + ("icon" to "fi.example.atak"), // above the provider
                offerExtras + ("icon" to "fi.example.atak.chatter"), // not under it
                offerExtras + ("icon" to "fi.example.atak.chat."),
                offerExtras + ("icon" to "fi.example.atak.chat..bar"),
                offerExtras + ("icon" to "fi.example.atak.chat.Bar"),
                offerExtras + ("icon" to "fi.example.atak.chat.bar-1"),
                offerExtras + ("icon" to "fi.example.atak.chat.bar/1"),
                offerExtras + ("icon" to "fi.example.atak.chat." + "b".repeat(44)), // 65 characters
                offerExtras - "ver",
                offerExtras + ("ver" to "1.0-beta"),
                offerExtras - "key",
                offerExtras + ("key" to KEY.uppercase()),
                offerExtras + ("key" to KEY.drop(1)),
            )
        bad.forEach { assertNull(BarApi.decodeOffer(it), it.toString()) }
    }

    @Test
    fun `takes every field at its limit`() {
        val provider = "fi.example.atak." + "x".repeat(32)
        val limits =
            mapOf(
                "provider" to provider,
                "label" to "l".repeat(12),
                "label_fi" to "ä".repeat(12),
                "app" to "a".repeat(16),
                "icon" to "$provider." + "i".repeat(15),
            )
        val edge =
            offer.copy(
                provider = provider,
                label = limits.getValue("label"),
                labelFi = limits.getValue("label_fi"),
                app = limits.getValue("app"),
                icon = limits.getValue("icon"),
            )
        assertEquals(listOf(48, 12, 12, 16, 64), limits.values.map { it.length })
        assertEquals(Echoed(edge, NONCE), BarApi.decodeOffer(offerExtras + limits))
        assertEquals(offerExtras + limits, BarApi.encode(edge, NONCE))
        assertTrue(BarApi.isIcon("fi.example.atak.chat.a.b_2.c", "fi.example.atak.chat"), "parts of letters, digits and _")
    }

    @Test
    fun `ignores extras it does not list, so a newer sender's optional extra keeps v`() {
        val unlisted = mapOf("image" to "x".repeat(64), "evil" to "x‮".repeat(40)) + (1..16).associate { "x$it" to "y" }
        assertEquals(Echoed(offer, NONCE), BarApi.decodeOffer(offerExtras + unlisted))
        val badge = mapOf("v" to "1", "provider" to offer.provider, "topic" to "chat", "count" to "3", "nonce" to NONCE)
        assertEquals(Echoed(BarBadge(offer.provider, Topic("chat"), 3), NONCE), BarApi.decodeBadge(badge + unlisted))
    }

    @Test
    fun `a label never reads as one of ODMain's own buttons or names`() {
        val reserved =
            listOf(
                "Friendly",
                "FRIENDLY",
                "friend ly",
                "Fr1endly",
                "Omat",
                "Observations",
                "Havainnot",
                "Inbox",
                "Inb0x",
                "In.box",
                "Ιnbox", // a Greek capital iota
                "Іnbox", // a Cyrillic i
                "Ínbox",
                "Saapuneet",
                "Markers",
                "Merkit",
                "Enemy",
                "Vihollinen",
                "ODMain",
                "O.D. Main",
                "OpenDefence Main",
            )
        reserved.forEach { assertTrue(BarApi.reserved(it), it) }
        listOf("Chat", "Inboxes", "Friend", "Matrix", "Voice", "Main", "Echo").forEach { assertFalse(BarApi.reserved(it), it) }
    }

    @Test
    fun `decodes a badge of 0 to 99 in plain digits`() {
        val extras = mapOf("v" to "1", "provider" to offer.provider, "topic" to "chat", "count" to "7", "nonce" to NONCE)
        assertEquals(Echoed(BarBadge(offer.provider, Topic("chat"), 7), NONCE), BarApi.decodeBadge(extras))
        assertEquals(extras, BarApi.encode(BarBadge(offer.provider, Topic("chat"), 7), NONCE))
        listOf("0", "9", "10", "99").forEach { assertEquals(it.toInt(), BarApi.decodeBadge(extras + ("count" to it))?.message?.count) }
        val bad =
            listOf(
                extras - "v",
                extras - "provider",
                extras + ("provider" to "x"),
                extras - "topic",
                extras + ("topic" to "A"),
                extras - "count",
                extras + ("count" to ""),
                extras + ("count" to "100"),
                extras + ("count" to "-1"),
                extras + ("count" to "07"),
                extras + ("count" to "1.0"),
                extras + ("count" to " 1"),
                extras + ("count" to "٣"), // an Arabic-Indic three
            )
        bad.forEach { assertNull(BarApi.decodeBadge(it), it.toString()) }
        assertFailsWith<IllegalArgumentException> { BarBadge(offer.provider, Topic("chat"), 100) }
    }

    @Test
    fun `BAR_WITHDRAW carries WITHDRAW's extras`() {
        val extras = mapOf("v" to "1", "provider" to offer.provider, "topic" to "chat", "nonce" to NONCE)
        assertEquals(Echoed(Withdraw(offer.provider, Topic("chat")), NONCE), HandoffApi.decodeWithdraw(extras))
        assertEquals(HandoffApi.WITHDRAW_KEYS, BarApi.WITHDRAW_KEYS)
    }

    @Test
    fun `a tap carries the button's topic and key and a call, nothing of the map`() {
        assertEquals(
            mapOf(
                "v" to "1",
                "provider" to "fi.example.atak.chat",
                "topic" to "chat",
                "key" to KEY,
                "call" to CALL,
            ),
            BarApi.encode(BarTap(CALL, offer)),
        )
        assertEquals("2", BarApi.encode(BarTap(CALL, offer.copy(version = 2)))["v"], "the version of the offer it answers")
    }
}
