package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.inbox.Point
import fi.opendefence.atak.main.core.symbol.Identity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MyMarksTextTest {
    private val obs = Feed("tak-8443-ssl-OBS", "OBS")
    private val t0 = 1_800_000_000_000L
    private val hq = RoleSend(listOf("HQ", "Team Lead"), setOf("ANDROID-1", "ANDROID-2"), t0)

    private val states =
        listOf(
            SendState.Local,
            SendState.Sending(obs, t0),
            SendState.Sending(obs, t0, batch = true),
            SendState.Queued(obs),
            SendState.InFeed(obs, t0),
            SendState.InFeed(obs, null),
            SendState.NotConfirmed(obs),
            SendState.Changed(obs),
            SendState.Removing(obs, t0),
            SendState.Removed(RemovedBy.ME),
            SendState.Removed(RemovedBy.FEED, obs),
            SendState.Handed("fi.example.fires"),
            SendState.Shared("fi.opendefence.atak.matrix"),
        )

    private fun marks(list: List<MyMark>) = MyMarks().also { m -> list.forEach { m.restore(it) } }

    @Test
    fun `every state, role send and spot reads back the same`() {
        val list =
            states.mapIndexed { i, state ->
                MyMark("odmain-$i", "set-1".takeIf { i % 2 == 0 }, MarkKind.entries[i % 3], Identity.entries[i % 4], t0 + i, state)
            } +
                MyMark("odmain-r", null, MarkKind.ROUTE, Identity.FRIEND, 0, roles = hq, previous = Point(-60.5, 1.0E-5))
        val text = MyMarksText.format(marks(list))
        val back = MyMarksText.parse(text)
        assertEquals(0, back.skipped)
        assertEquals(list, back.value.all)
        assertEquals(text, MyMarksText.format(back.value))
        assertEquals(
            "odmain-r||r|f|0|L||||||HQ,Team Lead|ANDROID-1,ANDROID-2|$t0|-60.5,1.0E-5",
            text.lines().last(),
        )
    }

    @Test
    fun `a send taken as in its feed without a notice reads back the same`() {
        val sent = MyMarks()
        sent.place("odmain-1", null, MarkKind.POINT, Identity.HOSTILE, t0)
        sent.sending("odmain-1", obs, t0)
        sent.sentWithoutNotice("odmain-1", obs)
        val text = MyMarksText.format(sent)
        assertEquals(line(5 to "F", 6 to obs.contactUid, 7 to "OBS"), text)
        val back = MyMarksText.parse(text)
        assertEquals(0, back.skipped)
        assertEquals(SendState.InFeed(obs, null), back.value["odmain-1"]!!.state)
        assertEquals(sent.all, back.value.all)
    }

    // A line for a mark only here, with the fields at the given indexes changed.
    private fun line(vararg changes: Pair<Int, String>): String {
        val fields = mutableListOf("odmain-1", "", "p", "h", "$t0", "L", "", "", "", "", "", "", "", "", "")
        changes.forEach { (i, value) -> fields[i] = value }
        return fields.joinToString("|")
    }

    @Test
    fun `a line that is not exactly what format writes is skipped and counted`() {
        val contact = 6 to obs.contactUid
        val name = 7 to "OBS"
        val good = line(5 to "S", contact, name, 8 to "$t0")
        assertEquals(SendState.Sending(obs, t0), MyMarksText.parse(good).value["odmain-1"]!!.state)
        val phones = 12 to (0..64).joinToString(",") { "ANDROID-$it" }
        val bad =
            listOf(
                good.substringBeforeLast('|'),
                "$good|",
                line(0 to "bad uid"),
                line(1 to "bad set"),
                line(2 to "z"),
                line(3 to "x"),
                line(4 to "-1"),
                line(4 to "01"),
                line(5 to "Z"),
                line(contact, name),
                line(10 to "m"),
                line(5 to "K"),
                line(5 to "S", contact, name),
                line(5 to "S", contact, name, 8 to "$t0", 9 to "$t0"),
                line(5 to "S", contact, 8 to "$t0"),
                line(5 to "S", contact, 7 to "O\u202EBS", 8 to "$t0"),
                line(5 to "S", contact, name, 8 to "$t0", 10 to "m"),
                line(5 to "N", contact, name, 10 to "b"),
                line(5 to "Q", contact, name, 9 to "x"),
                line(5 to "Q", contact, name, 8 to "$t0"),
                line(5 to "F", contact, name, 8 to "x"),
                line(5 to "F", contact, name, 9 to "$t0"),
                line(5 to "N", contact, name, 8 to "$t0"),
                line(5 to "C", contact, name, 9 to "$t0"),
                line(5 to "R", contact, name),
                line(5 to "R", contact, name, 8 to "$t0", 10 to "m"),
                line(5 to "X", 10 to "z"),
                line(5 to "X", contact, 10 to "m"),
                line(5 to "X", 8 to "$t0", 10 to "m"),
                line(5 to "H", 10 to "Fires"),
                line(5 to "H", contact, name, 10 to "fi.example.fires"),
                line(11 to "Everyone", 12 to "ANDROID-1", 13 to "$t0"),
                line(11 to "Team Member", 12 to "ANDROID-1", 13 to "$t0"),
                line(11 to "HQ", 12 to "ANDROID-1,ANDROID-1", 13 to "$t0"),
                line(11 to "HQ", 12 to "ANDROID-1"),
                line(11 to "HQ", 13 to "$t0"),
                line(12 to "ANDROID-1", 13 to "$t0"),
                line(11 to "HQ", phones, 13 to "$t0"),
                line(14 to "91.0,0.0"),
                line(14 to "NaN,0.0"),
                line(14 to "60.0"),
                line(14 to "0x1p3,0.0"),
                "x".repeat(9000),
            )
        bad.forEach { assertEquals(1, MyMarksText.parse(it).skipped, it) }
        val fine = listOf(line(5 to "Q", contact, name, 9 to "$t0"), line(5 to "F", contact, name), line(5 to "X", 10 to "o"))
        fine.forEach { assertEquals(0, MyMarksText.parse(it).skipped, it) }
        assertEquals(1, MyMarksText.parse("$good\n$good").skipped, "a uid twice")
        assertEquals(0, MyMarksText.parse("\n$good\n").skipped, "blank lines")
        assertEquals(0, MyMarksText.parse(null).skipped)
        assertEquals(1, MyMarksText.parse("x".repeat(MyMarksText.MAX_TEXT + 1)).skipped, "too long: refused whole")
    }

    @Test
    fun `an update and a batch round-trip`() {
        val states =
            listOf(
                SendState.Sending(obs, t0, true, true),
                SendState.Sending(obs, t0, false, true),
                SendState.Queued(obs, Held.UPDATE),
                SendState.NotConfirmed(obs, true),
                SendState.Queued(obs, Held.AGAIN),
                SendState.Queued(obs),
            )
        val list = states.mapIndexed { i, state -> MyMark("odmain-$i", null, MarkKind.POINT, Identity.HOSTILE, t0 + i, state) }
        val text = MyMarksText.format(marks(list))
        assertEquals(listOf("bu", "u", "u", "u", "", "n"), text.lines().map { it.split('|')[10] })
        val back = MyMarksText.parse(text)
        assertEquals(0, back.skipped)
        assertEquals(list, back.value.all)
        val contact = 6 to obs.contactUid
        val name = 7 to "OBS"
        // Lines as format writes them, so only the flag is wrong: no state that takes no flag reads one.
        listOf(
            SendState.InFeed(obs, t0),
            SendState.Changed(obs),
            SendState.Removing(obs, t0),
            SendState.Local,
            SendState.Removed(RemovedBy.ME, obs),
        ).forEach { state ->
            val written = MyMarksText.format(marks(listOf(MyMark("odmain-1", null, MarkKind.POINT, Identity.HOSTILE, t0, state))))
            assertEquals(0, MyMarksText.parse(written).skipped, "$state")
            listOf("u", "n").forEach { flag ->
                val fields = written.split('|').toMutableList()
                fields[10] = flag
                assertEquals(1, MyMarksText.parse(fields.joinToString("|")).skipped, "$state $flag")
            }
        }
        assertEquals(1, MyMarksText.parse(line(5 to "S", contact, name, 8 to "$t0", 10 to "ub")).skipped, "ub is not a flag order")
        assertEquals(1, MyMarksText.parse(line(5 to "Q", contact, name, 10 to "b")).skipped, "a held mark is no batch")
        assertEquals(1, MyMarksText.parse(line(5 to "N", contact, name, 10 to "b")).skipped, "nor one not confirmed")
        listOf("nu", "un", "t", "tu").forEach { flag ->
            assertEquals(1, MyMarksText.parse(line(5 to "Q", contact, name, 10 to flag)).skipped, "$flag is no held flag")
        }
        assertEquals(1, MyMarksText.parse(line(5 to "N", contact, name, 10 to "n")).skipped, "only a held send is a first send")
        assertEquals(1, MyMarksText.parse(line(5 to "S", contact, name, 8 to "$t0", 10 to "n")).skipped, "nor one under way")
    }

    @Test
    fun `a held update keeps no word on being handed over`() {
        val mark = MyMark("odmain-1", null, MarkKind.POINT, Identity.HOSTILE, t0, SendState.Queued(obs, Held.UPDATE))
        val text = MyMarksText.format(marks(listOf(mark)))
        assertEquals(line(5 to "Q", 6 to obs.contactUid, 7 to "OBS", 10 to "u"), text)
        // An update is never a first send, so its line keeps no word on being handed over.
        assertEquals(SendState.Queued(obs, Held.UPDATE), MyMarksText.parse(text).value["odmain-1"]!!.state)
    }

    @Test
    fun `a first send never handed over reads back as held first, and a bare held line does not`() {
        val contact = 6 to obs.contactUid
        val name = 7 to "OBS"

        fun state(held: SendState) = MyMark("odmain-1", null, MarkKind.POINT, Identity.HOSTILE, t0, held)

        val first = MyMarksText.format(marks(listOf(state(SendState.Queued(obs)))))
        assertEquals(line(5 to "Q", contact, name, 10 to "n"), first)
        val firstBack = MyMarksText.parse(first)
        assertEquals(0, firstBack.skipped)
        assertEquals(state(SendState.Queued(obs)), firstBack.value["odmain-1"])
        assertTrue(firstBack.value["odmain-1"]!!.heldFirst)

        // A hold made after a send was handed over keeps no flag, and reads back as handed over.
        val handed = MyMarksText.format(marks(listOf(state(SendState.Queued(obs, Held.AGAIN)))))
        assertEquals(line(5 to "Q", contact, name), handed)
        assertFalse(MyMarksText.parse(handed).value["odmain-1"]!!.heldFirst)

        // Every line an older build wrote is a bare one, and was handed over before: the feed may have the mark.
        val older = MyMarksText.parse(line(5 to "Q", contact, name))
        assertEquals(0, older.skipped)
        assertEquals(SendState.Queued(obs, Held.AGAIN), older.value["odmain-1"]!!.state)
        assertFalse(older.value["odmain-1"]!!.heldFirst)
        assertTrue(older.value.removed("odmain-1", RemovedBy.ME))
        assertEquals(SendState.Removed(RemovedBy.ME, obs), older.value["odmain-1"]!!.state, "its feed is still named")
        assertTrue(firstBack.value.removed("odmain-1", RemovedBy.ME))
        assertEquals(SendState.Removed(RemovedBy.ME), firstBack.value["odmain-1"]!!.state, "no feed ever had it")
    }

    @Test
    fun `an older held line with a time reads as held`() {
        val contact = 6 to obs.contactUid
        val name = 7 to "OBS"
        val older = MyMarksText.parse(line(5 to "Q", contact, name, 9 to "$t0"))
        assertEquals(0, older.skipped)
        assertEquals(SendState.Queued(obs, Held.AGAIN), older.value["odmain-1"]!!.state)
        assertEquals(line(5 to "Q", contact, name), MyMarksText.format(older.value), "the time is dropped")
        assertEquals(1, MyMarksText.parse(line(5 to "Q", contact, name, 8 to "$t0")).skipped, "a first time is no held line")
    }

    @Test
    fun `over the cap, read back counts what it dropped, and format keeps the most valuable that fit`() {
        val lines = (0..MyMarks.MAX).joinToString("\n") { "odmain-$it||p|h|$it|L|||||||||" }
        val parsed = MyMarksText.parse(lines)
        assertEquals(1, parsed.skipped)
        assertEquals(MyMarks.MAX, parsed.value.all.size)
        val phones = (0 until 64).joinToString(",") { "ANDROID-${"x".repeat(50)}-$it" }
        val big =
            (0 until 120).map {
                MyMark(
                    "odmain-$it",
                    null,
                    MarkKind.POINT,
                    Identity.HOSTILE,
                    t0 + it,
                    roles = RoleSend(listOf("HQ"), phones.split(',').toSet(), t0),
                )
            } + MyMark("odmain-removed", null, MarkKind.POINT, Identity.HOSTILE, t0 + 999, SendState.Removed(RemovedBy.OTHER))
        val text = MyMarksText.format(marks(big))
        assertTrue(text.length <= MyMarksText.MAX_TEXT)
        val kept =
            MyMarksText
                .parse(text)
                .value.all
                .map { it.uid }
        assertTrue("odmain-removed" !in kept, "removed ones go first")
        assertTrue("odmain-119" in kept && "odmain-0" !in kept, "then the oldest")
    }
}
