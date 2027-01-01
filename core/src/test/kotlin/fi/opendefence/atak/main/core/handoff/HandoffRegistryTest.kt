package fi.opendefence.atak.main.core.handoff

import fi.opendefence.atak.main.core.item.Topic
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.parseSidc
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val KEY = "6b".repeat(16)
private val OTHER = "7c".repeat(16)
private val NONCE = "5a".repeat(16)

// Messages that echo this start's nonce; the nonce's own tests pass it explicitly.
private fun HandoffRegistry.offer(offer: Offer) = offer(offer, NONCE)

private fun HandoffRegistry.withdraw(withdraw: Withdraw) = withdraw(withdraw, NONCE)

class HandoffRegistryTest {
    private var now = 1_000L
    private var issued = 0
    private var nextId: () -> String = { "%032x".format(Locale.ROOT, ++issued) }
    private val registry = HandoffRegistry({ now }, { nextId() }, NONCE)

    private fun offer(
        provider: String = "fi.example.atak.drone",
        topic: String = "example",
        label: String = "Drone task",
        accepts: Set<Identity> = setOf(Identity.HOSTILE, Identity.UNKNOWN),
        roles: Set<String> = emptySet(),
        version: Int = 1,
    ) = Offer(provider, Topic(topic), label, null, "Drone", parseSidc("10031000001219000000")!!, accepts, roles, version, "1.0.0", KEY)

    private fun result(
        call: Call,
        state: CallState,
    ) = registry.result(CallResult(call.id, state, call.key))

    // A call to [offer] that times out: one miss.
    private fun miss(
        offer: Offer,
        mark: String = "odmain-miss",
    ) {
        val call = assertNotNull(registry.begin(mark, offer))
        now += HandoffRegistry.OPEN_TIMEOUT_MS
        assertTrue(registry.overdue(call.id))
    }

    // Whether [offer]'s provider has no misses counted: two more keep its offers, a third takes them.
    private fun cleanCount(offer: Offer): Boolean {
        repeat(HandoffRegistry.MAX_MISSES - 1) { miss(offer) }
        return offer in registry.offers
    }

    @Test
    fun `takes offers and their repeats, and withdraws one topic or all`() {
        val a = offer()
        val b = offer(topic = "second", label = "Second")
        assertEquals(Verdict.TAKEN, registry.offer(a))
        assertEquals(Verdict.TAKEN, registry.offer(b))
        assertEquals(Verdict.TAKEN, registry.offer(a), "a repeat refreshes")
        assertEquals(listOf(a, b), registry.offers)
        registry.withdraw(Withdraw(a.provider, Topic("second")))
        assertEquals(listOf(a), registry.offers)
        registry.withdraw(Withdraw("fi.example.atak.other"))
        assertEquals(listOf(a), registry.offers)
        registry.withdraw(Withdraw(a.provider))
        assertEquals(emptyList(), registry.offers)
        assertEquals(Verdict.TAKEN, registry.offer(a.copy(label = "Changed")), "after WITHDRAW anyone may take the id")
    }

    @Test
    fun `offers and withdrawals without this start's nonce are forged, before any limit`() {
        val a = offer()
        assertEquals(Verdict.FORGED, registry.offer(a, null), "no nonce")
        assertEquals(Verdict.FORGED, registry.offer(a, OTHER), "another nonce")
        assertEquals(Verdict.FORGED, registry.offer(offer(provider = "fi.example.new", version = 2), OTHER), "before the version")
        assertEquals(emptyList(), registry.offers, "so no forged OFFER takes a provider's room")
        val flood =
            (1..HandoffRegistry.MAX_OFFERS_PER_MINUTE + 1).map { offer(topic = "t$it") } +
                (1..20).map { offer(provider = "fi.example.p$it") }
        flood.forEach { assertEquals(Verdict.FORGED, registry.offer(it, OTHER)) }
        assertEquals(Verdict.TAKEN, registry.offer(a), "the forged offers took no room or rate")
        val call = assertNotNull(registry.begin("odmain-1", a))
        assertEquals(Verdict.FORGED, registry.offer(a.copy(label = "Impostor"), OTHER), "forged, so not even claimed")
        assertEquals(Verdict.FORGED, registry.withdraw(Withdraw(a.provider), null))
        assertEquals(Verdict.FORGED, registry.withdraw(Withdraw(a.provider, a.topic), OTHER))
        assertEquals(listOf(a), registry.offers, "a forged WITHDRAW hides nothing")
        assertTrue(registry.waiting(call.id), "and ends no call in flight")
        assertFalse(registry.orphaned(call.id))
        assertEquals(3 + flood.size + 3, registry.forged)
        assertEquals(Verdict.TAKEN, registry.withdraw(Withdraw(a.provider)))
        assertEquals(emptyList(), registry.offers)
        assertTrue(registry.orphaned(call.id), "a WITHDRAW with the nonce does")
    }

