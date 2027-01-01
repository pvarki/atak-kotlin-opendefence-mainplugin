package fi.opendefence.atak.main.core.handoff

import fi.opendefence.atak.main.core.item.Request
import fi.opendefence.atak.main.core.item.RequestState
import fi.opendefence.atak.main.core.item.Topic
import fi.opendefence.atak.main.core.send.FireRequest
import fi.opendefence.atak.main.core.send.FireTarget
import fi.opendefence.atak.main.core.symbol.Identity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val KEY = "6b".repeat(16)
private val OTHER = "7c".repeat(16)
private val NONCE = "5a".repeat(16)
private val CALL = "0a".repeat(16)
private val CALL2 = "0b".repeat(16)
private const val DRONES = "fi.example.atak.drones"
private const val GUNS = "fi.example.atak.guns"

class FiresRegistryTest {
    private var now = 1_000L
    private val registry = FiresRegistry({ now }, NONCE)

    private val drones = FiresOffer(DRONES, "Drones", accepts = setOf(Identity.HOSTILE, Identity.UNKNOWN), key = KEY)
    private val guns = FiresOffer(GUNS, "Guns", labelFi = "Tuli", accepts = setOf(Identity.HOSTILE), areas = true, key = KEY)

    private fun request(
        id: String = "r1",
        to: String = DRONES,
    ) = Request(id, Topic("fires"), "odmain-enemy-3", to, listOf("recon"), 1_792_490_400L)

    private fun status(
        state: RequestState,
        provider: String = DRONES,
        id: String = "r1",
    ) = FiresStatus(provider, id, state, "Line")

    private fun offered(vararg offers: FiresOffer) = offers.forEach { assertEquals(Verdict.TAKEN, registry.offer(it, NONCE)) }

    @Test
    fun `takes plugins in the order they first offered, a repeat free, and withdraws one`() {
        offered(guns, drones)
        assertEquals(Verdict.TAKEN, registry.offer(drones, NONCE), "a repeat")
        assertEquals(listOf(guns, drones), registry.providers)
        val restarted = guns.copy(key = OTHER, accepts = setOf(Identity.HOSTILE, Identity.FRIEND))
        assertEquals(Verdict.TAKEN, registry.offer(restarted, NONCE), "its identities and key update in place")
        assertEquals(listOf(restarted, drones), registry.providers, "and keep its place")
        assertEquals(Verdict.TAKEN, registry.offer(guns, NONCE))
        assertEquals(Verdict.TAKEN, registry.withdraw(Withdraw(DRONES), NONCE))
        assertEquals(listOf(guns), registry.providers)
        assertEquals(Verdict.TAKEN, registry.withdraw(Withdraw(DRONES), NONCE), "withdrawing one not held is free")
    }

    @Test
    fun `lists the plugins that take an item, in the order they first offered`() {
        val air = FiresOffer("fi.example.atak.air", "Air", accepts = setOf(Identity.HOSTILE), key = KEY)
        offered(guns, air, drones)
        assertEquals(listOf(guns, air, drones), registry.takers(FireTarget.MARK, Identity.HOSTILE))
        assertEquals(listOf(drones), registry.takers(FireTarget.MARK, Identity.UNKNOWN))
        assertEquals(emptyList(), registry.takers(FireTarget.MARK, Identity.FRIEND), "no plugin takes a friendly mark")
        assertEquals(emptyList(), registry.takers(FireTarget.MARK, null), "a mark with no identity")
        assertEquals(listOf(guns), registry.takers(FireTarget.AREA, null), "an area only with areas")
        assertEquals(listOf(guns), registry.takers(FireTarget.AREA, Identity.HOSTILE))
        assertEquals(emptyList(), registry.takers(FireTarget.AREA, Identity.UNKNOWN), "an identity its ids do not take")
        registry.withdraw(Withdraw(GUNS), NONCE)
        assertEquals(listOf(air, drones), registry.takers(FireTarget.MARK, Identity.HOSTILE))
        assertEquals(emptyList(), registry.takers(FireTarget.AREA, null))
    }

