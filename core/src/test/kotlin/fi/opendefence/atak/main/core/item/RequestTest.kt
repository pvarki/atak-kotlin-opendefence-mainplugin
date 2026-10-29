package fi.opendefence.atak.main.core.item

import fi.opendefence.atak.main.core.send.FireRequest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Fixtures for the `req` and `ans` kinds of `<__odmain>` in the wire contract, `contract/README.md`. */
class RequestTest {
    private val drones = "fi.example.atak.drones"
    private val request = Request("odmain-req-1", Topic("example"), "odmain-enemy-3", drones)

    // A copy's CoT time, 2026-10-20T10:00:00Z, which the asking time `ts` is read against.
    private val time = 1_792_490_400_000L
    private val asked = Request("odmain-req-1", Topic("fires"), "odmain-enemy-3", drones, listOf("recon", "now"), 1_792_490_400L)
    private val askedByUnit = asked.copy(unit = "n-r0")

    private fun answer(
        id: String,
        state: RequestState,
    ) = Answer(id, state, "Launched 14:12", "Drones")

    @Test
    fun `encodes requests and answers to the wire contract`() {
        assertEquals(
            mapOf(
                "v" to "1",
                "k" to "req",
                "id" to "odmain-req-1",
                "r" to "example",
                "t" to "odmain-enemy-3",
                "to" to "fi.example.atak.drones",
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
                "to" to "fi.example.atak.drones",
                "x" to "recon,now",
                "ts" to "1792490400",
            ),
            OdmainDetail.encode(asked),
        )
        assertEquals(
            OdmainDetail.encode(asked) + ("u" to "n-r0"),
            OdmainDetail.encode(askedByUnit),
        )
        assertEquals(
            mapOf("v" to "1", "k" to "ans", "id" to "odmain-req-1", "s" to "acc", "l" to "Launched 14:12", "by" to "Drones"),
            OdmainDetail.encode(answer("odmain-req-1", RequestState.ACCEPTED)),
        )
    }

    @Test
    fun `a fire request carries the asker's unit when it has one`() {
        val with = FireRequest.request("r1", "odmain-enemy-3", drones, emptyList(), 1_792_490_400_000L, "n-r0")
        val without = FireRequest.request("r1", "odmain-enemy-3", drones, emptyList(), 1_792_490_400_000L)
        assertEquals("n-r0", OdmainDetail.decodeRequest(OdmainDetail.encode(with), time)?.unit)
        assertNull(OdmainDetail.decodeRequest(OdmainDetail.encode(without), time)?.unit)
        assertFalse("u" in OdmainDetail.encode(without))
        assertFailsWith<IllegalArgumentException> { Request("r1", Topic("fires"), "t", drones, unit = "a b") }
    }

    @Test
    fun `round-trips requests and every answer state but SENT`() {
        assertEquals(request, OdmainDetail.decodeRequest(OdmainDetail.encode(request)))
        assertEquals(asked, OdmainDetail.decodeRequest(OdmainDetail.encode(asked), time))
        assertEquals(askedByUnit, OdmainDetail.decodeRequest(OdmainDetail.encode(askedByUnit), time))
        assertNull(OdmainDetail.decodeRequest(OdmainDetail.encode(asked), time)?.unit, "u absent stays absent")
        RequestState.entries.filter { it != RequestState.SENT }.forEach {
            val answer = answer("odmain-req-1", it)
            assertEquals(answer, OdmainDetail.decodeAnswer(OdmainDetail.encode(answer)))
        }
        assertNull(OdmainDetail.decodeAnswer(OdmainDetail.encode(answer("odmain-req-1", RequestState.SENT))))
    }

    @Test
    fun `a target is any CoT uid, a request id is shorter and plainer`() {
        val uid = "odmain-00000000-0000-4000-8000-000000000001"
        assertEquals(43, uid.length)
        listOf(uid, "ANDROID-0000000000000001", "a:b.c_d-e", "x".repeat(64)).forEach {
            val request = Request("odmain-req-1", Topic("example"), it, drones)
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
            good + ("u" to ""),
            good + ("u" to "a b"),
            good + ("u" to "<x>"),
            good + ("u" to "a".repeat(33)),
        ).forEach { assertNull(OdmainDetail.decodeRequest(it), it.toString()) }
        val answer = OdmainDetail.encode(answer("odmain-req-1", RequestState.DONE))
        listOf(answer + ("s" to "fired"), answer - "s", answer + ("id" to "bad id"), answer + ("k" to "req"))
            .forEach { assertNull(OdmainDetail.decodeAnswer(it), it.toString()) }
    }

