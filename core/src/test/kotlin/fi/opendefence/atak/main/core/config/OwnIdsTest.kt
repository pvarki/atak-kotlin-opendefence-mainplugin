package fi.opendefence.atak.main.core.config

import fi.opendefence.atak.main.core.orbat.Edit
import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.orbat.Template
import fi.opendefence.atak.main.core.send.FeedsToFollow
import fi.opendefence.atak.main.core.send.SendTo
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertSame
import kotlin.test.assertTrue

class OwnIdsTest {
    private val company = Orbat.FINNISH_RIFLE_COMPANY
    private val builtInIds = company.units.map { it.id }.toSet()
    private val meta = SetupMeta(3, 1_792_245_720, "OMEGA", "ab12cd34")

    // The built-in list with a usual target for 1J and a feed for the company to follow.
    private val withLines =
        Setup.BUILT_IN.copy(
            sendTo = SendTo.parse("k-j1|feed|OBS", company)!!,
            feeds = FeedsToFollow.parse("k|RECON", company, setOf("OBS"))!!,
        )

    private fun ids(setup: Setup) = setup.orbat.units.map { it.id }

    private fun labels(orbat: Orbat) = orbat.units.map { orbat.label(it) to it.symbol }

    private fun idOf(
        setup: Setup,
        label: String,
    ): String {
        val orbat = setup.orbat
        return orbat.units.single { orbat.label(it) == label }.id
    }

    private fun Orbat.ok(edit: (Orbat) -> Edit) = assertIs<Edit.Ok>(edit(this)).orbat

    // [setup] with the ids a publish over [inUse] and [newest] gives it.
    private fun own(
        setup: Setup,
        inUse: Setup = Setup.BUILT_IN,
        newest: Setup? = null,
        random: Random = Random.Default,
    ): Setup {
        val draft = Draft(0, setup)
        return draft.toPublish(inUse, newest, 300, "OMEGA", "new12345", draft.ownIds(inUse, newest, random))!!.copy(meta = null)
    }

    // What [draft] sends as its next publish, and the ids it gives; the draft itself is not changed.
    private fun publish(
        draft: Draft,
        inUse: Setup = Setup.BUILT_IN,
        newest: Setup? = null,
        seed: Int,
    ): Pair<Setup, Map<String, String>> {
        val ids = draft.ownIds(inUse, newest, Random(seed))
        return draft.toPublish(inUse, newest, 300, "OMEGA", "new12345", ids)!! to ids
    }

    @Test
    fun `a first publish gives every unit of the built-in list an id of its own`() {
        val own = own(withLines, random = Random(1))
        assertEquals(labels(company), labels(own.orbat), "the same units, unit for unit, under the same units")
        assertTrue(ids(own).none { it in builtInIds })
        assertTrue(ids(own).all { ID.matches(it) }, "${ids(own)}")
        assertEquals(ids(own).size, ids(own).toSet().size)
        assertEquals(listOf(idOf(own, "1J")), own.sendTo.lines.map { it.unit }, "the usual target moves with 1J")
        assertEquals(listOf(idOf(own, "1K")), own.feeds.lines.map { it.unit }, "the feed with the company")
        assertEquals(own, Setup.parse(own.format()))
        assertEquals(company.units, Setup.BUILT_IN.orbat.units, "phones with no setup keep the built-in ids")
    }

    @Test
    fun `two setups started from the same template share no unit id`() {
        val one = own(Setup.BUILT_IN)
        val two = own(Setup.BUILT_IN)
        assertTrue(ids(one).intersect(ids(two).toSet()).isEmpty(), "the platform's random, twice")
        val startedOver = company.ok { it.startOver(Template.RIFLE_COMPANY.orbat) }
        assertEquals(builtInIds, startedOver.units.map { it.id }.toSet(), "Start over keeps the list's ids by path")
        val three = own(Setup.BUILT_IN.copy(orbat = startedOver), random = Random(2))
        assertTrue(ids(three).none { it in builtInIds || it in ids(one) }, "until it goes out")
    }

