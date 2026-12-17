package fi.opendefence.atak.main.core.send

import org.w3c.dom.Node
import java.io.File
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The parser, and the executable side of the fixtures in `contract/feed-change/`. */
class FeedChangeTest {
    // The fixtures of [file], by name: each a <detail> element as `:app` would copy it from ATAK.
    private fun fixtures(file: String): Map<String, Element> {
        val text = File("../contract/feed-change/$file").readText()
        val named =
            text.split(Regex("\n\\s*\n")).filter { it.startsWith("## ") }.associate { block ->
                block.lines().first().removePrefix("## ") to xml(block.lines().drop(1).joinToString("\n"))
            }
        assertEquals(text.lines().count { it.startsWith("## ") }, named.size, "every fixture read, each name once")
        return named
    }

    private fun xml(text: String): Element {
        val factory = DocumentBuilderFactory.newInstance()
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        return element(factory.newDocumentBuilder().parse(text.byteInputStream()).documentElement)
    }

    private fun element(e: org.w3c.dom.Element): Element {
        val nodes = (0 until e.childNodes.length).map { e.childNodes.item(it) }
        val children = nodes.filterIsInstance<org.w3c.dom.Element>().map(::element)
        val text = nodes.filter { it.nodeType == Node.TEXT_NODE }.joinToString("") { it.nodeValue }
        val attributes = (0 until e.attributes.length).associate { e.attributes.item(it).nodeName to e.attributes.item(it).nodeValue }
        return Element(e.tagName, attributes, text.takeIf { it.isNotBlank() }, children)
    }

    @Test
    fun `accepts every accept fixture`() {
        val accepted = fixtures("accept.txt")
        assertTrue(accepted.size >= 11)
        accepted.forEach { (name, detail) -> assertNotNull(FeedChanges.parse(detail), name) }
    }

    @Test
    fun `drops every reject fixture`() {
        val rejected = fixtures("reject.txt")
        assertTrue(rejected.size >= 30)
        rejected.forEach { (name, detail) -> assertNull(FeedChanges.parse(detail), name) }
    }

    @Test
    fun `reads the feed, who changed it, and each item's change`() {
        val full = FeedChanges.parse(fixtures("accept.txt").getValue("an add by a phone, every field"))
        val change =
            ContentChange(
                ContentKind.ADDED,
                "odmain-0a1b2c3d-4e5f-6071-8293-a4b5c6d7e8f9",
                "ANDROID-0a1b2c3d4e5f",
                "a-h-G-U-C-A",
                "171242OCT26-T-72",
            )
        assertEquals(FeedChange("OBS", "ANDROID-0a1b2c3d4e5f", listOf(change)), full)
        val removal = FeedChanges.parse(fixtures("accept.txt").getValue("a removal, with no details or creator"))
        assertEquals(
            FeedChange("PLAN FRAGO3", null, listOf(ContentChange(ContentKind.REMOVED, "odmain-unit-k-j1", null, null, null))),
            removal,
        )
        val two = FeedChanges.parse(fixtures("accept.txt").getValue("two changes in one notice"))
        assertEquals(listOf(ContentKind.ADDED, ContentKind.REMOVED), two?.changes?.map { it.kind })
    }

    @Test
    fun `an item's type or callsign that fails its check is left out, and the notice stays`() {
        val accepted = fixtures("accept.txt")
        listOf("a callsign of 65 characters, left out", "a bidi override in the callsign, left out", "a malformed item type, left out")
            .forEach { name ->
                val kept = FeedChange("OBS", null, listOf(ContentChange(ContentKind.ADDED, "odmain-1", null, null, null)))
                assertEquals(kept, FeedChanges.parse(accepted.getValue(name)), name)
            }

        fun notice(details: Map<String, String>) =
            Element(
                "detail",
                children =
                    listOf(
                        Element(
                            "mission",
                            mapOf("type" to "CHANGE", "tool" to "public", "name" to "OBS"),
                            children =
                                listOf(
                                    Element(
                                        "MissionChanges",
                                        children =
                                            listOf(
                                                Element(
                                                    "MissionChange",
                                                    children =
                                                        listOf(
                                                            Element("type", text = "ADD_CONTENT"),
                                                            Element("contentUid", text = "odmain-1"),
                                                            Element("creatorUid", text = "ANDROID-1"),
                                                            Element("details", details),
                                                        ),
                                                ),
                                            ),
                                    ),
                                ),
                        ),
                    ),
            )
        val badCallsign = FeedChanges.parse(notice(mapOf("type" to "a-h-G", "callsign" to "T-72\u200D")))?.changes
        assertEquals(listOf(ContentChange(ContentKind.ADDED, "odmain-1", "ANDROID-1", "a-h-G", null)), badCallsign, "the good type stays")
        val badType = FeedChanges.parse(notice(mapOf("type" to "a h G", "callsign" to "T-72")))?.changes
        assertEquals(listOf(ContentChange(ContentKind.ADDED, "odmain-1", "ANDROID-1", null, "T-72")), badType, "the good callsign stays")
    }