    @Test
    fun `after a restart the offers and withdrawals of the run before are forged`() {
        val a = offer()
        assertEquals(Verdict.TAKEN, registry.offer(a))
        assertEquals(NONCE, registry.discovery()["nonce"])
        assertEquals(NONCE, registry.pingResult("x", "1.0.0")["nonce"])
        val restarted = HandoffRegistry({ now }, { nextId() }, OTHER)
        assertEquals(mapOf("v" to "1", "vmin" to "1", "nonce" to OTHER), restarted.discovery())
        assertEquals(OTHER, restarted.pingResult("x", "1.0.0")["nonce"], "a provider learns the new nonce from its PING")
        assertEquals(Verdict.FORGED, restarted.offer(a, NONCE), "an OFFER replayed from before the restart")
        assertEquals(Verdict.FORGED, restarted.withdraw(Withdraw(a.provider), NONCE), "a stale nonce")
        assertEquals(2, restarted.forged)
        assertEquals(emptyList(), restarted.offers)
        assertEquals(Verdict.TAKEN, restarted.offer(a, OTHER), "the answer to the new DISCOVER")
        assertFailsWith<IllegalArgumentException> { HandoffRegistry({ now }, { nextId() }, "not a token") }
    }

    @Test
    fun `a topic's label and symbol hold until withdrawn, and the rest updates in place`() {
        val first = offer()
        val second = offer(topic = "second", label = "Second")
        registry.offer(first)
        registry.offer(second)
        listOf(
            first.copy(label = "Impostor"),
            first.copy(labelFi = "Huijari"),
            first.copy(symbol = parseSidc("10061000001219000000")!!),
        ).forEach { assertEquals(Verdict.CLAIMED, registry.offer(it), it.toString()) }
        assertEquals(listOf(first, second), registry.offers)
        val updated = first.copy(app = "Drone 2", appVersion = "2.0.0", accepts = setOf(Identity.FRIEND), roles = setOf("HQ"))
        assertEquals(Verdict.TAKEN, registry.offer(updated), "an updated provider that never withdrew")
        assertEquals(listOf(updated, second), registry.offers, "in arrival order")
    }

    @Test
    fun `caps providers, topics and offers`() {
        (1..4).forEach { assertEquals(Verdict.TAKEN, registry.offer(offer(provider = "fi.example.p$it"))) }
        assertEquals(Verdict.FULL, registry.offer(offer(provider = "fi.example.p5")), "a fifth provider")
        (1..3).forEach { assertEquals(Verdict.TAKEN, registry.offer(offer(provider = "fi.example.p1", topic = "t$it"))) }
        assertEquals(Verdict.FULL, registry.offer(offer(provider = "fi.example.p1", topic = "t4")), "a fifth topic")
        assertEquals(Verdict.TAKEN, registry.offer(offer(provider = "fi.example.p2", topic = "t1")))
        assertEquals(8, registry.offers.size)
        assertEquals(Verdict.FULL, registry.offer(offer(provider = "fi.example.p3", topic = "t1")), "a ninth offer")
    }