    @Test
    fun `a published setup keeps its ids, the built-in ones too`() {
        val published = Setup(company, emptyMap(), meta)
        val edited = Setup(company.ok { it.rename("k-j2", "6J") }, emptyMap(), null)
        assertTrue(Draft(3, edited).ownIds(published, published).isEmpty(), "marks carry them")
        val without4J = Setup(company.remove("k-j4"), emptyMap(), meta)
        val back = own(edited, without4J, random = Random(4))
        val renewed = company.units.map { it.id }.filter { back.orbat.unit(it) == null }
        assertEquals(listOf("k-j4") + company.subordinates("k-j4").map { it.id }, renewed, "4J is not that setup's")
        assertEquals(labels(edited.orbat), labels(back.orbat))
    }

    @Test
    fun `the newest setup on the server keeps its ids, though this phone has not taken it`() {
        // The server's newest setup, version 4, holds the built-in ids; this phone still uses no setup.
        val v4 = Setup(company.remove("k-j4"), emptyMap(), meta.copy(version = 4))
        val draft = Draft(0, Setup.BUILT_IN).edit(Setup(company.ok { it.rename("k-j2", "6J") }, emptyMap(), null))
        val (v5, ids) = publish(draft, newest = v4, seed = 5)
        assertEquals(5L, v5.meta?.version)
        assertEquals(meta.setupId, v5.meta?.setupId, "the same setup")
        assertTrue(ids(v4).all { v5.orbat.unit(it) != null }, "every id of version 4 kept")
        assertEquals(setOf("k-j4") + company.subordinates("k-j4").map { it.id }, ids.keys, "only what version 4 lacks")
    }

    @Test
    fun `a publish this draft never took keeps its ids in the next, by designation path`() {
        // The server holds version 1, but its answer was lost: the draft still has the built-in ids.
        val draft = Draft(0, Setup.BUILT_IN).edit(Setup(company.ok { it.rename("k-j2", "6J") }, emptyMap(), null))
        val (v1, _) = publish(draft, seed = 15)
        for (inUse in listOf(Setup.BUILT_IN, v1)) {
            val (again, ids) = publish(draft, inUse, newest = v1, seed = 16)
            assertEquals(2L, again.meta?.version)
            assertEquals(ids(v1), ids(again), "every id of version 1, this phone on ${inUse.meta?.version ?: "no setup"}")
            assertEquals(builtInIds, ids.keys)
        }
    }

    @Test
    fun `a second admin's publish keeps the first one's ids by the designation path a unit has or had`() {
        val (v1, _) = publish(Draft(0, Setup.BUILT_IN), seed = 17)
        // The second admin renamed 3J to 7J before version 1 came, so that draft did not follow it.
        val second = Draft(0, Setup.BUILT_IN).edit(Setup(company.ok { it.rename("k-j3", "7J") }, emptyMap(), null))
        val (v2, _) = publish(second, newest = v1, seed = 18)
        assertEquals(ids(v1).toSet(), ids(v2).toSet(), "every id of version 1")
        assertEquals(idOf(v1, "3J"), idOf(v2, "7J"), "7J by the path it had before the rename")
        assertEquals(idOf(v1, "1R/3J"), idOf(v2, "1R/7J"))
    }

    @Test
    fun `an edit made while a publish is under way keeps that publish's ids`() {
        val pristine = Draft(0, Setup.BUILT_IN).follow(Setup.BUILT_IN)
        val (v1, _) = publish(pristine, seed = 20)
        // The company was renamed while Publishing…, before this phone took version 1: no designation path is the same.
        val renamed = pristine.edit(pristine.setup.copy(orbat = company.ok { it.rename("k", "2K") }))
        val (again, _) = publish(renamed, newest = v1, seed = 21)
        assertEquals(ids(v1).toSet(), ids(again).toSet(), "the answer lost, this phone still on the built-in list")
        val taken = renamed.follow(v1)
        assertTrue((taken.undos + taken.setup).all { state -> ids(state).none { it in builtInIds } }, "in every step")
        assertEquals(1, taken.changes(v1), "only the rename")
        val (v2, ids) = publish(taken, v1, v1, seed = 22)
        assertTrue(ids.isEmpty())
        assertEquals(ids(v1).toSet(), ids(v2).toSet())
        assertEquals("2K", v2.orbat.root?.designation)
    }