    @Test
    fun `offers, withdrawals and statuses without this start's nonce are forged, before any limit`() {
        assertEquals(Verdict.FORGED, registry.offer(drones, null))
        assertEquals(Verdict.FORGED, registry.offer(drones, OTHER))
        (1..FiresRegistry.MAX_OFFERS_PER_MINUTE + 5).forEach {
            assertEquals(Verdict.FORGED, registry.offer(drones.copy(provider = "fi.example.p$it"), OTHER))
        }
        assertEquals(emptyList(), registry.providers)
        offered(drones)
        assertEquals(Verdict.FORGED, registry.withdraw(Withdraw(DRONES), null))
        assertEquals(listOf(drones), registry.providers, "a forged WITHDRAW removes nothing")
        registry.hold(request(), 1_000L, mine = true, now = now)
        assertEquals(Verdict.FORGED, registry.status(status(RequestState.RECEIVED), OTHER))
        assertEquals(RequestState.SENT, registry.held("r1")?.state, "a forged status moves nothing")
        assertTrue(registry.forged(null) && registry.forged(OTHER) && !registry.forged(NONCE))
        assertFailsWith<IllegalArgumentException> { FiresRegistry({ now }, "x") }
    }

    @Test
    fun `holds at most 4 plugins`() {
        (1..4).forEach { offered(drones.copy(provider = "fi.example.atak.p$it")) }
        assertEquals(Verdict.FULL, registry.offer(drones, NONCE))
        assertEquals(4, registry.providers.size)
        assertEquals(
            Verdict.TAKEN,
            registry.offer(drones.copy(provider = "fi.example.atak.p1", key = OTHER), NONCE),
            "one held may still update",
        )
        registry.withdraw(Withdraw("fi.example.atak.p1"), NONCE)
        assertEquals(Verdict.TAKEN, registry.offer(drones, NONCE), "room again")
    }

    @Test
    fun `an offer that changes a held plugin's label is refused until it withdraws`() {
        offered(drones)
        assertEquals(Verdict.CLAIMED, registry.offer(drones.copy(label = "Mine"), NONCE))
        assertEquals(Verdict.CLAIMED, registry.offer(drones.copy(labelFi = "Lennokit"), NONCE))
        assertEquals(listOf(drones), registry.providers)
        val restarted = drones.copy(key = OTHER)
        assertEquals(Verdict.TAKEN, registry.offer(restarted, NONCE), "a new key after a restart updates in place")
        assertEquals(listOf(restarted), registry.providers)
        registry.withdraw(Withdraw(DRONES), NONCE)
        assertEquals(Verdict.TAKEN, registry.offer(drones.copy(label = "Mine"), NONCE))
    }

    @Test
    fun `at most 10 offers a minute from one plugin, the first over reported once`() {
        val flood = (1..FiresRegistry.MAX_OFFERS_PER_MINUTE).map { drones.copy(key = "%032x".format(it)) }
        flood.forEach { assertEquals(Verdict.TAKEN, registry.offer(it, NONCE)) }
        assertEquals(Verdict.RATE, registry.offer(drones, NONCE))
        assertEquals(Verdict.DROPPED, registry.offer(drones, NONCE))
        assertEquals(Verdict.TAKEN, registry.offer(flood.last(), NONCE), "a repeat of the held offer is free")
        now += 60_000
        assertEquals(Verdict.TAKEN, registry.offer(drones, NONCE))
    }

    @Test
    fun `a version ODMain does not speak is reported once, then dropped`() {
        val future = drones.copy(version = 2)
        assertEquals(Verdict.VERSION, registry.offer(future, NONCE))
        assertEquals(Verdict.DROPPED, registry.offer(future, NONCE))
        assertEquals(emptyList(), registry.providers)
    }

    @Test
    fun `holds a request once, and the 50 newest`() {
        assertTrue(registry.hold(request("a"), 1_000L, mine = false, now = now))
        assertFalse(registry.hold(request("a"), 1_000L, mine = true, now = now), "known")
        assertFalse(registry.held("a")!!.mine, "the first holding stays")
        assertNull(registry.held("b"))
        (1..FiresRegistry.MAX_HELD).forEach { assertTrue(registry.hold(request("r$it"), 1_000L, mine = true, now = now)) }
        assertNull(registry.held("a"), "the oldest dropped")
        assertTrue(registry.held("r1") != null && registry.held("r50") != null)
        now += 24 * 60 * 60 * 1_000L
        registry.hold(request("late"), now, mine = true, now = now)
        assertNull(registry.held("r1"), "kept up to a day after its asking")
        assertTrue(registry.held("late") != null)
    }