    @Test
    fun `more than ten new offers a minute from one provider are ignored for that minute`() {
        val held = (1..4).map { offer(topic = "t$it", label = "T$it") }
        held.forEach { assertEquals(Verdict.TAKEN, registry.offer(it)) }
        (5..10).forEach { assertEquals(Verdict.FULL, registry.offer(offer(topic = "t$it"))) }
        assertEquals(Verdict.RATE, registry.offer(offer(topic = "t11")))
        assertEquals(Verdict.DROPPED, registry.offer(offer(topic = "t12")), "reported once")
        assertEquals(Verdict.TAKEN, registry.offer(held[0]), "a repeat of an offer held is free")
        registry.withdraw(Withdraw(held[0].provider, held[0].topic))
        assertEquals(Verdict.DROPPED, registry.offer(held[0]))
        assertEquals(Verdict.TAKEN, registry.offer(offer(provider = "fi.example.atak.other")), "others are not held back")
        now += 60_000
        assertEquals(Verdict.TAKEN, registry.offer(held[0]))
    }

    @Test
    fun `a provider answering every discover with all its topics is never held back`() {
        val topics = (1..HandoffRegistry.MAX_TOPICS).map { offer(topic = "t$it", label = "T$it") }
        repeat(HandoffRegistry.MAX_OFFERS_PER_MINUTE) { topics.forEach { assertEquals(Verdict.TAKEN, registry.offer(it)) } }
        registry.withdraw(Withdraw(topics[0].provider))
        topics.forEach { assertEquals(Verdict.TAKEN, registry.offer(it), "a reload in the same minute") }
        assertEquals(topics, registry.offers)
    }

    @Test
    fun `a flood of provider ids leaves bounded state`() {
        (1..16).forEach { registry.offer(offer(provider = "fi.example.p$it")) }
        assertEquals(Verdict.DROPPED, registry.offer(offer(provider = "fi.example.p17")))
        now += 60_000
        assertEquals(Verdict.FULL, registry.offer(offer(provider = "fi.example.p17")))
    }

    @Test
    fun `offers outside the versions are ignored, each version reported once`() {
        val registry = HandoffRegistry({ now }, { nextId() }, NONCE, versions = 2..3)
        assertEquals(Verdict.TAKEN, registry.offer(offer(version = 2)), "v-1 still works")
        val old = offer(provider = "fi.example.old", version = 1)
        val new = offer(provider = "fi.example.new", version = 4)
        assertEquals(Verdict.VERSION, registry.offer(old))
        assertEquals(Verdict.DROPPED, registry.offer(old.copy(provider = "fi.example.old2")), "reported once per version")
        assertEquals(Verdict.VERSION, registry.offer(new))
        assertEquals(Verdict.TAKEN, registry.offer(offer(version = 3)), "a provider moves to another version ODMain speaks")
        assertEquals(listOf("fi.example.atak.drone"), registry.offers.map { it.provider }, "none outside them held")
        assertEquals(Verdict.TAKEN, registry.offer(old.copy(version = 3)), "an update takes the offer")
        assertEquals(listOf("fi.example.atak.drone", "fi.example.old"), registry.offers.map { it.provider })
    }

    @Test
    fun `offers for a mark follow identity and role, the last used first`() {
        val a = offer(provider = "fi.example.a", accepts = setOf(Identity.HOSTILE))
        val b = offer(provider = "fi.example.b", accepts = setOf(Identity.HOSTILE, Identity.UNKNOWN))
        val c = offer(provider = "fi.example.c", accepts = setOf(Identity.HOSTILE), roles = setOf("HQ"))
        listOf(a, b, c).forEach(registry::offer)
        assertEquals(listOf(a, b), registry.offersFor(Identity.HOSTILE, "Team Member", null))
        assertEquals(listOf(a, b), registry.offersFor(Identity.HOSTILE, null, null))
        assertEquals(listOf(a, b, c), registry.offersFor(Identity.HOSTILE, "HQ", "stale/value"))
        assertEquals(listOf(c, a, b), registry.offersFor(Identity.HOSTILE, "HQ", c.id))
        assertEquals(listOf(b), registry.offersFor(Identity.UNKNOWN, "HQ", a.id))
        assertEquals(emptyList(), registry.offersFor(Identity.FRIEND, "HQ", null))
        assertEquals(
            emptyList(),
            HandoffRegistry({ now }, { nextId() }, NONCE).offersFor(Identity.HOSTILE, "HQ", null),
            "no provider, no entry",
        )
    }

