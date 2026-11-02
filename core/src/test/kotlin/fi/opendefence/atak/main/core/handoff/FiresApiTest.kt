package fi.opendefence.atak.main.core.handoff

import fi.opendefence.atak.main.core.item.RequestState
import fi.opendefence.atak.main.core.send.FireTarget
import fi.opendefence.atak.main.core.symbol.Identity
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
            "ids" to "uh",
            "nonce" to NONCE,
            "key" to KEY,
        )

    private val offer = FiresOffer("fi.example.atak.drones", "Drones", accepts = setOf(Identity.HOSTILE, Identity.UNKNOWN), key = KEY)

    private val statusExtras =
        mapOf(
            "v" to "1",
            "provider" to "fi.example.atak.drones",
            "nonce" to NONCE,
            "id" to "odmain-req-1",
            "s" to "acc",
            "line" to "Launched 1412",
        )

    private val delivery =
        FiresDelivery(
            offer,
            "req.1",
            "odmain-enemy-3",
            listOf("recon", "now"),
            1_792_490_400L,
            by = "KILO-4",
            byUid = "ANDROID-1f3a9c",
            unit = "k-j1",
            name = "PANSSARI",
            lat = 60.17,
            lon = 24.9,
            mine = true,
        )

    private val snapshot =
        Snapshot(
            uid = "odmain-enemy-3",
            type = "a-h-G-U-C-I",
            name = "PANSSARI",
            lat = 60.17,
            lon = 24.9,
            time = 1_792_490_000_000L,
            own = true,
        )

    private val formExtras =
        mapOf(
            "v" to "1",
            "call" to CALL,
            "key" to KEY,
            "f1" to "Task",
            "f1.opts" to "recon:Recon,strike:Strike",
            "f2" to "When",
            "f2.opts" to "now:Now,*soon:Soon,later:Later",
            "line" to "One drone free",
            "send" to "on",
        )

    private val form =
        FiresForm(
            listOf(
                FiresChoice("Task", listOf(FiresOption("recon", "Recon"), FiresOption("strike", "Strike"))),
                FiresChoice(
                    "When",
                    listOf(FiresOption("now", "Now"), FiresOption("soon", "Soon"), FiresOption("later", "Later")),
                    first = 1,
                ),
            ),
            line = "One drone free",
        )

    @Test
    fun `the actions are fixed`() {
        assertEquals("fi.opendefence.atak.main.api.FIRES_OFFER", FiresApi.OFFER)
        assertEquals("fi.opendefence.atak.main.api.FIRES_FORM", FiresApi.FORM)
        assertEquals("fi.opendefence.atak.main.api.FIRES_FORM.result", FiresApi.FORM_RESULT)
        assertEquals("fi.opendefence.atak.main.api.FIRES_REQUEST", FiresApi.REQUEST)
        assertEquals("fi.opendefence.atak.main.api.FIRES_STATUS", FiresApi.STATUS)
        assertEquals("fi.opendefence.atak.main.api.FIRES_ANSWER", FiresApi.ANSWER)
        assertEquals("fi.opendefence.atak.main.api.FIRES_OPEN", FiresApi.OPEN)
        assertEquals("fi.opendefence.atak.main.api.FIRES_WITHDRAW", FiresApi.WITHDRAW)
    }

    @Test
    fun `decodes an offer and encodes it back, with its Finnish label and areas`() {
        assertEquals(Echoed(offer, NONCE), FiresApi.decodeOffer(offerExtras))
        assertEquals(Echoed(offer, NONCE), FiresApi.decodeOffer(offerExtras + ("ids" to "hu")), "the letters in either order")
        assertEquals(offerExtras, FiresApi.encode(offer, NONCE))
        val full = offer.copy(labelFi = "Lennokit", areas = true, accepts = setOf(Identity.FRIEND, Identity.NEUTRAL, Identity.HOSTILE))
        val extras = offerExtras + mapOf("label_fi" to "Lennokit", "areas" to "1", "ids" to "nfh")
        assertEquals(Echoed(full, NONCE), FiresApi.decodeOffer(extras))
        val encoded = FiresApi.encode(full, NONCE)
        assertEquals("fnh", encoded["ids"], "written in one order")
        assertEquals("Lennokit", encoded["label_fi"])
        assertEquals("1", encoded["areas"])
        assertFalse("areas" in FiresApi.encode(offer, NONCE) || "label_fi" in FiresApi.encode(offer, NONCE))
        assertEquals(Echoed(full, NONCE), FiresApi.decodeOffer(FiresApi.encode(full, NONCE)))
        assertEquals("Lennokit", full.labelIn(finnish = true))
        assertEquals("Drones", full.labelIn(finnish = false))
        assertEquals("Drones", offer.labelIn(finnish = true), "no Finnish label")
    }

    @Test
    fun `an offer takes a mark by its identity, and an area only with areas`() {
        assertTrue(offer.takes(FireTarget.MARK, Identity.HOSTILE) && offer.takes(FireTarget.MARK, Identity.UNKNOWN))
        assertFalse(offer.takes(FireTarget.MARK, Identity.FRIEND))
        assertFalse(offer.takes(FireTarget.MARK, null))
        assertFalse(offer.takes(FireTarget.AREA, null) || offer.takes(FireTarget.AREA, Identity.HOSTILE))
        val areas = offer.copy(areas = true)
        assertTrue(areas.takes(FireTarget.AREA, null) && areas.takes(FireTarget.AREA, Identity.UNKNOWN))
        assertFalse(areas.takes(FireTarget.AREA, Identity.NEUTRAL), "an identity its ids do not take")
    }

    @Test
    fun `passes on a missing or wrong nonce for the registry to refuse as forged`() {
        assertEquals(Echoed(offer, null), FiresApi.decodeOffer(offerExtras - "nonce"))
        assertEquals(Echoed(offer, "x"), FiresApi.decodeOffer(offerExtras + ("nonce" to "x")))
        assertNull(FiresApi.decodeOffer(offerExtras + ("nonce" to "a".repeat(65))), "too long to be any value")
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
                offerExtras + ("label" to "x".repeat(13)),
                offerExtras + ("label" to "a|b"),
                offerExtras + ("label" to "evil‮label"),
                offerExtras + ("label" to "   "),
                offerExtras + ("label" to "Drones 🚁"),
                offerExtras + ("label_fi" to ""),
                offerExtras + ("label_fi" to "x".repeat(13)),
                offerExtras + ("label_fi" to "a|b"),
                offerExtras - "ids",
                offerExtras + ("ids" to ""),
                offerExtras + ("ids" to "hh"),
                offerExtras + ("ids" to "hx"),
                offerExtras + ("ids" to "H"),
                offerExtras + ("ids" to "h,u"),
                offerExtras + ("areas" to "0"),
                offerExtras + ("areas" to "true"),
                offerExtras + ("areas" to ""),
                offerExtras - "key",
                offerExtras + ("key" to KEY.uppercase()),
                offerExtras + ("key" to KEY.drop(1)),
            )
        bad.forEach { assertNull(FiresApi.decodeOffer(it), it.toString()) }
    }

    @Test
    fun `takes a label at its limit and ignores extras it does not list`() {
        val label = "ä".repeat(12)
        assertEquals(Echoed(offer.copy(label = label), NONCE), FiresApi.decodeOffer(offerExtras + ("label" to label)))
        val unlisted = mapOf("image" to "x".repeat(64), "evil" to "x‮".repeat(40), "effects" to "uas") + (1..16).associate { "x$it" to "y" }
        assertEquals(Echoed(offer, NONCE), FiresApi.decodeOffer(offerExtras + unlisted))
        val status = FiresStatus(offer.provider, "odmain-req-1", RequestState.ACCEPTED, "Launched 1412")
        assertEquals(Echoed(status, NONCE), FiresApi.decodeStatus(statusExtras + unlisted))
        assertFailsWith<IllegalArgumentException> { offer.copy(accepts = emptySet()) }
        assertFailsWith<IllegalArgumentException> { offer.copy(version = 1000) }
        assertFailsWith<IllegalArgumentException> { offer.copy(key = "x") }
        assertFailsWith<IllegalArgumentException> { offer.copy(provider = "x") }
    }

    @Test
    fun `asks a plugin for its form with its provider and key, and the item`() {
        val ask = FiresFormAsk(offer, CALL, snapshot)
        assertEquals(
            mapOf(
                "v" to "1",
                "provider" to "fi.example.atak.drones",
                "key" to KEY,
                "call" to CALL,
                "uid" to "odmain-enemy-3",
                "type" to "a-h-G-U-C-I",
                "name" to "PANSSARI",
                "lat" to "60.170000",
                "lon" to "24.900000",
                "own" to "1",
            ),
            FiresApi.encode(ask),
        )
        val area = FiresApi.encode(ask.copy(area = true, snapshot = snapshot.copy(name = null, own = false, type = "u-d-r")))
        assertEquals("area", area["g"])
        assertEquals("0", area["own"])
        assertEquals("u-d-r", area["type"])
        assertFalse("name" in area)
        assertFalse("g" in FiresApi.encode(ask), "a mark has no g")
        assertTrue(area.size <= HandoffApi.MAX_EXTRAS)
        assertFailsWith<IllegalArgumentException> { FiresFormAsk(offer, "not a token", snapshot) }
    }

    @Test
    fun `decodes a form result and encodes it back, a star choosing the option first`() {
        val result = FiresFormResult(CALL, KEY, form)
        assertEquals(result, FiresApi.decodeFormResult(formExtras))
        assertEquals(formExtras, FiresApi.encode(result))
        assertEquals(result, FiresApi.decodeFormResult(FiresApi.encode(result)))
        assertEquals(listOf(0, 1), form.choices.map { it.first })
        assertEquals(listOf("recon", "soon"), form.values(listOf(0, 1)))
        assertEquals(listOf("Strike", "Later"), form.labels(listOf(1, 2)))
        assertFailsWith<IllegalArgumentException> { form.values(listOf(0)) }
        assertFailsWith<IllegalArgumentException> { form.labels(listOf(0, 3)) }
    }

    @Test
    fun `a choice with none chosen first or one option goes over the wire and back`() {
        val none = FiresChoice("To", listOf(FiresOption("hq", "HQ"), FiresOption("toc", "TOC")), first = FiresChoice.NONE)
        val one = FiresChoice("To", listOf(FiresOption("hq", "HQ")))
        val result = FiresFormResult(CALL, KEY, FiresForm(listOf(none, one)))
        val extras = FiresApi.encode(result)
        assertEquals("*,hq:HQ,toc:TOC", extras["f1.opts"])
        assertEquals("hq:HQ", extras["f2.opts"])
        assertEquals(result, FiresApi.decodeFormResult(extras))
        val many = FiresChoice("To", (1..16).map { FiresOption("o$it", "L$it") }, first = FiresChoice.NONE)
        val wire = FiresApi.encode(FiresFormResult(CALL, KEY, FiresForm(listOf(many))))
        assertEquals(
            many,
            FiresApi
                .decodeFormResult(wire)
                ?.form
                ?.choices
                ?.single(),
        )
        assertFailsWith<IllegalArgumentException> { FiresForm(listOf(none)).values(listOf(FiresChoice.NONE)) }
        assertEquals(listOf("toc"), FiresForm(listOf(none)).values(listOf(1)))
    }

    @Test
    fun `a form result may show no choice, one, or three, and says why Send is off`() {
        val none = mapOf("v" to "1", "call" to CALL, "key" to KEY, "send" to "on")
        assertEquals(FiresFormResult(CALL, KEY, FiresForm()), FiresApi.decodeFormResult(none))
        assertEquals(none, FiresApi.encode(FiresFormResult(CALL, KEY, FiresForm())))
        val off = none + ("send" to "off") + ("why" to "No drone free")
        val refused = FiresFormResult(CALL, KEY, FiresForm(send = false, why = "No drone free"))
        assertEquals(refused, FiresApi.decodeFormResult(off))
        assertEquals(off, FiresApi.encode(refused))
        val three =
            (1..3).associate { "f$it" to "C$it" } + (1..3).associate { "f$it.opts" to "a:A,b:B" } + none
        val decoded = FiresApi.decodeFormResult(three)?.form
        assertEquals(3, decoded?.choices?.size)
        assertEquals(listOf("a", "a", "a"), decoded?.values(listOf(0, 0, 0)))
        assertEquals(12, FiresApi.encode(FiresFormResult(CALL, KEY, decoded!!.copy(line = "L", send = false, why = "W"))).size)
        assertEquals(CALL, FiresApi.decodeFormResult(none + ("why" to "ignored when on"))?.call, "why is the Send-off words only")
    }

    @Test
    fun `passes on a missing or wrong key for the registry to refuse as forged`() {
        assertEquals(null, FiresApi.decodeFormResult(formExtras - "key")?.key)
        assertEquals("x", FiresApi.decodeFormResult(formExtras + ("key" to "x"))?.key)
        assertNull(FiresApi.decodeFormResult(formExtras + ("key" to "a".repeat(65))))
    }

    @Test
    fun `rejects each malformed form result whole`() {
        val bad =
            listOf(
                formExtras - "v",
                formExtras + ("v" to "2"),
                formExtras + ("v" to "0"),
                formExtras - "call",
                formExtras + ("call" to "short"),
                formExtras + ("call" to CALL.uppercase()),
                formExtras - "send",
                formExtras + ("send" to "ON"),
                formExtras + ("send" to "yes"),
                formExtras + ("send" to ""),
                formExtras + ("send" to "off"),
                formExtras + ("send" to "off") + ("why" to ""),
                formExtras + ("send" to "off") + ("why" to "x".repeat(49)),
                formExtras + ("send" to "off") + ("why" to "a|b"),
                formExtras + ("why" to "x".repeat(49)),
                formExtras + ("line" to ""),
                formExtras + ("line" to "   "),
                formExtras + ("line" to "x".repeat(49)),
                formExtras + ("line" to "a|b"),
                formExtras + ("line" to "bad‮line"),
                formExtras - "f1",
                formExtras - "f1.opts",
                formExtras + ("f1" to ""),
                formExtras + ("f1" to "x".repeat(17)),
                formExtras + ("f1" to "a|b"),
                formExtras + ("f1" to "🚁"),
                formExtras - "f1" - "f1.opts",
                formExtras - "f2.opts",
                formExtras - "f2",
                formExtras + ("f3" to "Third"),
                formExtras + ("f3.opts" to "a:A,b:B"),
                formExtras + ("f3" to "Third") + ("f3.opts" to "a:A,b:B") - "f2" - "f2.opts",
                formExtras - "f1" - "f1.opts" + ("f3" to "Third") + ("f3.opts" to "a:A,b:B"),
            )
        bad.forEach { assertNull(FiresApi.decodeFormResult(it), it.toString()) }
    }

    @Test
    fun `a hidden character or an oversize value in a choice rejects the whole result and leaves the call open`() {
        val registry = FiresRegistry({ 1_000L }, NONCE)
        val waits = FormWaits(registry)
        val answers = mutableListOf<FiresForm?>()
        registry.offer(offer, NONCE)
        registry.beginForm(offer.provider, CALL)
        waits.begin(offer.provider, CALL) { answers += it }
        val bad =
            listOf(
                formExtras + ("f1" to "Ask\u2067"),
                formExtras + ("f1.opts" to "a:A\u202E,b:B"),
                formExtras + ("f1" to "x".repeat(100_000)),
            )
        bad.forEach { extras ->
            assertNull(FiresApi.decodeFormResult(extras), "the whole result is malformed")
            assertEquals(CALL, registry.formCall(CALL)?.id, "the call stays open")
        }
        assertTrue(answers.isEmpty(), "and the sheet is not answered")
        val real = FiresApi.decodeFormResult(formExtras) ?: error("the plugin's real result decodes")
        assertEquals(Verdict.TAKEN, waits.result(real))
        assertEquals(listOf<FiresForm?>(form), answers)
    }

    @Test
    fun `rejects each malformed set of options, and takes the grammar's edges`() {
        fun opts(text: String) = FiresApi.decodeFormResult(formExtras + ("f1.opts" to text))
        listOf(
            "",
            "*",
            "**,a:A",
            "*,a:A,*b:B",
            "*,*a:A,b:B",
            "*,",
            "a:A,",
            ",a:A,b:B",
            (1..17).joinToString(",") { "v$it:L$it" },
            "a:A,a:B",
            "a:A,b",
            "a:A,b:",
            "a:A,:B",
            "a:A,B:B",
            "a:A,b b:B",
            "a:A,b:B:C",
            "a:A,b:B,C",
            "*a:A,*b:B",
            "a:A,**b:B",
            "a:A,*:B",
            "a:" + "x".repeat(17) + ",b:B",
            "aaaaaaaaaaaaaaaaa:A,b:B",
            "a:A b,b:B|",
            "a:A,b:ev‮il",
            "a:A,b:🚁",
            "a:  ,b:B",
        ).forEach { assertNull(opts(it), it) }
        val first = opts("a:A,*b:B")?.form?.choices?.single { it.label == "Task" }
        assertEquals(1, first?.first)

        fun choice(text: String) = opts(text)?.form?.choices?.first()
        assertEquals(listOf("a"), choice("a:A")?.options?.map { it.value }, "one option is a choice")
        assertEquals(0, choice("a:A")?.first)
        assertEquals(listOf("a"), choice("*,a:A")?.options?.map { it.value })
        assertEquals(FiresChoice.NONE, choice("*,a:A,b:B")?.first, "a lone star chooses none first")
        assertEquals(2, choice("*,a:A,b:B")?.options?.size)
        assertEquals(
            0,
            opts("*a:A,b:B")
                ?.form
                ?.choices
                ?.first()
                ?.first,
            "a star on the first is the first",
        )
        assertEquals(
            0,
            opts("a:A,b:B")
                ?.form
                ?.choices
                ?.first()
                ?.first,
        )
        assertEquals(
            4,
            opts("a:A,b:B,c:C,d:D")
                ?.form
                ?.choices
                ?.first()
                ?.options
                ?.size,
        )
        assertEquals(
            "0-9",
            opts("0:Zero,9:Nine")
                ?.form
                ?.choices
                ?.first()
                ?.options
                ?.joinToString("-") { it.value },
        )
        val edge = "a".repeat(16)
        assertEquals(
            edge,
            opts("$edge:${"B".repeat(16)},b:B")
                ?.form
                ?.choices
                ?.first()
                ?.options
                ?.first()
                ?.value,
        )
    }

    @Test
    fun `takes 5 options in one extra, and 16 spread over several that decode as one text would`() {
        fun option(i: Int) = "o$i:L$i"
        // One text of 16 options passes the 64 characters of an extra, so the choice is built as that text says.
        val whole = FiresChoice("Task", (1..16).map { FiresOption("o$it", "L$it") }, first = 8)
        val spread =
            FiresApi
                .decodeFormResult(
                    formExtras - "f1.opts" +
                        mapOf(
                            "f1.opts" to (1..6).joinToString(",", transform = ::option),
                            "f1.opts2" to (7..12).joinToString(",") { (if (it == 9) "*" else "") + option(it) },
                            "f1.opts3" to (13..16).joinToString(",", transform = ::option),
                        ),
                )?.form
                ?.choices
                ?.first()
        assertEquals(16, spread?.options?.size)
        assertEquals(whole, spread)
        assertEquals((1..16).map { "o$it" }, spread?.options?.map { it.value })
        assertEquals((1..16).map { "L$it" }, spread?.options?.map { it.label })
        assertEquals(8, spread?.first, "the star holds across a cut")
        val five = FiresApi.decodeFormResult(formExtras + ("f1.opts" to "a:A,b:B,c:C,d:D,e:E"))
        assertEquals(
            5,
            five
                ?.form
                ?.choices
                ?.first()
                ?.options
                ?.size,
        )
    }

    @Test
    fun `refuses 17 options, a part after a missing one, an extra part without its choice, and an empty part`() {
        fun option(i: Int) = "o$i:L$i"
        assertNull(FiresApi.decodeFormResult(formExtras + ("f1.opts" to (1..17).joinToString(",", transform = ::option).take(64))))
        assertNull(
            FiresApi.decodeFormResult(
                formExtras - "f1.opts" +
                    mapOf(
                        "f1.opts" to (1..6).joinToString(",", transform = ::option),
                        "f1.opts2" to (7..12).joinToString(",", transform = ::option),
                        "f1.opts3" to (13..17).joinToString(",", transform = ::option),
                    ),
            ),
            "17 options in all",
        )
        assertFailsWith<IllegalArgumentException> { FiresChoice("C", (1..17).map { FiresOption("o$it", "L$it") }) }
        listOf(
            formExtras + ("f1.opts3" to "c:C,d:D"),
            formExtras + ("f1.opts2" to "c:C") + ("f1.opts4" to "e:E"),
            formExtras - "f2" + ("f2.opts2" to "c:C"),
            formExtras - "f2.opts" + ("f2.opts2" to "c:C"),
            formExtras - "f2" - "f2.opts" + ("f2.opts2" to "c:C"),
            formExtras - "f1" - "f1.opts" + ("f1.opts2" to "c:C,d:D"),
            formExtras + ("f1.opts2" to ""),
            formExtras + ("f1.opts2" to "c:C") + ("f1.opts3" to ""),
            formExtras + ("f1.opts2" to "c:C".repeat(30)),
        ).forEach { assertNull(FiresApi.decodeFormResult(it), it.toString()) }
        val joined = FiresApi.decodeFormResult(formExtras + ("f1.opts2" to "c:C"))
        assertEquals(
            listOf("recon", "strike", "c"),
            joined
                ?.form
                ?.choices
                ?.first()
                ?.options
                ?.map { it.value },
        )
    }

    @Test
    fun `encodes a long choice in parts cut only at commas, and decodes the parts back`() {
        fun extrasOf(choice: FiresChoice) = FiresApi.encode(FiresFormResult(CALL, KEY, FiresForm(listOf(choice))))

        fun partsOf(extras: Map<String, String>) =
            extras
                .filterKeys { it.startsWith("f1.opts") }
                .toSortedMap()
                .values
                .toList()
        // 16 options of 15 characters: 4 to a part.
        val sixteen =
            FiresChoice("To", (1..16).map { FiresOption("%02d".format(it), "Label ${"%02d".format(it)}".padEnd(12, 'x')) }, first = 11)
        val encoded = extrasOf(sixteen)
        val parts = partsOf(encoded)
        assertEquals(4, parts.size)
        assertTrue(parts.all { it.length <= 64 }, parts.toString())
        assertEquals(listOf(4, 4, 4, 4), parts.map { it.split(",").size }, "cut only at commas")
        assertEquals(sixteen.options.size, parts.sumOf { it.split(",").size })
        assertTrue(encoded.size <= HandoffApi.MAX_EXTRAS)
        assertEquals(FiresFormResult(CALL, KEY, FiresForm(listOf(sixteen))), FiresApi.decodeFormResult(encoded))
        // 15 options of 19 characters: 3 to a part, the 5 parts all there are.
        val widest = FiresChoice("To", (1..15).map { FiresOption("%02d".format(it), "L$it".padEnd(16, 'x')) })
        val widestParts = partsOf(extrasOf(widest))
        assertEquals(listOf(3, 3, 3, 3, 3), widestParts.map { it.split(",").size })
        assertTrue(widestParts.all { it.length <= 64 })
        assertEquals(FiresFormResult(CALL, KEY, FiresForm(listOf(widest))), FiresApi.decodeFormResult(extrasOf(widest)))
        assertEquals(listOf("f1.opts"), extrasOf(form.choices[0]).keys.filter { it.startsWith("f1.opts") }, "a short list is one extra")
    }

    @Test
    fun `encode refuses a choice whose options need more than 5 parts`() {
        val over = FiresChoice("To", (1..16).map { FiresOption("%02d".format(it), "x".repeat(16)) })
        assertFailsWith<IllegalArgumentException> { FiresApi.encode(FiresFormResult(CALL, KEY, FiresForm(listOf(over)))) }
        assertEquals(FiresApi.MAX_OPTION_PARTS, 5)
    }

    @Test
    fun `a form refuses what the grammar does not allow`() {
        listOf<() -> Unit>(
            { FiresOption("A", "A") },
            { FiresOption("a", "A,B") },
            { FiresOption("a", "A:B") },
            { FiresOption("a", "x".repeat(17)) },
            { FiresChoice("", listOf(FiresOption("a", "A"), FiresOption("b", "B"))) },
            { FiresChoice("C", emptyList()) },
            { FiresChoice("C", listOf(FiresOption("a", "A")), first = -2) },
            { FiresChoice("C", (1..17).map { FiresOption("v$it", "L$it") }) },
            { FiresChoice("C", listOf(FiresOption("a", "A"), FiresOption("a", "B"))) },
            { FiresChoice("C", listOf(FiresOption("a", "A"), FiresOption("b", "B")), first = 2) },
            { FiresForm(choices = List(4) { form.choices[0] }) },
            { FiresForm(line = "") },
            { FiresForm(line = "x".repeat(49)) },
            { FiresForm(send = false) },
            { FiresForm(send = false, why = "") },
            { FiresFormResult("short", KEY, FiresForm()) },
        ).forEachIndexed { i, make -> assertFailsWith<IllegalArgumentException>("case $i") { make() } }
        assertEquals(
            "C:D,E",
            FiresChoice("C:D,E", listOf(FiresOption("a", "A"), FiresOption("b", "B"))).label,
            "a choice label may hold , and :",
        )
        assertTrue(FiresApi.isChoiceLabel("a,b:c") && !FiresApi.isOptionLabel("a,b") && !FiresApi.isOptionLabel("a:b"))
    }

    @Test
    fun `encodes the request to a plugin with its provider and key, the values chosen and what is known`() {
        assertEquals(
            mapOf(
                "v" to "1",
                "provider" to "fi.example.atak.drones",
                "key" to KEY,
                "id" to "req.1",
                "t" to "odmain-enemy-3",
                "x" to "recon,now",
                "ts" to "1792490400",
                "by" to "KILO-4",
                "buid" to "ANDROID-1f3a9c",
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
        val bare = delivery.copy(x = emptyList(), by = null, byUid = null, unit = null, name = null, lat = null, lon = null, mine = false)
        assertEquals(setOf("v", "provider", "key", "id", "t", "ts"), FiresApi.encode(bare).keys, "no x when the plugin showed no choice")
        assertEquals("a,b,c", FiresApi.encode(delivery.copy(x = listOf("a", "b", "c")))["x"])
        val edge = FiresApi.encode(delivery.copy(lat = -0.000001, lon = -179.9999999))
        assertEquals("-0.000001", edge["lat"])
        assertEquals("-180.000000", edge["lon"])
    }

    @Test
    fun `answers the plugin asked with its provider and key, the request, the state and the line, no position`() {
        assertEquals(
            mapOf(
                "v" to "1",
                "provider" to "fi.example.atak.drones",
                "key" to KEY,
                "id" to "req.1",
                "s" to "rej",
                "line" to "No drone free",
            ),
            FiresApi.encode(offer, "req.1", RequestState.REJECTED, "No drone free"),
        )
        listOf(RequestState.RECEIVED, RequestState.ACCEPTED, RequestState.DONE).forEach {
            assertEquals(it.wire, FiresApi.encode(offer, "req.1", it, "x")["s"])
        }
        assertEquals("x".repeat(48), FiresApi.encode(offer, "req.1", RequestState.ACCEPTED, "x".repeat(48))["line"])
    }

    @Test
    fun `an answer to a plugin refuses a long line, a bad state, a bad id and a bad line`() {
        listOf<() -> Unit>(
            { FiresApi.encode(offer, "req.1", RequestState.ACCEPTED, "x".repeat(49)) },
            { FiresApi.encode(offer, "req.1", RequestState.SENT, "Sent") },
            { FiresApi.encode(offer, "has space", RequestState.DONE, "Done") },
            { FiresApi.encode(offer, "req.1", RequestState.DONE, "") },
            { FiresApi.encode(offer, "req.1", RequestState.DONE, "a|b") },
        ).forEachIndexed { i, make -> assertFailsWith<IllegalArgumentException>("case $i") { make() } }
    }

    @Test
    fun `a request to a plugin refuses what the grammar does not allow`() {
        listOf<() -> Unit>(
            { delivery.copy(id = "has space") },
            { delivery.copy(id = "a".repeat(33)) },
            { delivery.copy(target = "a/b") },
            { delivery.copy(asked = -1) },
            { delivery.copy(x = listOf("A")) },
            { delivery.copy(x = listOf("")) },
            { delivery.copy(x = listOf("a,b")) },
            { delivery.copy(x = listOf("a".repeat(17))) },
            { delivery.copy(x = listOf("a", "b", "c", "d")) },
            { delivery.copy(by = "") },
            { delivery.copy(by = "a|b") },
            { delivery.copy(by = "x".repeat(25)) },
            { delivery.copy(byUid = "") },
            { delivery.copy(byUid = "a b") },
            { delivery.copy(byUid = "a".repeat(65)) },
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
    fun `decodes a status of any state but snt, and rejects each malformed extra`() {
        val status = FiresStatus(offer.provider, "odmain-req-1", RequestState.ACCEPTED, "Launched 1412")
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
    fun `decodes a provider's open with its nonce, and rejects each malformed extra`() {
        val extras = mapOf("v" to "1", "provider" to offer.provider, "nonce" to NONCE, "uid" to "odmain-enemy-3")
        assertEquals(FiresApi.Open(offer.provider, "odmain-enemy-3") to NONCE, FiresApi.decodeOpen(extras))
        assertEquals(
            FiresApi.Open(offer.provider, "odmain-enemy-3") to NONCE,
            FiresApi.decodeOpen(extras + ("x" to "1")),
            "other keys are ignored",
        )
        listOf(
            extras - "v",
            extras + ("v" to "0"),
            extras + ("v" to "9"),
            extras - "provider",
            extras + ("provider" to "x"),
            extras - "nonce",
            extras + ("nonce" to "x"),
            extras + ("nonce" to NONCE.uppercase()),
            extras - "uid",
            extras + ("uid" to ""),
            extras + ("uid" to "a b"),
            extras + ("uid" to "a/b"),
            extras + ("uid" to "a".repeat(65)),
            extras + ("uid" to "bad‮uid"),
        ).forEach { assertNull(FiresApi.decodeOpen(it), it.toString()) }
    }

    @Test
    fun `the key sets are the contract's`() {
        assertEquals(setOf("v", "provider", "label", "label_fi", "ids", "areas", "nonce", "key"), FiresApi.OFFER_KEYS)
        assertEquals(
            setOf("v", "call", "key", "line", "send", "why") +
                listOf("f1", "f2", "f3").flatMap { f ->
                    listOf(f, "$f.opts", "$f.opts2", "$f.opts3", "$f.opts4", "$f.opts5")
                },
            FiresApi.FORM_RESULT_KEYS,
        )
        assertEquals(setOf("v", "provider", "nonce", "id", "s", "line"), FiresApi.STATUS_KEYS)
        assertEquals(setOf("v", "provider", "nonce"), FiresApi.WITHDRAW_KEYS)
        assertEquals(setOf("v", "provider", "nonce", "uid"), FiresApi.OPEN_KEYS)
    }
}