    private fun fill(
        count: Int,
        to: String = DRONES,
        prefix: String = "r",
        asked: Long = 1_000L,
    ) = (1..count).forEach { registry.hold(request("$prefix$it", to), asked, mine = false, now = now) }

    @Test
    fun `a full registry drops the ended before an open request`() {
        offered(drones)
        fill(FiresRegistry.MAX_HELD)
        registry.status(status(RequestState.REJECTED, id = "r30"), NONCE)
        registry.status(status(RequestState.RECEIVED, id = "r40"), NONCE)
        now += 1_000
        registry.status(status(RequestState.ACCEPTED, id = "r40"), NONCE)
        now += 1_000
        registry.status(status(RequestState.DONE, id = "r40"), NONCE)
        assertTrue(registry.hold(request("n1"), now, mine = false, now = now))
        assertNull(registry.held("r30"), "declined went first, though r1 is older")
        assertTrue(registry.held("r1") != null && registry.held("r40") != null)
        assertTrue(registry.hold(request("n2"), now, mine = false, now = now))
        assertNull(registry.held("r40"), "then the done one")
        assertTrue(registry.hold(request("n3"), now, mine = false, now = now))
        assertNull(registry.held("r1"), "with none ended, the oldest")
        assertEquals(FiresRegistry.MAX_HELD, (listOf("n1", "n2", "n3") + (2..50).map { "r$it" }).count { registry.held(it) != null })
    }

    @Test
    fun `a full registry drops the lapsed before an open request, unless a plugin accepted it`() {
        offered(drones)
        val lapse = FireRequest.LAPSE_S * 1_000L
        fill(10, prefix = "old")
        fill(40, asked = lapse)
        registry.status(status(RequestState.RECEIVED, id = "old2"), NONCE)
        now += 1_000
        registry.status(status(RequestState.ACCEPTED, id = "old2"), NONCE)
        now = lapse + 5_000
        assertTrue(registry.hold(request("n1"), now, mine = false, now = now))
        assertNull(registry.held("old1"), "the oldest lapsed went")
        assertTrue(registry.hold(request("n2"), now, mine = false, now = now))
        assertTrue(registry.held("old2") != null, "an accepted request does not lapse")
        assertNull(registry.held("old3"))
        assertTrue(registry.held("r1") != null && registry.held("old10") != null)
    }

    @Test
    fun `a full registry then drops the requests no plugin offered here takes, then the oldest`() {
        offered(drones)
        fill(25)
        fill(25, to = GUNS, prefix = "g")
        assertTrue(registry.hold(request("n1"), 1_000L, mine = false, now = now))
        assertNull(registry.held("g1"), "a request for a plugin not offered here goes before r1, which is older")
        assertTrue(registry.held("r1") != null && registry.held("g2") != null)
        offered(guns)
        assertTrue(registry.hold(request("n2", GUNS), 1_000L, mine = false, now = now))
        assertNull(registry.held("r1"), "every request names a plugin offered here now: the oldest")
        assertTrue(registry.held("g2") != null && registry.held("n2") != null)
    }

    @Test
    fun `a new request nobody here takes is not held when the registry is full of open ones`() {
        offered(drones)
        fill(FiresRegistry.MAX_HELD)
        assertFalse(registry.hold(request("stray", GUNS), 1_000L, mine = false, now = now), "dropped as it came")
        assertNull(registry.held("stray"))
        assertTrue((1..FiresRegistry.MAX_HELD).all { registry.held("r$it") != null })
    }