    @Test
    fun `an answer's line is a text of 1 to 48 and its label one of 1 to 24, both required`() {
        val good = OdmainDetail.encode(answer("odmain-req-1", RequestState.ACCEPTED))
        assertEquals(answer("odmain-req-1", RequestState.ACCEPTED), OdmainDetail.decodeAnswer(good))
        assertEquals("l".repeat(48), OdmainDetail.decodeAnswer(good + ("l" to "l".repeat(48)))?.line)
        assertEquals("b".repeat(24), OdmainDetail.decodeAnswer(good + ("by" to "b".repeat(24)))?.by)
        assertEquals("Laukaistu 14.12 ä", OdmainDetail.decodeAnswer(good + ("l" to "Laukaistu 14.12 ä"))?.line)
        val bad =
            listOf(
                good - "l",
                good - "by",
                good + ("l" to ""),
                good + ("l" to "   "),
                good + ("l" to "x".repeat(49)),
                good + ("l" to "a|b"),
                good + ("l" to "bad‮line"),
                good + ("l" to "tab\there"),
                good + ("l" to "Launched 🚁"),
                good + ("by" to ""),
                good + ("by" to "x".repeat(25)),
                good + ("by" to "a|b"),
                good + ("by" to "bad‮"),
                good + ("v" to "2"),
                good + (1..11).associate { "extra$it" to "x" },
            )
        bad.forEach { assertNull(OdmainDetail.decodeAnswer(it), it.toString()) }
        assertFailsWith<IllegalArgumentException> { Answer("odmain-req-1", RequestState.DONE, "", "Drones") }
        assertFailsWith<IllegalArgumentException> { Answer("odmain-req-1", RequestState.DONE, "x", "y".repeat(25)) }
        assertFailsWith<IllegalArgumentException> { Answer("bad id", RequestState.DONE, "x", "y") }
    }

    @Test
    fun `an item keeps an answer under its own keys, never an observation's or a request's`() {
        assertEquals(listOf("k", "id", "s", "l", "by"), OdmainDetail.ANSWER_KEYS)
        assertEquals(
            OdmainDetail.ANSWER_KEYS,
            OdmainDetail
                .encode(answer("odmain-req-1", RequestState.DONE))
                .keys
                .toList()
                .drop(1),
        )
        assertEquals(listOf("odmain.ans.k", "odmain.ans.id", "odmain.ans.s", "odmain.ans.l", "odmain.ans.by"), MetaKeys.ANSWER_KEYS)
        assertEquals("odmain.ans.k", MetaKeys.ANSWER_KIND)
        assertTrue(MetaKeys.ANSWER_KEYS.none { it in MetaKeys.OBSERVATION || it in MetaKeys.REQUEST_KEYS })
        val sent = answer("odmain-req-1", RequestState.DONE)
        val item = (OdmainDetail.encode(sent) - "v").mapKeys { MetaKeys.ANSWER + it.key } + mapOf("odmain.x" to "y", MetaKeys.SEEN to "1")
        assertEquals(OdmainDetail.encode(sent), MetaKeys.answer(item::get))
        assertEquals(sent, OdmainDetail.decodeAnswer(MetaKeys.answer(item::get)))
        assertNull(OdmainDetail.decodeAnswer(MetaKeys.answer { null }))
    }

    @Test
    fun `the plugin asked is a provider, required`() {
        val good = OdmainDetail.encode(asked)
        assertEquals(drones, OdmainDetail.decodeRequest(good, time)?.to)
        listOf(
            null,
            "",
            "drones",
            "Fi.example.atak.drones",
            "fi.example",
            "fi.example.atak.drones ",
            "fi.example.atak.${"d".repeat(40)}",
            "a b.c.d",
        ).forEach { to ->
            val extras = if (to == null) good - "to" else good + ("to" to to)
            assertNull(OdmainDetail.decodeRequest(extras, time), "to $to")
        }
        assertFailsWith<IllegalArgumentException> { Request("r1", Topic("fires"), "t", "drones") }
    }

    @Test
    fun `the values chosen are 0 to 3 words of the plugin's, in order, and mean nothing to ODMain`() {
        val good = OdmainDetail.encode(asked)
        assertEquals(listOf("recon", "now"), OdmainDetail.decodeRequest(good, time)?.x)
        assertEquals(emptyList(), OdmainDetail.decodeRequest(good - "x", time)?.x, "absent when the plugin showed none")
        assertFalse("x" in OdmainDetail.encode(asked.copy(x = emptyList())))
        listOf("a", "a,b", "a-1,0,z9", "a".repeat(16), "${"a".repeat(16)},${"b".repeat(16)},${"c".repeat(16)}", "1,1").forEach {
            val x = it.split(",")
            val one = asked.copy(x = x)
            assertEquals(one, OdmainDetail.decodeRequest(OdmainDetail.encode(one), time), it)
            assertEquals(x, OdmainDetail.decodeRequest(good + ("x" to it), time)?.x, it)
        }
        listOf("", ",", "a,", ",a", "a,,b", "a,b,c,d", "A", "a b", "a_b", "a.b", "a:b", "a;b", "a".repeat(17), " a", "a ", "ä", "a,B")
            .forEach { assertNull(OdmainDetail.decodeRequest(good + ("x" to it), time), "x $it drops the whole detail") }
        listOf(listOf(""), listOf("A"), listOf("a,b"), listOf("a".repeat(17)), listOf("a", "b", "c", "d")).forEach {
            assertFailsWith<IllegalArgumentException>(it.toString()) { asked.copy(x = it) }
        }
        assertEquals(3, Request.MAX_VALUES)
        assertTrue(Request.isValue("a-0") && !Request.isValue("a_0") && !Request.isValues(listOf("a", "b", "c", "d")))
    }