    @Test
    fun `Send to offers are destination rows, never HAND TO entries`() {
        val card = offer(provider = "fi.example.a")
        val row = offer(provider = "fi.example.b").copy(send = true, anyItem = true)
        val hq = offer(provider = "fi.example.c", roles = setOf("HQ")).copy(send = true)
        listOf(card, row, hq).forEach(registry::offer)
        assertEquals(listOf(card), registry.offersFor(Identity.HOSTILE, "HQ", row.id))
        assertEquals(listOf(row, hq), registry.destinations("HQ"), "in arrival order")
        assertEquals(listOf(row), registry.destinations("Team Member"))
        assertEquals(listOf(row), registry.destinations(null))
    }

    @Test
    fun `feed rows are check rows, never HAND TO entries or Send to rows`() {
        val card = offer(provider = "fi.example.a")
        val send = offer(provider = "fi.example.b").copy(send = true, anyItem = true)
        val check = offer(provider = "fi.example.c", roles = setOf("HQ")).copy(feed = true, anyItem = true, note = "Ops chat")
        val plain = offer(provider = "fi.example.d").copy(feed = true)
        listOf(card, send, check, plain).forEach { assertEquals(Verdict.TAKEN, registry.offer(it)) }
        assertEquals(listOf(card), registry.offersFor(Identity.HOSTILE, "HQ", null), "no HAND TO entry for a feed row")
        assertEquals(listOf(card), registry.offersFor(Identity.HOSTILE, "HQ", check.id), "not even the one used last")
        assertEquals(listOf(send), registry.destinations("HQ"), "no Send to… row for a feed row")
        assertEquals(listOf(check, plain), registry.feedOffers("HQ"), "in arrival order")
        assertEquals(listOf(plain), registry.feedOffers("Team Member"), "the roles hold")
        assertEquals(listOf(plain), registry.feedOffers(null))
        assertEquals(listOf(card, send, check, plain), registry.offers)
    }

    @Test
    fun `a feed row's note changes without a withdraw, its label, label_fi and symbol do not`() {
        val row = offer().copy(feed = true, note = "Ops chat")
        assertEquals(Verdict.TAKEN, registry.offer(row))
        assertEquals(Verdict.TAKEN, registry.offer(row.copy(note = "Recon chat")), "a new note updates in place")
        assertEquals(Verdict.TAKEN, registry.offer(row.copy(note = null)), "and may go")
        assertEquals(Verdict.TAKEN, registry.offer(row.copy(note = "Recon chat")), "and come back")
        assertEquals(listOf(row.copy(note = "Recon chat")), registry.offers)
        listOf(
            row.copy(label = "Impostor"),
            row.copy(labelFi = "Huijari"),
            row.copy(symbol = parseSidc("10061000001219000000")!!),
        ).forEach { assertEquals(Verdict.CLAIMED, registry.offer(it), it.toString()) }
        assertEquals(listOf(row.copy(note = "Recon chat")), registry.offers)
    }

    @Test
    fun `a changed note is a changed offer for the rate limit, a repeat is free`() {
        val row = offer().copy(feed = true, note = "Chat 0")
        assertEquals(Verdict.TAKEN, registry.offer(row))
        repeat(HandoffRegistry.MAX_OFFERS_PER_MINUTE - 1) {
            assertEquals(Verdict.TAKEN, registry.offer(row.copy(note = "Chat ${it + 1}")))
        }
        val last = row.copy(note = "Chat ${HandoffRegistry.MAX_OFFERS_PER_MINUTE - 1}")
        assertEquals(Verdict.TAKEN, registry.offer(last), "a repeat of the held offer costs nothing")
        assertEquals(Verdict.RATE, registry.offer(row.copy(note = "Chat over")), "the eleventh change in a minute")
        assertEquals(Verdict.DROPPED, registry.offer(row.copy(note = "Chat again")), "reported once")
        assertEquals(listOf(last), registry.offers, "the note held is the last one taken")
        assertEquals(Verdict.TAKEN, registry.offer(last), "still free")
        now += 60_000
        assertEquals(Verdict.TAKEN, registry.offer(row.copy(note = "Chat over")))
    }