    @Test
    fun `a plugin that offers anew gets the requests held, not lapsed, that name it, oldest first`() {
        offered(drones, guns)
        registry.hold(request("new"), 5_000L, mine = true, now = now)
        registry.hold(request("old"), 2_000L, mine = false, now = now)
        registry.hold(request("guns", GUNS), 3_000L, mine = false, now = now)
        registry.hold(request("lapsed"), 0L, mine = false, now = now)
        val late = FireRequest.LAPSE_S * 1_000L
        assertEquals(listOf("lapsed", "old", "new"), registry.pending(drones, now).map { it.request.id })
        assertEquals(listOf("old", "new"), registry.pending(drones, late + 1_500L).map { it.request.id }, "an untaken request lapses")
        assertEquals(listOf("guns"), registry.pending(guns, now).map { it.request.id }, "only the plugin a request names is handed it")
        registry.status(status(RequestState.RECEIVED, id = "old"), NONCE)
        now += 1_000
        registry.status(status(RequestState.ACCEPTED, id = "old"), NONCE)
        assertTrue("old" in registry.pending(drones, late + 10_000L).map { it.request.id }, "an accepted request does not lapse")
        now += 1_000
        registry.status(status(RequestState.DONE, id = "old"), NONCE)
        assertFalse("old" in registry.pending(drones, now).map { it.request.id }, "a done request is not sent again")
        registry.status(status(RequestState.REJECTED, id = "new"), NONCE)
        assertFalse("new" in registry.pending(drones, now).map { it.request.id }, "a declined request is not sent again")
    }

    @Test
    fun `a request that something else took is not lapsed for a plugin that offers anew`() {
        offered(drones)
        registry.hold(request("elsewhere"), 2_000L, mine = true, now = now)
        registry.hold(request("untaken"), 3_000L, mine = true, now = now)
        val late = FireRequest.LAPSE_S * 1_000L + 10_000L
        assertEquals(emptyList(), registry.pending(drones, late).map { it.request.id })
        val accepted: (String) -> RequestState? = { if (it == "elsewhere") RequestState.ACCEPTED else null }
        assertEquals(listOf("elsewhere"), registry.pending(drones, late, accepted).map { it.request.id })
        val ended: (String) -> RequestState? = { if (it == "elsewhere") RequestState.REJECTED else RequestState.DONE }
        assertEquals(emptyList(), registry.pending(drones, now, ended).map { it.request.id }, "ended elsewhere, not sent again")
    }

    @Test
    fun `a status moves a request on only through the legal states`() {
        offered(drones)
        registry.hold(request(), 1_000L, mine = true, now = now)
        val steps =
            listOf(
                RequestState.RECEIVED to Verdict.TAKEN,
                RequestState.RECEIVED to Verdict.TAKEN,
                RequestState.DONE to Verdict.ILLEGAL,
                RequestState.ACCEPTED to Verdict.TAKEN,
                RequestState.ACCEPTED to Verdict.TAKEN,
                RequestState.RECEIVED to Verdict.TAKEN,
                RequestState.DONE to Verdict.ILLEGAL,
                RequestState.ACCEPTED to Verdict.TAKEN,
                RequestState.REJECTED to Verdict.ILLEGAL,
                RequestState.DONE to Verdict.TAKEN,
                RequestState.DONE to Verdict.ILLEGAL,
                RequestState.ACCEPTED to Verdict.ILLEGAL,
            )
        steps.forEach { (state, verdict) ->
            now += 1_000
            assertEquals(verdict, registry.status(status(state), NONCE), "$state")
        }
        assertEquals(RequestState.DONE, registry.held("r1")?.state)
    }

    @Test
    fun `rcv may be skipped, rej ends it`() {
        offered(drones)
        registry.hold(request("a"), 1_000L, mine = true, now = now)
        registry.hold(request("b"), 1_000L, mine = true, now = now)
        assertEquals(Verdict.TAKEN, registry.status(status(RequestState.ACCEPTED, id = "a"), NONCE))
        assertEquals(Verdict.TAKEN, registry.status(status(RequestState.REJECTED, id = "b"), NONCE))
        now += 1_000
        assertEquals(Verdict.ILLEGAL, registry.status(status(RequestState.ACCEPTED, id = "b"), NONCE))
        assertEquals(Verdict.ILLEGAL, registry.status(status(RequestState.DONE, id = "b"), NONCE))
    }

