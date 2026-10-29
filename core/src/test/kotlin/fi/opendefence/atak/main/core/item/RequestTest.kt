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

    // A copy's CoT time, 2026-10-20T10:00:00Z, which the asking time `ts` is read against.
    private val time = 1_792_490_400_000L
    private val asked = Request("odmain-req-1", Topic("fires"), "odmain-enemy-3", Priority.HIGH, Effect.UAS, 1_792_490_400L)

    @Test
    fun `encodes requests and answers to the wire contract`() {
        assertEquals(
            mapOf(
                "v" to "1",
                "k" to "req",
                "id" to "odmain-req-1",
                "r" to "example",
                "t" to "odmain-enemy-3",
                "p" to "normal",
                "e" to "any",
            ),
            OdmainDetail.encode(request),
        )
        assertEquals(
            mapOf(
                "v" to "1",
                "k" to "req",
                "id" to "odmain-req-1",
                "r" to "fires",
                "t" to "odmain-enemy-3",
                "p" to "high",
                "e" to "uas",
                "ts" to "1792490400",
            ),
            OdmainDetail.encode(asked),
        )
        assertEquals(
            mapOf("v" to "1", "k" to "ans", "id" to "odmain-req-1", "s" to "acc"),
            OdmainDetail.encode(Answer("odmain-req-1", RequestState.ACCEPTED)),
        )
    }

    @Test
    fun `round-trips requests and every answer state but SENT`() {
        assertEquals(request, OdmainDetail.decodeRequest(OdmainDetail.encode(request)))
        assertEquals(asked, OdmainDetail.decodeRequest(OdmainDetail.encode(asked), time))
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
    fun `every priority and effect round-trips`() {
        Priority.entries.forEach { priority ->
            Effect.entries.forEach { effect ->
                val one = asked.copy(priority = priority, effect = effect)
                assertEquals(one, OdmainDetail.decodeRequest(OdmainDetail.encode(one), time), "$priority $effect")
            }
        }
        assertEquals(listOf("high", "normal", "low"), Priority.entries.map { OdmainDetail.encode(request.copy(priority = it))["p"] })
        assertEquals(listOf("any", "uas", "ind"), Effect.entries.map { OdmainDetail.encode(request.copy(effect = it))["e"] })
    }

    @Test
    fun `p and e absent read as normal and any`() {
        val bare = OdmainDetail.encode(asked) - "p" - "e"
        assertEquals(asked.copy(priority = Priority.NORMAL, effect = Effect.ANY), OdmainDetail.decodeRequest(bare, time))
    }

    @Test
    fun `a word p or e does not know drops the whole detail`() {
        val good = OdmainDetail.encode(asked)
        listOf("HIGH", "urgent", "", " high", "high ", "1", "normal,low").forEach {
            assertNull(OdmainDetail.decodeRequest(good + ("p" to it), time), "p $it")
        }
        listOf("ANY", "drone", "", "uas ", "fires", "ind,uas").forEach {
            assertNull(OdmainDetail.decodeRequest(good + ("e" to it), time), "e $it")
        }
    }

    @Test
    fun `ts is read as t is, against the copy's time`() {
        val good = OdmainDetail.encode(asked)
        listOf("1792490400", "1789898400", "1792490460", "01792490400").forEach {
            assertEquals(it.toLong(), OdmainDetail.decodeRequest(good + ("ts" to it), time)?.asked, it)
        }
        assertEquals(asked.copy(asked = null), OdmainDetail.decodeRequest(good - "ts", time))
    }

    @Test
    fun `ts outside the window is dropped alone, never the request`() {
        val good = OdmainDetail.encode(asked)
        val bad =
            listOf("", "1789898399", "1792490461", "1792490400000", "-1792490400", "+1", " 1", "1.5", "0x1", "١٧٩٢٤٩٠٤٠٠", "9".repeat(13))
        bad.forEach { assertEquals(asked.copy(asked = null), OdmainDetail.decodeRequest(good + ("ts" to it), time), it) }
        assertEquals(asked.copy(asked = null), OdmainDetail.decodeRequest(good, null), "no CoT time to read it against")
        assertFailsWith<IllegalArgumentException> { asked.copy(asked = -1) }
    }

    @Test
    fun `a request or an answer is told apart`() {
        assertTrue(OdmainDetail.isRequest(OdmainDetail.encode(asked)))
        assertFalse(OdmainDetail.isAnswer(OdmainDetail.encode(asked)))
        assertTrue(OdmainDetail.isAnswer(mapOf("v" to "1", "k" to "ans", "id" to "a")))
        assertFalse(OdmainDetail.isRequest(mapOf("v" to "1", "k" to "ans", "id" to "a")))
        listOf(mapOf("k" to "REQ"), mapOf("v" to "1"), emptyMap()).forEach {
            assertFalse(OdmainDetail.isRequest(it) || OdmainDetail.isAnswer(it), "$it")
        }
    }

    @Test
    fun `a request has at most 16 attributes of 64 characters`() {
        val good = OdmainDetail.encode(asked)
        assertNull(OdmainDetail.decodeRequest(good + (1..9).associate { "extra$it" to "x" }, time))
        assertEquals(asked, OdmainDetail.decodeRequest(good + ("future" to "x"), time), "unknown keys are ignored")
        assertNull(OdmainDetail.decodeRequest(good + ("x" to "y".repeat(65)), time))
    }

    @Test
    fun `an item keeps a request under its own keys, never an observation's`() {
        assertEquals(listOf("k", "id", "r", "t", "p", "e", "ts"), OdmainDetail.REQUEST_KEYS)
        assertEquals(
            OdmainDetail.REQUEST_KEYS,
            OdmainDetail
                .encode(asked)
                .keys
                .toList()
                .drop(1),
        )
        assertEquals(
            listOf("odmain.req.k", "odmain.req.id", "odmain.req.r", "odmain.req.t", "odmain.req.p", "odmain.req.e", "odmain.req.ts"),
            MetaKeys.REQUEST_KEYS,
        )
        assertEquals("odmain.req.k", MetaKeys.REQUEST_KIND)
        assertTrue(MetaKeys.REQUEST_KEYS.none { it in MetaKeys.OBSERVATION })
        val item = (OdmainDetail.encode(asked) - "v").mapKeys { MetaKeys.REQUEST + it.key } + mapOf("odmain.x" to "y", MetaKeys.SEEN to "1")
        assertEquals(OdmainDetail.encode(asked), MetaKeys.request(item::get))
        assertEquals(asked, OdmainDetail.decodeRequest(MetaKeys.request(item::get), time))
        assertNull(OdmainDetail.decodeRequest(MetaKeys.request { null }, time))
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