    @Test
    fun `a feed row counts as a topic`() {
        (1..HandoffRegistry.MAX_TOPICS - 1).forEach { assertEquals(Verdict.TAKEN, registry.offer(offer(topic = "t$it"))) }
        assertEquals(Verdict.TAKEN, registry.offer(offer(topic = "row").copy(feed = true)))
        assertEquals(Verdict.FULL, registry.offer(offer(topic = "t5")), "a fifth topic: the feed row took one")
        assertEquals(Verdict.FULL, registry.offer(offer(topic = "row2").copy(feed = true)), "a feed row is no extra")
        (1..3).forEach {
            assertEquals(Verdict.TAKEN, registry.offer(offer(provider = "fi.example.p$it", topic = "r$it").copy(feed = true)))
        }
        assertEquals(Verdict.TAKEN, registry.offer(offer(provider = "fi.example.p1", topic = "r9").copy(feed = true)))
        assertEquals(8, registry.offers.size)
        assertEquals(Verdict.FULL, registry.offer(offer(provider = "fi.example.p2", topic = "r8").copy(feed = true)), "8 in all")
    }

    @Test
    fun `a call to a feed row names the feed and is a share, also when its offer went before the result`() {
        val row = offer().copy(feed = true, anyItem = true, note = "Ops chat")
        registry.offer(row)
        assertNull(registry.begin("odmain-1", row), "a feed row needs the feed it went to")
        assertNull(registry.begin("odmain-1", row, "a|b"))
        assertNull(registry.begin("odmain-1", row, "x".repeat(65)))
        assertNull(registry.begin("odmain-1", row, ""))
        val call = assertNotNull(registry.begin("odmain-1", row, "RECON"))
        assertEquals(Call(call.id, row.provider, row.topic, "odmain-1", 1, now, KEY, send = true, feed = "RECON"), call)
        assertEquals(row.id, call.offerId)
        result(call, CallState.OPEN)
        registry.withdraw(Withdraw(row.provider))
        assertEquals(call, result(call, CallState.SENT), "sent after sign-out is a share, handing nothing on")
        assertTrue(call.send)
        assertNull(result(call, CallState.SENT), "the call ended")
    }

    @Test
    fun `no feed for a call to any other offer`() {
        val card = offer(provider = "fi.example.a")
        val send = offer(provider = "fi.example.b").copy(send = true, anyItem = true)
        listOf(card, send).forEach(registry::offer)
        assertNull(registry.begin("odmain-1", card, "RECON"), "a HAND TO entry has no feed")
        assertNull(registry.begin("odmain-1", send, "RECON"), "nor a Send to… row")
        assertNull(registry.begin("odmain-1", offer(provider = "fi.example.z").copy(feed = true), "RECON"), "an offer not live")
        assertNotNull(registry.begin("odmain-1", card))
        assertNotNull(registry.begin("odmain-2", send))
    }

    @Test
    fun `a feed row's call waits like another, one in flight per mark`() {
        val row = offer().copy(feed = true, anyItem = true)
        registry.offer(row)
        val first = assertNotNull(registry.begin("odmain-1", row, "RECON"))
        assertNull(registry.begin("odmain-1", row, "RECON"), "a double tap")
        result(first, CallState.REFUSED)
        assertNotNull(registry.begin("odmain-1", row, "OTHER"), "refused frees the mark")
    }

    @Test
    fun `the PING reply lists what ODMain takes`() {
        assertEquals("feed,pick", registry.pingResult("x", "1.0.0")["has"])
    }