    @Test
    fun `a status of a plugin not live or for a request not held is absent`() {
        offered(drones)
        registry.hold(request(), 1_000L, mine = true, now = now)
        assertEquals(Verdict.ABSENT, registry.status(status(RequestState.RECEIVED, provider = GUNS), NONCE), "not offered")
        offered(guns)
        assertEquals(Verdict.ABSENT, registry.status(status(RequestState.RECEIVED, provider = GUNS), NONCE), "a request that names another")
        assertEquals(RequestState.SENT, registry.held("r1")?.state)
        assertEquals(Verdict.ABSENT, registry.status(status(RequestState.RECEIVED, id = "nope"), NONCE), "not held")
        registry.withdraw(Withdraw(DRONES), NONCE)
        assertEquals(Verdict.ABSENT, registry.status(status(RequestState.RECEIVED), NONCE), "withdrawn")
        assertEquals(RequestState.SENT, registry.held("r1")?.state)
    }

    @Test
    fun `at most one status a second for one request, each request on its own`() {
        offered(drones)
        registry.hold(request("a"), 1_000L, mine = true, now = now)
        registry.hold(request("b"), 1_000L, mine = true, now = now)
        assertEquals(Verdict.TAKEN, registry.status(status(RequestState.RECEIVED, id = "a"), NONCE))
        assertEquals(Verdict.RATE, registry.status(status(RequestState.ACCEPTED, id = "a"), NONCE))
        assertEquals(Verdict.TAKEN, registry.status(status(RequestState.RECEIVED, id = "b"), NONCE))
        now += FiresRegistry.STATUS_GAP_MS - 1
        assertEquals(Verdict.RATE, registry.status(status(RequestState.ACCEPTED, id = "a"), NONCE))
        now += 1
        assertEquals(Verdict.TAKEN, registry.status(status(RequestState.ACCEPTED, id = "a"), NONCE))
        assertEquals(RequestState.ACCEPTED, registry.held("a")?.state)
    }

    @Test
    fun `an illegal status uses up no rate`() {
        offered(drones)
        registry.hold(request(), 1_000L, mine = true, now = now)
        assertEquals(Verdict.ILLEGAL, registry.status(status(RequestState.DONE), NONCE))
        assertEquals(Verdict.TAKEN, registry.status(status(RequestState.RECEIVED), NONCE))
    }

    @Test
    fun `a check changes nothing until the status is committed`() {
        offered(drones)
        registry.hold(request(), 1_000L, mine = true, now = now)
        val received = status(RequestState.RECEIVED)
        assertEquals(Verdict.TAKEN, registry.check(received, NONCE))
        assertEquals(Verdict.TAKEN, registry.check(received, NONCE), "a status that went nowhere can be sent again")
        assertEquals(RequestState.SENT, registry.held("r1")?.state)
        registry.commit(received)
        assertEquals(RequestState.RECEIVED, registry.held("r1")?.state)
        assertEquals(Verdict.RATE, registry.check(status(RequestState.ACCEPTED), NONCE))
        registry.commit(status(RequestState.DONE, id = "nope"))
        assertEquals(RequestState.RECEIVED, registry.held("r1")?.state, "a request not held moves nothing")
    }

    @Test
    fun `a form call is answered once, by the call and the key it carried`() {
        offered(drones, guns)
        val call = registry.beginForm(DRONES, CALL)
        assertEquals(FiresFormCall(CALL, DRONES, KEY, 1_000L), call)
        assertEquals(call, registry.formCall(CALL))
        val result = FiresFormResult(CALL, KEY, FiresForm())
        assertEquals(Verdict.FORGED, registry.formResult(result.copy(key = OTHER)), "another key")
        assertEquals(Verdict.FORGED, registry.formResult(result.copy(key = null)), "no key")
        assertEquals(call, registry.formCall(CALL), "a forged result leaves the call open")
        assertEquals(Verdict.ABSENT, registry.formResult(result.copy(call = CALL2)), "a call never issued")
        now += FiresRegistry.FORM_MS
        assertEquals(Verdict.TAKEN, registry.formResult(result), "within 500 ms")
        assertNull(registry.formCall(CALL))
        assertEquals(Verdict.ABSENT, registry.formResult(result), "once")
    }