    @Test
    fun `an item uid or a creator that fails its check still refuses the notice`() {
        val rejected = fixtures("reject.txt")
        listOf("a malformed item uid", "a malformed creator", "an empty creator", "details twice").forEach {
            assertNull(FeedChanges.parse(rejected.getValue(it)), it)
        }
    }

    @Test
    fun `a file change is skipped and never read, and the notice's item changes stay`() {
        val accepted = fixtures("accept.txt")
        val added = FeedChanges.parse(accepted.getValue("a file added, skipped and never read"))
        assertEquals(FeedChange("OBS", "ANDROID-1", emptyList()), added)
        val removed = FeedChanges.parse(accepted.getValue("a file removed, with only its hash left"))
        assertEquals(FeedChange("OBS", null, emptyList()), removed)
        val both = FeedChanges.parse(accepted.getValue("a file and a map item in one notice"))
        assertEquals(FeedChange("OBS", null, listOf(ContentChange(ContentKind.ADDED, "odmain-1", null, null, null))), both)
    }

    @Test
    fun `at most 50 changes in one notice`() {
        fun notice(n: Int) =
            Element(
                "detail",
                children =
                    listOf(
                        Element(
                            "mission",
                            mapOf("type" to "CHANGE", "tool" to "public", "name" to "OBS"),
                            children =
                                listOf(
                                    Element(
                                        "MissionChanges",
                                        children =
                                            List(n) {
                                                Element(
                                                    "MissionChange",
                                                    children =
                                                        listOf(
                                                            Element("type", text = "ADD_CONTENT"),
                                                            Element("contentUid", text = "odmain-$it"),
                                                        ),
                                                )
                                            },
                                    ),
                                ),
                        ),
                    ),
            )
        assertEquals(50, FeedChanges.parse(notice(50))?.changes?.size)
        assertNull(FeedChanges.parse(notice(51)))
        val good = notice(1)
        val flood = List(FeedChanges.MAX_CHILDREN) { Element("x") }
        assertNull(FeedChanges.parse(good.copy(children = good.children + flood)), "a flood beside the mission")
        val mission = good.children.single()
        assertNull(FeedChanges.parse(good.copy(children = listOf(mission.copy(children = mission.children + flood)))))
        val list = mission.children.single()
        val longList = list.copy(children = list.children + flood)
        assertNull(FeedChanges.parse(good.copy(children = listOf(mission.copy(children = listOf(longList))))))
        val change = list.children.single()
        val longChange = list.copy(children = listOf(change.copy(children = change.children + flood)))
        assertNull(FeedChanges.parse(good.copy(children = listOf(mission.copy(children = listOf(longChange))))))
    }

    // The notice the debug test feed sends (`TestFeeds` in civDebug), built as it writes it: no guid or timestamp.
    private fun testFeedNotice(
        device: String,
        n: Int,
    ) = Element(
        "detail",
        children =
            listOf(
                Element(
                    "mission",
                    mapOf("type" to "CHANGE", "tool" to "public", "name" to "FIRES", "authorUid" to device),
                    children =
                        listOf(
                            Element(
                                "MissionChanges",
                                children =
                                    List(n) {
                                        Element(
                                            "MissionChange",
                                            children =
                                                listOf(
                                                    Element("type", text = "ADD_CONTENT"),
                                                    Element("contentUid", text = "odmain-$it"),
                                                    Element("creatorUid", text = device),
                                                    Element("missionName", text = "FIRES"),
                                                    Element("details", mapOf("type" to "a-h-G-U-C-A", "callsign" to "T-72-$it")),
                                                ),
                                        )
                                    },
                            ),
                        ),
                ),
            ),
    )

    @Test
    fun `the debug test feed's notice is read as TAK Server's, 50 changes to a notice`() {
        val device = "ANDROID-0a1b2c3d4e5f"
        val changes = List(50) { ContentChange(ContentKind.ADDED, "odmain-$it", device, "a-h-G-U-C-A", "T-72-$it") }
        assertEquals(FeedChange("FIRES", device, changes), FeedChanges.parse(testFeedNotice(device, 50)))
        assertNull(FeedChanges.parse(testFeedNotice(device, 51)), "the 51st goes in the next notice")
    }

    @Test
    fun `a change is made by this device only when its creator is the device's uid`() {
        val device = "ANDROID-0a1b2c3d4e5f"

        fun change(creator: String?) = ContentChange(ContentKind.ADDED, "odmain-1", creator, null, null)
        assertTrue(change(device).madeBy(device), "my own creator")
        assertFalse(change("ANDROID-ffffffffffff").madeBy(device), "another creator")
        assertFalse(change(null).madeBy(device), "no creator")
        assertFalse(change(device).madeBy(null), "this device unknown")
        assertFalse(change("").madeBy(""), "an empty device is no uid")
        assertFalse(change(null).madeBy(null), "nothing known on either side")
    }

    @Test
    fun `at most 50 notices a second are read`() {
        val gate = NoticeGate()
        assertTrue((1..50).all { gate.allow(1_000) })
        assertFalse(gate.allow(1_999))
        assertTrue(gate.allow(2_000), "a new second")
        assertTrue(gate.allow(1_500), "a clock set back starts over")
        assertFalse(NoticeGate(max = 0).allow(0))
    }
}