    @Test
    fun `a setup in use that falls back to the built-in list keeps its ids`() {
        val (v1, _) = publish(Draft(0, Setup.BUILT_IN).follow(Setup.BUILT_IN), seed = 23)
        // The draft is in sync with version 1, then this phone's copy is unreadable: it uses the built-in list a while.
        val fallen = Draft(1, v1).follow(v1).follow(Setup.BUILT_IN)
        assertEquals(listOf(ids(v1)), fallen.undos.map(::ids), "version 1 is the undo step")
        val (out, _) = publish(fallen, newest = v1, seed = 24)
        assertEquals(ids(v1).toSet(), ids(out).toSet(), "every id of version 1, by its path")
        val back = fallen.follow(v1)
        assertTrue(back.synced)
        assertEquals(ids(v1), ids(back.setup))
        assertTrue(back.undos.isEmpty(), "a step that only the ids told apart goes")
    }

    @Test
    fun `an undo step that would take a kept id twice leaves the publish its ids`() {
        val (v1, _) = publish(Draft(0, Setup.BUILT_IN), seed = 25)
        val oneJ = idOf(v1, "1J")
        // A step before had version 1's 1J as 9J beside the built-in 1J; the setup has only built-in ids.
        val nineJ = Orbat.parse(company.format() + "\n$oneJ|9J|${company.unit("k-j1")!!.symbol.sidc}|k")
        val draft = Draft(0, Setup.BUILT_IN.copy(orbat = nineJ)).edit(Setup.BUILT_IN)
        val ids = draft.ownIds(Setup.BUILT_IN, v1, Random(26))
        assertEquals(oneJ, ids["k-j1"])
        assertSame(draft, draft.withIds(ids), "that step would have two units of one id")
        val out = draft.toPublish(Setup.BUILT_IN, v1, 300, "OMEGA", "new12345", ids)!!
        assertEquals(ids(v1).toSet(), ids(out).toSet(), "the setup that goes out takes them")
    }

    @Test
    fun `a new unit never takes by its path an id another unit of the draft has`() {
        val (v1, _) = publish(Draft(0, Setup.BUILT_IN), seed = 30)
        val oneJ = idOf(v1, "1J")
        // Version 1's 1J renamed 9J, keeping its id, and a new 1J beside it, at the path the old one had.
        val renamed = v1.orbat.ok { it.rename(oneJ, "9J") }
        val withNew = Orbat.parse(renamed.format() + "\nfresh001|1J|${company.unit("k-j1")!!.symbol.sidc}|${idOf(v1, "1K")}")
        val draft = Draft(0, Setup(withNew, emptyMap(), null))
        val ids = draft.ownIds(Setup.BUILT_IN, v1, Random(31))
        assertEquals(setOf("fresh001"), ids.keys, "only the new unit's id is renewed")
        assertTrue(ids.getValue("fresh001") != oneJ, "9J keeps that id")
        val out = draft.toPublish(Setup.BUILT_IN, v1, 300, "OMEGA", "new12345", ids)!!
        assertEquals(ids(out).size, ids(out).toSet().size, "no id twice")
        assertEquals(oneJ, idOf(out, "9J"))
    }

    @Test
    fun `units with ids of the server's setups keep them`() {
        val own = own(withLines, random = Random(5))
        val draft = Draft(0, own)
        assertTrue(draft.ownIds(own.copy(meta = meta), null, Random(6)).isEmpty())
        assertTrue(draft.ownIds(Setup.BUILT_IN, own.copy(meta = meta), Random(6)).isEmpty(), "the newest there")
        assertEquals(ids(own).toSet(), draft.ownIds(Setup.BUILT_IN, null, Random(7)).keys, "a server with no setup")
        assertSame(draft, draft.withIds(emptyMap()))
    }

