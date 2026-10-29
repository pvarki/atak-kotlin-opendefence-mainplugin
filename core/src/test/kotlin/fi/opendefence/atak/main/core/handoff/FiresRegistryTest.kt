package fi.opendefence.atak.main.core.handoff

import fi.opendefence.atak.main.core.item.Effect
import fi.opendefence.atak.main.core.item.Priority
import fi.opendefence.atak.main.core.item.Request
import fi.opendefence.atak.main.core.item.RequestState
import fi.opendefence.atak.main.core.item.Topic
import fi.opendefence.atak.main.core.send.FireRequest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val KEY = "6b".repeat(16)
private val OTHER = "7c".repeat(16)
private val NONCE = "5a".repeat(16)
private const val DRONES = "fi.example.atak.drones"
private const val GUNS = "fi.example.atak.guns"

class FiresRegistryTest {
    private var now = 1_000L
    private val registry = FiresRegistry({ now }, NONCE)

    private val drones = FiresOffer(DRONES, "Drones", setOf(Effect.UAS), key = KEY)
    private val guns = FiresOffer(GUNS, "Guns", setOf(Effect.IND), key = KEY)

    private fun request(
        id: String = "r1",
        effect: Effect = Effect.ANY,
    ) = Request(id, Topic("fires"), "odmain-enemy-3", Priority.NORMAL, effect, 1_792_490_400L)

    private fun status(
        state: RequestState,
        provider: String = DRONES,
        id: String = "r1",
    ) = FiresStatus(provider, id, state, "Line")

    private fun offered(vararg offers: FiresOffer) = offers.forEach { assertEquals(Verdict.TAKEN, registry.offer(it, NONCE)) }

    @Test
    fun `takes plugins ordered by provider id, a repeat free, and withdraws one`() {
        offered(guns, drones)
        assertEquals(Verdict.TAKEN, registry.offer(drones, NONCE), "a repeat")
        assertEquals(listOf(drones, guns), registry.providers)
        assertEquals(Verdict.TAKEN, registry.withdraw(Withdraw(DRONES), NONCE))
        assertEquals(listOf(guns), registry.providers)
        assertEquals(Verdict.TAKEN, registry.withdraw(Withdraw(DRONES), NONCE), "withdrawing one not held is free")
    }

    @Test
    fun `any goes to every plugin, an effect only to those that serve it`() {
        val both = FiresOffer("fi.example.atak.both", "Both", setOf(Effect.UAS, Effect.IND), key = KEY)
        offered(guns, both, drones)
        assertEquals(listOf(both, drones, guns), registry.providersFor(Effect.ANY))
        assertEquals(listOf(both, drones), registry.providersFor(Effect.UAS))
        assertEquals(listOf(both, guns), registry.providersFor(Effect.IND))
    }

    @Test
    fun `offers, withdrawals, asks and statuses without this start's nonce are forged, before any limit`() {
        assertEquals(Verdict.FORGED, registry.offer(drones, null))
        assertEquals(Verdict.FORGED, registry.offer(drones, OTHER))
        (1..FiresRegistry.MAX_OFFERS_PER_MINUTE + 5).forEach {
            assertEquals(Verdict.FORGED, registry.offer(drones.copy(provider = "fi.example.p$it"), OTHER))
        }
        assertEquals(emptyList(), registry.providers)
        offered(drones)
        assertEquals(Verdict.FORGED, registry.withdraw(Withdraw(DRONES), null))
        assertEquals(listOf(drones), registry.providers, "a forged WITHDRAW removes nothing")
        assertEquals(Verdict.FORGED, registry.ask(DRONES, OTHER))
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
    fun `an offer that changes a held plugin's label or effects is refused until it withdraws`() {
        offered(drones)
        assertEquals(Verdict.CLAIMED, registry.offer(drones.copy(label = "Mine"), NONCE))
        assertEquals(Verdict.CLAIMED, registry.offer(drones.copy(effects = setOf(Effect.UAS, Effect.IND)), NONCE))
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
    fun `at most 10 asks a minute from one plugin`() {
        repeat(FiresRegistry.MAX_ASKS_PER_MINUTE) { assertEquals(Verdict.TAKEN, registry.ask(DRONES, NONCE)) }
        assertEquals(Verdict.RATE, registry.ask(DRONES, NONCE))
        assertEquals(Verdict.DROPPED, registry.ask(DRONES, NONCE))
        assertEquals(Verdict.TAKEN, registry.ask(GUNS, NONCE), "another plugin has its own")
        now += 60_000
        assertEquals(Verdict.TAKEN, registry.ask(DRONES, NONCE))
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

    @Test
    fun `a plugin that offers anew gets the requests held, not lapsed, that it takes, oldest first`() {
        offered(drones)
        registry.hold(request("new", Effect.ANY), 5_000L, mine = true, now = now)
        registry.hold(request("old", Effect.UAS), 2_000L, mine = false, now = now)
        registry.hold(request("guns", Effect.IND), 3_000L, mine = false, now = now)
        registry.hold(request("lapsed", Effect.ANY), 0L, mine = false, now = now)
        val late = FireRequest.LAPSE_S * 1_000L
        assertEquals(listOf("lapsed", "old", "new"), registry.pending(drones, now).map { it.request.id })
        assertEquals(listOf("old", "new"), registry.pending(drones, late + 1_500L).map { it.request.id }, "an untaken request lapses")
        assertEquals(listOf("lapsed", "guns", "new"), registry.pending(guns, now).map { it.request.id })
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
        registry.hold(request("elsewhere", Effect.UAS), 2_000L, mine = true, now = now)
        registry.hold(request("untaken", Effect.UAS), 3_000L, mine = true, now = now)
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
                RequestState.RECEIVED to Verdict.ILLEGAL,
                RequestState.DONE to Verdict.ILLEGAL,
                RequestState.ACCEPTED to Verdict.TAKEN,
                RequestState.ACCEPTED to Verdict.TAKEN,
                RequestState.RECEIVED to Verdict.ILLEGAL,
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