    @Test
    fun `a request carries no priority or effect of ODMain's`() {
        val good = OdmainDetail.encode(asked)
        assertEquals(asked, OdmainDetail.decodeRequest(good + ("p" to "high") + ("e" to "uas"), time), "unknown keys are ignored")
        assertFalse("p" in good || "e" in good)
        assertNull(
            OdmainDetail.decodeRequest(good - "to" + ("p" to "high") + ("e" to "any"), time),
            "a request without a plugin drops whole",
        )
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
        assertNull(OdmainDetail.decodeRequest(good + ("unknown" to "y".repeat(65)), time))
    }

    @Test
    fun `an item keeps a request under its own keys, never an observation's`() {
        assertEquals(listOf("k", "id", "r", "t", "g", "to", "x", "ts", "u"), OdmainDetail.REQUEST_KEYS)
        assertEquals(
            OdmainDetail.REQUEST_KEYS,
            OdmainDetail
                .encode(askedByUnit.copy(area = true))
                .keys
                .toList()
                .drop(1),
        )
        assertEquals(
            listOf(
                "odmain.req.k",
                "odmain.req.id",
                "odmain.req.r",
                "odmain.req.t",
                "odmain.req.g",
                "odmain.req.to",
                "odmain.req.x",
                "odmain.req.ts",
                "odmain.req.u",
            ),
            MetaKeys.REQUEST_KEYS,
        )
        assertEquals("odmain.req.k", MetaKeys.REQUEST_KIND)
        assertTrue(MetaKeys.REQUEST_KEYS.none { it in MetaKeys.OBSERVATION })
        val item =
            (OdmainDetail.encode(askedByUnit) - "v").mapKeys { MetaKeys.REQUEST + it.key } + mapOf("odmain.x" to "y", MetaKeys.SEEN to "1")
        assertEquals(OdmainDetail.encode(askedByUnit), MetaKeys.request(item::get))
        assertEquals(askedByUnit, OdmainDetail.decodeRequest(MetaKeys.request(item::get), time))
        assertNull(OdmainDetail.decodeRequest(MetaKeys.request { null }, time))
    }

    @Test
    fun `a request about an area carries g, and a mark's has none`() {
        val area = askedByUnit.copy(area = true)
        val wire = OdmainDetail.encode(area)
        assertEquals("area", wire["g"])
        assertEquals(listOf("v", "k", "id", "r", "t", "g", "to", "x", "ts", "u"), wire.keys.toList())
        assertFalse("g" in OdmainDetail.encode(askedByUnit))
        assertEquals(area, OdmainDetail.decodeRequest(wire, time))
        assertFalse(assertNotNull(OdmainDetail.decodeRequest(OdmainDetail.encode(askedByUnit), time)).area, "absent reads as a mark")
        listOf("", "Area", "mark", "1", "areas", "area ").forEach {
            assertNull(OdmainDetail.decodeRequest(wire + ("g" to it), time), "g=$it drops the whole detail")
        }
        val item = (wire - "v").mapKeys { MetaKeys.REQUEST + it.key }
        assertEquals("area", item["odmain.req.g"])
        assertEquals(area, OdmainDetail.decodeRequest(MetaKeys.request(item::get), time))
        assertTrue(FireRequest.request("r1", "u-1", drones, emptyList(), 1_792_490_400_000L, area = true).area)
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
        assertTrue(sent.apply(answer(request.id, RequestState.RECEIVED)))
        assertTrue(sent.apply(answer(request.id, RequestState.ACCEPTED)))
        assertTrue(sent.apply(answer(request.id, RequestState.DONE)))
        assertEquals(RequestState.DONE, sent.stateOf(request.id))
    }

    @Test
    fun `drops answers to unknown requests and illegal moves`() {
        val sent = SentRequests().apply { sent(request) }
        assertFalse(sent.apply(answer("someone-elses", RequestState.ACCEPTED)))
        assertNull(sent.stateOf("someone-elses"))
        assertFalse(sent.apply(answer(request.id, RequestState.DONE)), "done before accepted")
        assertTrue(sent.apply(answer(request.id, RequestState.REJECTED)))
        assertFalse(sent.apply(answer(request.id, RequestState.ACCEPTED)), "rejected is final")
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