    @Test
    fun `a call to a Send to row is a share, also when its offer went before the result`() {
        val card = offer(provider = "fi.example.a")
        val row = offer(provider = "fi.example.b").copy(send = true, anyItem = true)
        listOf(card, row).forEach(registry::offer)
        assertFalse(assertNotNull(registry.begin("odmain-1", card)).send, "HAND TO hands the mark on")
        val share = assertNotNull(registry.begin("odmain-2", row))
        assertTrue(share.send)
        result(share, CallState.OPEN)
        registry.withdraw(Withdraw(row.provider))
        assertEquals(share, result(share, CallState.SENT), "sent after sign-out is still a share")
    }

    @Test
    fun `a WITHDRAW then an OFFER, as at sign-out and sign-in, brings the row back as normal`() {
        val row = offer().copy(send = true, anyItem = true)
        assertEquals(Verdict.TAKEN, registry.offer(row))
        assertEquals(Verdict.TAKEN, registry.withdraw(Withdraw(row.provider)))
        assertEquals(emptyList(), registry.destinations(null))
        assertEquals(emptyList(), registry.offers)
        assertEquals(Verdict.TAKEN, registry.offer(row))
        assertEquals(listOf(row), registry.destinations(null))
        assertEquals(listOf(row), registry.offers, "no changed-offer state")
        assertEquals(0, registry.forged)
    }

    @Test
    fun `one call in flight per mark until open, an end or the timeout`() {
        val a = offer()
        registry.offer(a)
        val first = assertNotNull(registry.begin("odmain-1", a))
        assertEquals(Call("%032x".format(Locale.ROOT, 1), a.provider, a.topic, "odmain-1", 1, now, KEY, send = false), first)
        assertNull(registry.begin("odmain-1", a), "a double tap")
        assertNotNull(registry.begin("odmain-2", a), "another mark")
        result(first, CallState.OPEN)
        val second = assertNotNull(registry.begin("odmain-1", a), "open frees the mark")
        result(second, CallState.REFUSED)
        val third = assertNotNull(registry.begin("odmain-1", a))
        now += HandoffRegistry.OPEN_TIMEOUT_MS
        assertTrue(registry.overdue(third.id))
        assertNotNull(registry.begin("odmain-1", a), "a miss frees the mark: try again")
    }

    @Test
    fun `begins only for a live offer, a valid uid and a fresh call id`() {
        val a = offer()
        assertNull(registry.begin("odmain-1", a), "not offered")
        registry.offer(a)
        assertNull(registry.begin("has space", a))
        nextId = { "not hex" }
        assertNull(registry.begin("odmain-1", a))
        nextId = { "0a".repeat(16) }
        assertNotNull(registry.begin("odmain-1", a))
        assertNull(registry.begin("odmain-2", a), "the id is taken")
    }

    @Test
    fun `results count only for calls issued, once per state`() {
        val a = offer()
        registry.offer(a)
        val call = assertNotNull(registry.begin("odmain-1", a))
        assertNull(registry.result(CallResult("0b".repeat(16), CallState.OPEN, KEY)), "never issued")
        assertTrue(registry.waiting(call.id))
        assertEquals(call, result(call, CallState.OPEN))
        assertFalse(registry.waiting(call.id))
        assertNull(result(call, CallState.OPEN), "open repeats")
        assertEquals(call, result(call, CallState.SENT))
        assertNull(result(call, CallState.SENT), "the call ended")
        assertNull(result(call, CallState.CANCEL))
        assertFalse(registry.waiting(call.id))
        assertFalse(registry.overdue(call.id))
    }

