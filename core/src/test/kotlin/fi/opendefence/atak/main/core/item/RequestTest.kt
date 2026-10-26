package fi.opendefence.atak.main.core.item

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Fixtures for the `req` and `ans` kinds of `<__odmain>` in the wire contract, `contract/README.md`. */
class RequestTest {
    private val request = Request("odmain-req-1", Topic("example"), "odmain-enemy-3")

    @Test
    fun `encodes requests and answers to the wire contract`() {
        assertEquals(
            mapOf("v" to "1", "k" to "req", "id" to "odmain-req-1", "r" to "example", "t" to "odmain-enemy-3"),
            OdmainDetail.encode(request),
        )
        assertEquals(
            mapOf("v" to "1", "k" to "ans", "id" to "odmain-req-1", "s" to "acc"),
            OdmainDetail.encode(Answer("odmain-req-1", RequestState.ACCEPTED)),
        )
    }

    @Test
    fun `round-trips requests and every answer state but SENT`() {
        assertEquals(request, OdmainDetail.decodeRequest(OdmainDetail.encode(request)))
        RequestState.entries.filter { it != RequestState.SENT }.forEach {
            val answer = Answer("odmain-req-1", it)
            assertEquals(answer, OdmainDetail.decodeAnswer(OdmainDetail.encode(answer)))
        }
        assertNull(OdmainDetail.decodeAnswer(OdmainDetail.encode(Answer("odmain-req-1", RequestState.SENT))))
    }

    @Test
    fun `a target is any CoT uid, a request id is shorter and plainer`() {
        val uid = "odmain-00000000-0000-4000-8000-000000000001"
        assertEquals(43, uid.length)
        listOf(uid, "ANDROID-0000000000000001", "a:b.c_d-e", "x".repeat(64)).forEach {
            val request = Request("odmain-req-1", Topic("example"), it)
            assertEquals(request, OdmainDetail.decodeRequest(OdmainDetail.encode(request)), it)
        }
        val good = OdmainDetail.encode(request)
        listOf(good + ("id" to "a".repeat(33)), good + ("id" to "a:b"), good + ("t" to "x".repeat(65)), good + ("t" to "a/b"))
            .forEach { assertNull(OdmainDetail.decodeRequest(it), it.toString()) }
        assertTrue(isUid(uid))
        assertFalse(isUid(""))
    }

    @Test
    fun `rejects malformed requests and answers`() {
        val good = OdmainDetail.encode(request)
        listOf(
            good + ("k" to "ans"),
            good - "id",
            good + ("id" to "has space"),
            good + ("id" to "<x>"),
            good + ("id" to "a".repeat(65)),
            good - "r",
            good + ("r" to "Example"),
            good + ("r" to "1st"),
            good + ("r" to "-x"),
            good + ("r" to "a_b"),
            good + ("r" to ""),
            good + ("r" to "a".repeat(17)),
            good - "t",
            good + ("t" to ""),
            good + ("v" to "2"),
        ).forEach { assertNull(OdmainDetail.decodeRequest(it), it.toString()) }
        val answer = OdmainDetail.encode(Answer("odmain-req-1", RequestState.DONE))
        listOf(answer + ("s" to "fired"), answer - "s", answer + ("id" to "bad id"), answer + ("k" to "req"))
            .forEach { assertNull(OdmainDetail.decodeAnswer(it), it.toString()) }
    }

    @Test
    fun `a topic is a short lower-case token`() {
        listOf("example", "a", "logistics-2", "a".repeat(16)).forEach { assertEquals(it, Topic.parse(it)?.token) }
        listOf(null, "", "Logistics", "9a", "a b", "a.b", "a".repeat(17), "ä").forEach { assertNull(Topic.parse(it), it) }
        assertFailsWith<IllegalArgumentException> { Topic("BAD") }
    }

    @Test
    fun `follows the lifecycle`() {
        val sent = SentRequests().apply { sent(request) }
        assertEquals(RequestState.SENT, sent.stateOf(request.id))
        assertTrue(sent.apply(Answer(request.id, RequestState.RECEIVED)))
        assertTrue(sent.apply(Answer(request.id, RequestState.ACCEPTED)))
        assertTrue(sent.apply(Answer(request.id, RequestState.DONE)))
        assertEquals(RequestState.DONE, sent.stateOf(request.id))
    }

    @Test
    fun `drops answers to unknown requests and illegal moves`() {
        val sent = SentRequests().apply { sent(request) }
        assertFalse(sent.apply(Answer("someone-elses", RequestState.ACCEPTED)))
        assertNull(sent.stateOf("someone-elses"))
        assertFalse(sent.apply(Answer(request.id, RequestState.DONE)), "done before accepted")
        assertTrue(sent.apply(Answer(request.id, RequestState.REJECTED)))
        assertFalse(sent.apply(Answer(request.id, RequestState.ACCEPTED)), "rejected is final")
        assertEquals(RequestState.REJECTED, sent.stateOf(request.id))
    }

    @Test
    fun `every move the lifecycle allows`() {
        val allowed =
            RequestState.entries.flatMap { from -> RequestState.entries.filter(from::canMoveTo).map { from to it } }.toSet()
        val expected =
            setOf(
                RequestState.SENT to RequestState.RECEIVED,
                RequestState.SENT to RequestState.ACCEPTED,
                RequestState.SENT to RequestState.REJECTED,
                RequestState.RECEIVED to RequestState.ACCEPTED,
                RequestState.RECEIVED to RequestState.REJECTED,
                RequestState.ACCEPTED to RequestState.DONE,
            )
        assertEquals(expected, allowed)
    }
}