    @Test
    fun `a setup from another server shares no id with the next server's`() {
        val (a1, _) = publish(Draft(0, Setup.BUILT_IN), seed = 27)
        // This admin phone moves to server B, which holds no setup: its draft is in sync with A's, still in use.
        val draft = Draft(1, a1).follow(a1)
        val ids = draft.ownIds(Setup.BUILT_IN, null, Random(28))
        val b1 = draft.toPublish(Setup.BUILT_IN, null, 400, "KILO", "bbbbbbbb", ids)!!
        assertEquals(labels(a1.orbat), labels(b1.orbat))
        assertTrue(ids(b1).none { a1.orbat.unit(it) != null || it in builtInIds }, "one operation per server")
        assertEquals("bbbbbbbb", b1.meta?.setupId, "nor the setup id")
        // Once this phone takes it, the draft takes B's ids by designation path, and so does My unit.
        val taken = draft.follow(b1)
        assertTrue(taken.synced)
        assertEquals(ids(b1), ids(taken.setup))
        assertTrue(taken.ownIds(b1, b1, Random(29)).isEmpty())
        assertEquals(idOf(b1, "2R/1J"), Arrival.myUnit(a1, b1, idOf(a1, "2R/1J"), draft.setup))
        assertTrue(draft.ownIds(a1, a1, Random(30)).isEmpty(), "back on server A, A's ids")
    }

    @Test
    fun `an edit made while the setup in use fell back keeps its ids once that setup is back`() {
        val (v1, _) = publish(Draft(0, Setup.BUILT_IN).follow(Setup.BUILT_IN), seed = 31)
        val fallen = Draft(1, v1).follow(v1).follow(Setup.BUILT_IN)
        // While the built-in list is in use, 2J is renamed 6J; then this phone takes version 1 again.
        val back = fallen.edit(Setup.BUILT_IN.copy(orbat = company.ok { it.rename("k-j2", "6J") })).follow(v1)
        assertTrue((back.undos + back.setup).all { state -> ids(state).none { it in builtInIds } }, "in every step")
        assertEquals(1, back.changes(v1), "only the rename")
        assertEquals(idOf(v1, "2J"), idOf(back.setup, "6J"))
        val (out, ids) = publish(back.undo()!!, v1, v1, seed = 32)
        assertTrue(ids.isEmpty())
        assertEquals(ids(v1).toSet(), ids(out).toSet(), "one Undo, then a publish: every id of version 1")
    }

    @Test
    fun `Undo after the first publish never brings a built-in id back`() {
        val renamed = Draft(0, Setup.BUILT_IN).edit(Setup(company.ok { it.rename("k", "2K") }, emptyMap(), null))
        val (v1, ids) = publish(renamed, seed = 8)
        assertEquals(builtInIds, ids.keys)
        val live = renamed.follow(v1) // this phone took version 1
        assertTrue(live.synced)
        assertEquals(0, live.changes(v1))
        assertEquals(renamed.undos.size, live.undos.size, "no step added")
        val undone = live.undo()!!
        assertTrue(ids(undone.setup).none { it in builtInIds }, "the step before has the new ids too")
        assertEquals(1, undone.changes(v1), "only the rename comes back")
        assertTrue(undone.ownIds(v1, v1, Random(9)).isEmpty(), "so the next publish keeps every id of version 1")
        assertEquals(ids(v1).toSet(), ids(undone.toPublish(v1, v1, 400, "OMEGA", "new12345")!!).toSet())
    }

    @Test
    fun `a publish that does not land leaves the draft as it was`() {
        val pristine = Draft(0, Setup.BUILT_IN).follow(Setup.BUILT_IN)
        assertTrue(pristine.synced)
        publish(pristine, seed = 10) // sent, refused: the draft does not take its ids
        assertEquals(0, pristine.changes(Setup.BUILT_IN))
        val another = Setup(company.ok { it.rename("k", "3K") }, emptyMap(), meta)
        val followed = pristine.follow(another)
        assertTrue(followed.synced, "it still follows the setup in use")
        assertEquals(another.canonical(), followed.setup.canonical())
    }

    @Test
    fun `a draft takes its publish's ids only once this phone uses it`() {
        val pristine = Draft(0, Setup.BUILT_IN).follow(Setup.BUILT_IN)
        val (v1, _) = publish(pristine, seed = 13)
        // Written, but this phone did not take it: the draft is still the built-in list, with no change to show.
        assertSame(pristine, pristine.follow(Setup.BUILT_IN))
        val taken = pristine.follow(v1)
        assertTrue(taken.synced)
        assertEquals(ids(v1), ids(taken.setup))
        assertTrue(taken.undos.isEmpty(), "no step: it held no change")
        assertSame(taken, taken.follow(v1), "once is enough")
        assertTrue(taken.ownIds(v1, v1, Random(14)).isEmpty(), "so the next publish keeps every id of version 1")
    }