    @Test
    fun `a form result after 500 ms is dropped, and a later call ends the earlier one`() {
        offered(drones)
        registry.beginForm(DRONES, CALL)
        now += FiresRegistry.FORM_MS + 1
        val late = FiresFormResult(CALL, KEY, FiresForm())
        assertEquals(Verdict.DROPPED, registry.formResult(late))
        assertNull(registry.formCall(CALL), "a late result ends the call")
        registry.beginForm(DRONES, CALL)
        registry.beginForm(DRONES, CALL2)
        assertNull(registry.formCall(CALL), "one call in flight for a plugin")
        assertEquals(Verdict.ABSENT, registry.formResult(late), "an answer to an older call is ignored")
        assertEquals(Verdict.TAKEN, registry.formResult(late.copy(call = CALL2)))
    }

    @Test
    fun `a form call is only for a live plugin and a token, and ends with the plugin's withdrawal or new key`() {
        assertNull(registry.beginForm(DRONES, CALL), "not offered")
        offered(drones, guns)
        assertNull(registry.beginForm(DRONES, "not a token"))
        assertNull(registry.formCall("not a token"))
        registry.beginForm(DRONES, CALL)
        registry.beginForm(GUNS, CALL2)
        registry.withdraw(Withdraw(DRONES), NONCE)
        assertNull(registry.formCall(CALL), "withdrawn")
        assertNull(registry.beginForm(DRONES, CALL), "and no longer live")
        assertEquals(Verdict.TAKEN, registry.offer(guns.copy(key = OTHER), NONCE))
        assertNull(registry.formCall(CALL2), "a plugin that restarted never saw it")
        assertEquals(OTHER, registry.beginForm(GUNS, CALL2)?.key, "the next call carries the new key")
    }

    @Test
    fun `an offer with the same key and label but other ids or areas is taken in place and leaves the form call answerable`() {
        offered(guns, drones)
        registry.beginForm(GUNS, CALL)
        val wider = guns.copy(accepts = setOf(Identity.HOSTILE, Identity.FRIEND), areas = false)
        assertEquals(Verdict.TAKEN, registry.offer(wider, NONCE), "other ids and no areas")
        assertEquals(listOf(wider, drones), registry.providers, "in place, keeping its order")
        assertEquals(CALL, registry.formCall(CALL)?.id, "the call is still open")
        assertEquals(Verdict.TAKEN, registry.offer(wider.copy(accepts = setOf(Identity.UNKNOWN), areas = true), NONCE), "and again")
        assertEquals(Verdict.TAKEN, registry.formResult(FiresFormResult(CALL, KEY, FiresForm())), "the plugin's answer is taken")
        assertNull(registry.formCall(CALL))
    }

    @Test
    fun `a new key or a withdrawal ends the form call an offer with other ids left open`() {
        offered(guns)
        registry.beginForm(GUNS, CALL)
        assertEquals(Verdict.TAKEN, registry.offer(guns.copy(areas = false), NONCE))
        assertEquals(CALL, registry.formCall(CALL)?.id)
        assertEquals(Verdict.TAKEN, registry.offer(guns.copy(areas = false, key = OTHER), NONCE), "a new key")
        assertNull(registry.formCall(CALL), "ends the call")
        assertEquals(Verdict.ABSENT, registry.formResult(FiresFormResult(CALL, KEY, FiresForm())))
        registry.beginForm(GUNS, CALL2)
        assertEquals(Verdict.TAKEN, registry.withdraw(Withdraw(GUNS), NONCE))
        assertNull(registry.formCall(CALL2), "a withdrawal ends it too")
        assertEquals(Verdict.ABSENT, registry.formResult(FiresFormResult(CALL2, OTHER, FiresForm())))
    }

    @Test
    fun `a request lapses only while no plugin took it`() {
        val held = FiresHeld(request(), asked = 0L, mine = true)
        val end = FireRequest.LAPSE_S * 1_000L
        assertFalse(held.lapsed(end - 1))
        assertTrue(held.lapsed(end))
        assertTrue(held.copy(state = RequestState.RECEIVED).lapsed(end))
        assertFalse(held.copy(state = RequestState.ACCEPTED).lapsed(end))
        assertFalse(held.copy(state = RequestState.REJECTED).lapsed(end))
        assertFalse(held.copy(state = RequestState.DONE).lapsed(end))
    }
}