    @Test
    fun `results count only with the call's key, and the rest are forged`() {
        val a = offer()
        registry.offer(a)
        val call = assertNotNull(registry.begin("odmain-1", a))
        assertEquals(KEY, call.key, "the hand-off carries the offer's key")
        assertNull(registry.result(CallResult(call.id, CallState.OPEN, OTHER)), "another key")
        assertNull(registry.result(CallResult(call.id, CallState.SENT, null)), "no key")
        assertEquals(2, registry.forged)
        assertTrue(registry.waiting(call.id), "a forged result changes nothing")
        assertNull(registry.result(CallResult("0b".repeat(16), CallState.OPEN, OTHER)), "never issued: stray, not forged")
        assertEquals(2, registry.forged)
        assertEquals(call, result(call, CallState.OPEN))
        val restarted = a.copy(key = OTHER)
        assertEquals(Verdict.TAKEN, registry.offer(restarted), "a restarted provider's new key updates its offer")
        assertNull(registry.begin("odmain-2", a), "the offer with the old key is gone")
        val next = assertNotNull(registry.begin("odmain-2", restarted))
        assertEquals(OTHER, next.key)
        assertNull(registry.result(CallResult(next.id, CallState.OPEN, KEY)), "the key of the run before")
        assertEquals(next, result(next, CallState.OPEN))
        assertEquals(3, registry.forged)
    }

    @Test
    fun `a call is overdue once, after the timeout`() {
        val a = offer()
        registry.offer(a)
        val call = assertNotNull(registry.begin("odmain-1", a))
        now += HandoffRegistry.SLOW_MS
        assertTrue(registry.waiting(call.id))
        assertFalse(registry.overdue(call.id), "too early")
        now += HandoffRegistry.OPEN_TIMEOUT_MS
        assertTrue(registry.overdue(call.id))
        assertFalse(registry.overdue(call.id), "counted once")
        assertEquals(call, result(call, CallState.OPEN), "a late open counts")
        assertTrue(cleanCount(a), "and clears the count")
    }

    @Test
    fun `three misses in a row drop the provider, and an offer brings it back`() {
        val a = offer()
        val b = offer(topic = "second", label = "Second")
        registry.offer(a)
        registry.offer(b)
        repeat(3) { i ->
            val call = assertNotNull(registry.begin("odmain-$i", a))
            assertEquals(2, registry.offers.size)
            assertTrue(registry.holds(a.provider))
            registry.offer(a) // its reply to DISCOVER does not clear the count
            now += HandoffRegistry.OPEN_TIMEOUT_MS
            assertTrue(registry.overdue(call.id))
        }
        assertEquals(emptyList(), registry.offers)
        assertFalse(registry.holds(a.provider), "so the app sends no DISCOVER that would bring it straight back")
        assertNull(registry.begin("odmain-9", a))
        assertEquals(Verdict.TAKEN, registry.offer(a))
        assertTrue(cleanCount(a))
    }

    @Test
    fun `a dropped provider comes back with a clean count`() {
        val a = offer()
        registry.offer(a)
        repeat(2) {
            val call = assertNotNull(registry.begin("odmain-$it", a))
            now += HandoffRegistry.OPEN_TIMEOUT_MS
            registry.overdue(call.id)
        }
        val x = assertNotNull(registry.begin("odmain-x", a))
        assertNotNull(registry.begin("odmain-y", a))
        now += HandoffRegistry.OPEN_TIMEOUT_MS
        assertTrue(registry.overdue(x.id))
        assertEquals(emptyList(), registry.offers)
        registry.offer(a)
        assertTrue(cleanCount(a), "odmain-y ended with the drop and is not a miss")
        assertNotNull(registry.begin("odmain-z", a))
    }

    @Test
    fun `a drop in the sweep at a tap ends the provider's other overdue calls`() {
        val a = offer()
        registry.offer(a)
        repeat(2) {
            val call = assertNotNull(registry.begin("odmain-$it", a))
            now += HandoffRegistry.OPEN_TIMEOUT_MS
            registry.overdue(call.id)
        }
        assertNotNull(registry.begin("odmain-x", a))
        assertNotNull(registry.begin("odmain-y", a))
        now += HandoffRegistry.OPEN_TIMEOUT_MS
        assertNull(registry.begin("odmain-z", a), "odmain-x is the third miss")
        assertEquals(emptyList(), registry.offers)
        registry.offer(a)
        repeat(2) {
            val call = assertNotNull(registry.begin("odmain-$it", a))
            now += HandoffRegistry.OPEN_TIMEOUT_MS
            registry.overdue(call.id)
        }
        assertEquals(listOf(a), registry.offers, "three fresh misses to drop again")
    }