    @Test
    fun `a draft takes another admin's ids where the designation path is the same`() {
        val (v1, _) = publish(Draft(0, Setup.BUILT_IN).edit(Setup(company.remove("k-j4"), emptyMap(), null)), seed = 19)
        val fourJ = (listOf("k-j4") + company.subordinates("k-j4").map { it.id }).toSet()
        // In sync with the built-in list, it follows version 1, which has no 4J: the built-in list is one undo step.
        val followed = Draft(0, Setup.BUILT_IN).follow(Setup.BUILT_IN).follow(v1)
        assertTrue(followed.synced)
        val undone = followed.undo()!!
        assertEquals(fourJ, ids(undone.setup).filter { it in builtInIds }.toSet(), "only what version 1 lacks")
        assertEquals(ids(v1).toSet(), ids(undone.setup).toSet() - fourJ)
        // With changes of its own, made before version 1 came, it keeps them: 7J, renamed from 3J, by the path it had.
        val renamed = Draft(0, Setup.BUILT_IN).edit(Setup(company.ok { it.rename("k-j3", "7J") }, emptyMap(), null))
        val kept = renamed.follow(v1)
        assertFalse(kept.synced)
        assertEquals(fourJ, ids(kept.setup).filter { it in builtInIds }.toSet())
        assertEquals(idOf(v1, "3J"), idOf(kept.setup, "7J"))
        assertEquals(ids(v1).toSet(), ids(kept.setup).toSet() - fourJ)
    }

    @Test
    fun `a draft keeps its ids when a new one is another unit's in it`() {
        val draft = Draft(0, Setup.BUILT_IN).edit(Setup(company.ok { it.rename("k", "2K") }, emptyMap(), null))
        val ids = draft.ownIds(Setup.BUILT_IN, null, Random(12))
        val added = company.ok { it.addFilled("k", it.proposal("k")!!, Random(12)) }
        val clash = added.units.last { it.id !in builtInIds }.id
        val edited = draft.edit(Setup(added, emptyMap(), null))
        assertSame(edited, edited.withIds(ids + ("k" to clash)), "two units would have one id")
    }

    @Test
    fun `a template file fills the draft with ids as Start over gives them`() {
        val operation = own(withLines, random = Random(8)).copy(sendTo = SendTo.NONE, feeds = FeedsToFollow.NONE)
        val renamed = company.ok { it.rename("k-j2", "6J") }
        val file =
            Setup(
                renamed,
                emptyMap(),
                null,
                staleHours = 48,
                sendTo = SendTo.parse("k-j1|feed|OBS\nk-j2|feed|OBS", renamed)!!,
                feeds = FeedsToFollow.parse("k|RECON", renamed, setOf("OBS"))!!,
            )
        val filled = operation.filledFrom(file, Random(9))
        assertEquals(labels(renamed), labels(filled.orbat), "the file's units")
        assertEquals(48, filled.staleHours, "and the rest of the file")
        assertEquals(idOf(operation, "1J"), idOf(filled, "1J"), "a path here keeps its id")
        val sixJ = idOf(filled, "6J")
        assertTrue(ID.matches(sixJ) && operation.orbat.unit(sixJ) == null && sixJ !in builtInIds, sixJ)
        assertEquals(listOf(idOf(filled, "1J"), sixJ), filled.sendTo.lines.map { it.unit })
        assertEquals(listOf(idOf(operation, "1K")), filled.feeds.lines.map { it.unit })
        val other = own(Setup.BUILT_IN, random = Random(10)).filledFrom(file, Random(11))
        assertTrue(ids(other).intersect(ids(filled).toSet()).isEmpty(), "two operations filled from one file")
        val noSetup = Setup.BUILT_IN.filledFrom(file, Random(12))
        assertTrue(ids(own(noSetup, random = Random(13))).none { it in builtInIds }, "out with ids of its own")
    }

    private companion object {
        val ID = Regex("u[0-9a-z]{8}")
    }
}
