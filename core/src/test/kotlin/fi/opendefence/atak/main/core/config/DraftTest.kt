package fi.opendefence.atak.main.core.config

import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.palette.Palette
import fi.opendefence.atak.main.core.relevance.STALE_HOURS_DEFAULT
import fi.opendefence.atak.main.core.send.FeedsToFollow
import fi.opendefence.atak.main.core.send.SendTo
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.SymbolSet
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class DraftTest {
    private val company = MilSymbol(Identity.FRIEND, SymbolSet.LAND_UNIT, "121100", Echelon.COMPANY).sidc

    // The list with its top unit named [name]: one state per name.
    private fun state(name: String) = Setup(Orbat.parse("k|$name|$company|"), emptyMap(), null)

    private val accepted = Setup(state("1K").orbat, emptyMap(), SetupMeta(5, 100, "OMEGA", "ab12cd34"))
    private val draft = Draft(5, accepted)

    private fun assertSameDraft(
        expected: Draft,
        actual: Draft?,
    ) {
        assertEquals(expected.format(), actual?.format())
        assertEquals(expected.baseVersion, actual?.baseVersion)
        assertEquals(expected.setup, actual?.setup)
        assertEquals(expected.undos, actual?.undos)
        assertEquals(expected.synced, actual?.synced)
    }

    @Test
    fun `a draft starts from the accepted list, without its meta`() {
        assertEquals(5L, draft.baseVersion)
        assertEquals(state("1K"), draft.setup)
        assertNull(draft.setup.meta)
        assertTrue(draft.undos.isEmpty())
        assertNull(draft.undo())
    }

    @Test
    fun `each edit is one undo step, and an edit that changes nothing is none`() {
        val edited = draft.edit(state("2K"))
        assertEquals(listOf(state("1K")), edited.undos)
        assertSame(edited, edited.edit(state("2K")))
        assertSame(edited, edited.edit(Setup(state("2K").orbat, emptyMap(), accepted.meta)), "a meta is not an edit")
        val back = edited.undo()!!
        assertEquals(state("1K"), back.setup)
        assertTrue(back.undos.isEmpty())
        assertEquals(5L, back.baseVersion)
    }

    @Test
    fun `undo keeps the last 30 steps`() {
        var many = draft
        (2..36).forEach { many = many.edit(state("${it}K")) }
        assertEquals(Draft.MAX_UNDO, many.undos.size)
        repeat(Draft.MAX_UNDO) { many = many.undo()!! }
        assertEquals(state("6K"), many.setup, "the five oldest steps are gone")
        assertNull(many.undo())
    }

    @Test
    fun `a draft goes to private files and comes back the same`() {
        val edited = draft.edit(state("2K")).edit(state("3K"))
        assertSameDraft(edited, Draft.parse(edited.format()))
        val first = Draft(0, Setup.BUILT_IN)
        assertSameDraft(first, Draft.parse(first.format()))
        assertTrue(first.format().startsWith("1|0||\nodmain_orbat\n"))
        var full = draft
        (1..40).forEach { full = full.edit(state("${it}K")) }
        assertSameDraft(full, Draft.parse(full.format()))
    }

    @Test
    fun `a draft says whether it was the list in use until it changes`() {
        val edited = draft.edit(state("2K"))
        assertFalse(edited.synced)
        val synced = edited.synced(true)
        assertTrue(synced.synced)
        assertSame(synced, synced.synced(true))
        assertEquals(edited.setup, synced.setup)
        assertEquals(edited.undos, synced.undos, "no undo step")
        assertSameDraft(synced, Draft.parse(synced.format()))
        assertTrue(synced.format().startsWith("1|5||s\n"))
        assertFalse(synced.edit(state("3K")).synced)
        assertFalse(synced.undo()!!.synced)
        assertSame(synced, synced.edit(state("2K")), "no change keeps it")
        assertFalse(synced.synced(false).synced)
    }

    @Test
    fun `a header without the in-use column reads as not in use`() {
        val body = draft.edit(state("2K")).format().substringAfter('\n')
        val old = Draft.parse("1|5|ab12cd34\n$body")!!
        assertFalse(old.synced)
        assertEquals(state("2K"), old.setup)
    }

    @Test
    fun `a setup id in the header's third column is read past and not written again`() {
        val body = draft.edit(state("2K")).format().substringAfter('\n')
        val old = Draft.parse("1|5|ab12cd34|s\n$body")!!
        assertTrue(old.synced)
        assertEquals(5L, old.baseVersion)
        assertEquals(state("2K"), old.setup)
        assertEquals("1|5||s\n$body", old.format())
    }

    // The draft as ODMain reads it back after a restart.
    private fun restarted(draft: Draft) = Draft.parse(draft.format())!!

    @Test
    fun `a draft used on this device follows the next list in use, as one undo step`() {
        val edited = restarted(draft.edit(state("2K")))
        val used = restarted(edited.follow(state("2K"))) // Use sets the draft as the list in use
        assertTrue(used.synced)
        assertEquals(edited.undos, used.undos, "Use is no step")
        val imported = restarted(used.follow(state("3K"))) // then an import
        assertEquals(state("3K"), imported.setup)
        assertTrue(imported.synced)
        assertEquals(used.undos + used.setup, imported.undos)
        assertSame(imported, imported.follow(state("3K")), "once is enough")
        assertEquals(state("2K"), imported.undo()!!.setup, "Undo brings back the list used")
    }

    @Test
    fun `a draft thrown away follows the next list in use`() {
        val edited = restarted(draft.edit(state("2K")))
        val thrown = restarted(edited.edit(state("1K")).follow(state("1K"))) // the list in use, one more step
        assertTrue(thrown.synced)
        val imported = restarted(thrown.follow(state("4K")))
        assertEquals(state("4K"), imported.setup)
        assertEquals(listOf(state("1K"), state("2K"), state("1K")), imported.undos)
    }

    @Test
    fun `a draft with changes of its own keeps them over the next list in use`() {
        val edited = restarted(draft.edit(state("2K")))
        assertSame(edited, edited.follow(state("3K")))
        val unused = restarted(edited.follow(state("3K")))
        assertEquals(state("2K"), unused.setup)
        assertFalse(unused.synced)
        assertTrue(unused.edit(state("3K")).follow(state("3K")).synced, "an edit that ends up there is in use")
        assertTrue(unused.undo()!!.follow(state("1K")).synced, "so is an undo")
    }

    @Test
    fun `a draft with a three-column header follows once it matches the list in use`() {
        val body = draft.edit(state("2K")).format().substringAfter('\n')
        val stale = Draft.parse("1|5|ab12cd34\n$body")!!
        assertSame(stale, stale.follow(state("3K")), "it may hold changes of its own")
        val inSync = restarted(stale.follow(state("2K")))
        assertTrue(inSync.synced)
        assertEquals(stale.undos, inSync.undos)
        assertEquals(state("5K"), restarted(inSync.follow(state("5K"))).setup)
    }

    private val hostile = MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, "121100").sidc

    // The 1K list with enemy favourites that say [label].
    private fun favourites(label: String) =
        Setup(state("1K").orbat, mapOf(Identity.HOSTILE to Palette.parse("$hostile|$label", Identity.HOSTILE, Palette(emptyList()))), null)

    @Test
    fun `favourites count as one change for each side`() {
        assertEquals(0, draft.changes(state("1K")))
        assertEquals(1, draft.changes(state("2K")), "the ORBAT")
        val jalka = draft.edit(favourites("Jalka"))
        assertEquals(1, jalka.changes(state("1K")), "one side's favourites")
        assertEquals(0, jalka.changes(favourites("Jalka")))
        assertEquals(1, jalka.changes(favourites("Ratsu")))
        val both = Setup(state("2K").orbat, favourites("Jalka").palettes + (Identity.FRIEND to Palette.DEFAULT_FRIENDLY), null)
        assertEquals(3, draft.edit(both).changes(state("1K")))
        assertTrue(jalka.follow(favourites("Jalka")).synced, "a publish of the draft is the list in use")
        assertEquals(favourites("Ratsu"), jalka.follow(favourites("Jalka")).follow(favourites("Ratsu")).setup, "then it follows")
    }

    @Test
    fun `stale hours are one change and one undo step, kept to the publish`() {
        val week = draft.edit(state("1K").copy(staleHours = 168))
        assertEquals(1, week.changes(state("1K")))
        assertEquals(0, week.changes(state("1K").copy(staleHours = 168)))
        assertEquals(2, week.edit(state("2K").copy(staleHours = 168)).changes(state("1K")), "and the ORBAT")
        assertEquals(STALE_HOURS_DEFAULT, week.undo()?.setup?.staleHours)
        assertSameDraft(week, Draft.parse(week.format()))
        assertEquals(168, week.toPublish(accepted, null, 300, "OMEGA", "new12345")?.staleHours)
        assertSame(week, week.edit(state("1K").copy(meta = accepted.meta, staleHours = 168)), "a meta is not an edit")
        assertEquals(168, Draft(5, accepted.copy(staleHours = 168)).setup.staleHours, "nor is it lost with the meta")
    }

    @Test
    fun `usual targets are one change, kept to the publish`() {
        val targets = SendTo.parse("*|feed|OBS", state("1K").orbat)!!
        val sending = draft.edit(state("1K").copy(sendTo = targets))
        assertEquals(1, sending.changes(state("1K")))
        assertEquals(0, sending.changes(state("1K").copy(sendTo = targets)))
        assertSameDraft(sending, Draft.parse(sending.format()))
        assertEquals(targets, sending.toPublish(accepted, null, 300, "OMEGA", "new12345")?.sendTo)
    }

    @Test
    fun `feeds to follow are one change, kept to the publish, and a synced draft takes another admin's`() {
        val feeds = FeedsToFollow.parse("*|RECON", state("1K").orbat, emptySet())!!
        val following = draft.edit(state("1K").copy(feeds = feeds))
        assertEquals(1, following.changes(state("1K")))
        assertEquals(0, following.changes(state("1K").copy(feeds = feeds)))
        assertSameDraft(following, Draft.parse(following.format()))
        assertEquals(feeds, following.toPublish(accepted, null, 300, "OMEGA", "new12345")?.feeds)
        val synced = draft.follow(state("1K"))
        assertEquals(feeds, synced.follow(state("1K").copy(feeds = feeds)).setup.feeds, "not lost at the next publish")
    }

    @Test
    fun `a plugin setting is one change and one undo step, kept to the publish, and a synced draft takes another admin's`() {
        val drones = "fi.example.atak.drones"
        val on = PluginSettings.NONE.with(drones, "quotas", "on")
        val configured = draft.edit(state("1K").copy(plugins = on))
        assertEquals(1, configured.changes(state("1K")))
        assertEquals(0, configured.changes(state("1K").copy(plugins = on)))
        assertEquals(1, configured.changes(state("1K").copy(plugins = on.with(drones, "quotas", "off"))), "another value")
        assertEquals(2, configured.edit(state("2K").copy(plugins = on)).changes(state("1K")), "and the ORBAT")
        assertEquals(PluginSettings.NONE, configured.undo()?.setup?.plugins)
        assertSameDraft(configured, Draft.parse(configured.format()))
        assertEquals(on, configured.toPublish(accepted, null, 300, "OMEGA", "new12345")?.plugins)
        val synced = draft.follow(state("1K"))
        assertEquals(on, synced.follow(state("1K").copy(plugins = on)).setup.plugins, "not lost at the next publish")
        assertEquals(on, Draft(5, accepted.copy(plugins = on)).setup.plugins, "nor with the meta")
    }

    @Test
    fun `a publish is one version past every known setup and keeps the setup id`() {
        val edited = draft.edit(state("2K"))
        val server = Setup(state("3K").orbat, emptyMap(), SetupMeta(9, 200, "PAPA", "zz12cd34"))
        val next = edited.toPublish(accepted, server, 300, "OMEGA", "new12345")
        assertEquals(SetupMeta(10, 300, "OMEGA", "zz12cd34"), next?.meta)
        assertEquals(state("2K").orbat.format(), next?.orbat?.format(), "the draft's content")
        val elsewhere = edited.toPublish(Setup.BUILT_IN, null, 300, "OMEGA", "new12345")?.meta
        assertEquals(SetupMeta(6, 300, "OMEGA", "new12345"), elsewhere, "a server with no setup is another operation")
        val first = Draft(0, Setup.BUILT_IN)
        assertEquals(SetupMeta(1, 300, "OMEGA", "new12345"), first.toPublish(Setup.BUILT_IN, null, 300, "OMEGA", "new12345")?.meta)
        assertEquals(Setup.BUILT_IN.canonical(), first.toPublish(Setup.BUILT_IN, null, 300, "OMEGA", "new12345")?.canonical())
    }

    @Test
    fun `a publish never builds on a setup that phones would refuse`() {
        fun server(version: Long) = Setup(state("3K").orbat, emptyMap(), SetupMeta(version, 200, "PAPA", "zz12cd34"))

        fun Draft.next(
            inUse: Setup,
            newest: Setup,
        ) = toPublish(inUse, newest, 300, "OMEGA", "new12345")
        val edited = draft.edit(state("2K"))
        val furthest = edited.next(accepted, server(1004))
        assertEquals(1005L, furthest?.meta?.version, "phones on version 5 take up to 1005")
        assertEquals(Decision.Accept(furthest!!), SetupInbox.decide(furthest, accepted))
        assertNull(edited.next(accepted, server(1005)), "1006 is too far ahead")
        assertNull(edited.next(accepted, server(SetupMeta.MAX_NUMBER)), "and the last version has no next")
        // Before its first setup, a device takes any version: only the last one has no next.
        val fresh = Draft(0, Setup.BUILT_IN)
        assertEquals(1006L, fresh.next(Setup.BUILT_IN, server(1005))?.meta?.version)
        assertEquals(SetupMeta.MAX_NUMBER, fresh.next(Setup.BUILT_IN, server(SetupMeta.MAX_NUMBER - 1))?.meta?.version)
        assertNull(fresh.next(Setup.BUILT_IN, server(SetupMeta.MAX_NUMBER)))
    }

    @Test
    fun `a callsign becomes a publisher label`() {
        assertEquals("OMEGA 1", SetupMeta.publisherOf(" OMEGA 1 "))
        assertEquals("OMEGA", SetupMeta.publisherOf("OM|EGA"))
        assertEquals("Jääkäri", SetupMeta.publisherOf("Jää\u200Ekäri\uD83D\uDE00"))
        assertEquals("A".repeat(24), SetupMeta.publisherOf("A".repeat(30)))
        assertEquals("ODMain", SetupMeta.publisherOf(null))
        assertEquals("ODMain", SetupMeta.publisherOf("|\t"))
    }

    @Test
    fun `text that is not exactly a draft is refused`() {
        val body = draft.edit(state("2K")).format().substringAfter('\n')
        listOf(
            null,
            "",
            "x".repeat((Draft.MAX_UNDO + 1) * Setup.MAX_TEXT + 1),
            "2|5|ab12cd34\n$body", // an unknown format
            "1|05|ab12cd34\n$body",
            "1|5|AB12CD34\n$body",
            "1|5\n$body",
            "1|5|ab12cd34|S\n$body", // an unknown in-use mark
            "1|5|ab12cd34|s|\n$body",
            "1|5|ab12cd34", // no setup
            "1|5|ab12cd34\n${accepted.format()}", // a meta line before the first setup
            "1|5|ab12cd34\n$body\nx|y", // a skipped line
            "1|5|ab12cd34\n" + List(Draft.MAX_UNDO + 2) { state("1K").format() }.joinToString("\n"), // too many steps
        ).forEach { assertNull(Draft.parse(it), it?.take(40)) }
    }

    @Test
    fun `a draft is only made from valid fields`() {
        assertFailsWith<IllegalArgumentException> { Draft(-1, accepted) }
    }
}