    @Test
    fun `a call in flight at withdraw ends with its offer`() {
        val a = offer()
        val b = offer(topic = "second", label = "Second")
        registry.offer(a)
        registry.offer(b)
        val toA = assertNotNull(registry.begin("odmain-1", a))
        val toB = assertNotNull(registry.begin("odmain-2", b))
        registry.withdraw(Withdraw(a.provider, a.topic))
        assertFalse(registry.waiting(toA.id))
        assertTrue(registry.orphaned(toA.id), "before open, so the app says it is not available")
        assertTrue(registry.waiting(toB.id), "another topic's call still waits")
        assertFalse(registry.orphaned(toB.id))
        registry.withdraw(Withdraw(a.provider))
        registry.offer(a) // the provider reloaded
        now += HandoffRegistry.OPEN_TIMEOUT_MS
        assertFalse(registry.overdue(toA.id))
        assertFalse(registry.overdue(toB.id))
        assertTrue(cleanCount(a))
        assertNotNull(registry.begin("odmain-1", a), "the mark is free")
    }

    @Test
    fun `only a call that lost its offer before open or an end is orphaned`() {
        val a = offer()
        registry.offer(a)
        val opened = assertNotNull(registry.begin("odmain-1", a))
        result(opened, CallState.OPEN)
        val refused = assertNotNull(registry.begin("odmain-2", a))
        result(refused, CallState.REFUSED)
        val missed = assertNotNull(registry.begin("odmain-3", a))
        now += HandoffRegistry.OPEN_TIMEOUT_MS
        assertTrue(registry.overdue(missed.id))
        assertFalse(registry.orphaned(missed.id), "a miss is not a lost offer")
        registry.withdraw(Withdraw(a.provider))
        assertFalse(registry.orphaned(opened.id), "it opened")
        assertFalse(registry.orphaned(refused.id), "it ended")
        assertFalse(registry.orphaned("0".repeat(32)))
        registry.offer(a)
        repeat(2) {
            val call = assertNotNull(registry.begin("odmain-x$it", a))
            now += HandoffRegistry.OPEN_TIMEOUT_MS
            assertTrue(registry.overdue(call.id))
        }
        val dropped = assertNotNull(registry.begin("odmain-4", a))
        val third = assertNotNull(registry.begin("odmain-5", a))
        now += HandoffRegistry.OPEN_TIMEOUT_MS
        assertTrue(registry.overdue(third.id))
        assertTrue(registry.orphaned(dropped.id), "the third miss took its offer")
    }

    @Test
    fun `a lost timer still counts the miss at the next tap`() {
        val a = offer()
        registry.offer(a)
        assertNotNull(registry.begin("odmain-1", a))
        now += HandoffRegistry.OPEN_TIMEOUT_MS
        assertNotNull(registry.begin("odmain-1", a), "its sweep counts the first call: one miss")
        now += HandoffRegistry.OPEN_TIMEOUT_MS
        assertNotNull(registry.begin("odmain-1", a), "two")
        now += HandoffRegistry.OPEN_TIMEOUT_MS
        assertNull(registry.begin("odmain-1", a), "the third in a row drops the provider")
        assertEquals(emptyList(), registry.offers)
    }

    @Test
    fun `withdrawing clears the count, and old calls are forgotten`() {
        val a = offer()
        registry.offer(a)
        val first = assertNotNull(registry.begin("odmain-0", a))
        now += HandoffRegistry.OPEN_TIMEOUT_MS
        registry.overdue(first.id)
        registry.withdraw(Withdraw(a.provider))
        registry.offer(a)
        assertTrue(cleanCount(a))
        (1..16).forEach { assertNotNull(registry.begin("odmain-$it", a)) }
        assertNull(result(first, CallState.OPEN), "the oldest of 17 calls is gone")
    }
}
