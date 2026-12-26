package fi.opendefence.atak.main.core.handoff

import fi.opendefence.atak.main.core.item.Topic
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val KEY = "6b".repeat(16)
private val OTHER = "7c".repeat(16)
private val NONCE = "5a".repeat(16)
private const val INBOX = "fi.opendefence.atak.main.inbox"

// Messages that echo this start's nonce; the nonce's own tests pass it explicitly.
private fun BarRegistry.offer(offer: BarOffer) = offer(offer, NONCE)

private fun BarRegistry.withdraw(withdraw: Withdraw) = withdraw(withdraw, NONCE)

private fun BarRegistry.badge(badge: BarBadge) = badge(badge, NONCE)

class BarRegistryTest {
    private var now = 1_000L
    private var issued = 0
    private var nextId: () -> String = { "%032x".format(Locale.ROOT, ++issued) }

    // The toolbar items ATAK holds a picture for.
    private val atak = mutableSetOf("fi.example.atak.chat", "fi.example.atak.voice.bar", "fi.example.atak.third", INBOX)

    // How many buttons the bar has room for, beside the count's cap.
    private var room = Int.MAX_VALUE
    private val registry = BarRegistry({ now }, { nextId() }, NONCE, setOf(INBOX), fits = { it.size <= room }) { it in atak }

    private fun button(
        provider: String = "fi.example.atak.chat",
        topic: String = "chat",
        label: String = "Chat",
        labelFi: String? = null,
        icon: String = provider,
        version: Int = 1,
        key: String = KEY,
    ) = BarOffer(provider, Topic(topic), label, labelFi, "Chatter", icon, version, "1.0.0", key)

    private val voice = button(provider = "fi.example.atak.voice", label = "Voice", icon = "fi.example.atak.voice.bar")

    private fun badge(
        count: Int,
        offer: BarOffer = button(),
    ) = BarBadge(offer.provider, offer.topic, count)

    @Test
    fun `takes buttons ordered by provider id, repeats free, and withdraws one topic or all`() {
        val chat = button()
        assertEquals(Verdict.TAKEN, registry.offer(voice))
        assertEquals(Verdict.TAKEN, registry.offer(chat))
        assertEquals(Verdict.TAKEN, registry.offer(chat), "a repeat")
        assertEquals(listOf(BarButton(chat), BarButton(voice)), registry.buttons)
        registry.withdraw(Withdraw(voice.provider, Topic("other")))
        assertEquals(2, registry.buttons.size, "another topic")
        registry.withdraw(Withdraw(voice.provider, voice.topic))
        assertEquals(listOf(BarButton(chat)), registry.buttons)
        registry.withdraw(Withdraw(chat.provider))
        assertEquals(emptyList(), registry.buttons)
        assertEquals(Verdict.TAKEN, registry.offer(chat.copy(label = "Changed")), "after WITHDRAW the topic is free")
    }

    @Test
    fun `offers, withdrawals and badges without this start's nonce are forged, before any limit`() {
        val chat = button()
        assertEquals(Verdict.FORGED, registry.offer(chat, null), "no nonce")
        assertEquals(Verdict.FORGED, registry.offer(chat, OTHER), "another nonce")
        assertEquals(Verdict.FORGED, registry.offer(chat.copy(label = "Inbox"), OTHER), "forged, so not even reserved")
        val flood =
            (1..BarRegistry.MAX_OFFERS_PER_MINUTE + 1).map { button(topic = "t$it") } +
                (1..20).map { button(provider = "fi.example.p$it") }
        flood.forEach { assertEquals(Verdict.FORGED, registry.offer(it, OTHER)) }
        assertEquals(emptyList(), registry.buttons)
        assertEquals(Verdict.TAKEN, registry.offer(chat), "the forged offers took no room or rate")
        assertEquals(Verdict.FORGED, registry.withdraw(Withdraw(chat.provider), null))
        assertEquals(Verdict.FORGED, registry.badge(badge(5), OTHER))
        assertEquals(listOf(BarButton(chat)), registry.buttons, "a forged WITHDRAW hides nothing, a forged badge counts nothing")
        val restarted = BarRegistry({ now }, { nextId() }, OTHER, emptySet()) { true }
        assertEquals(Verdict.FORGED, restarted.offer(chat, NONCE), "after a restart the nonce of the run before is forged")
        assertFailsWith<IllegalArgumentException> { BarRegistry({ now }, { nextId() }, "x", emptySet()) { true } }
    }

    @Test
    fun `refuses a label that reads as ODMain's own, in either language, and ODMain's own icons`() {
        listOf(
            button(label = "Inbox"),
            button(label = "Fr1endly"),
            button(label = "Chat", labelFi = "Havainnot"),
            button(label = "Ο.D.Main"), // a Greek capital omicron
            button(provider = "fi.opendefence.atak.main", icon = INBOX),
        ).forEach { assertEquals(Verdict.RESERVED, registry.offer(it), it.toString()) }
        assertEquals(emptyList(), registry.buttons)
        assertEquals(Verdict.TAKEN, registry.offer(button(label = "Inboxes")))
    }

    // Calls look whenever nextLook says, as `:app` does, until nothing is held: the waits it took and the refusals.
    private fun lookUntilDone(): Pair<List<Long>, Int> {
        val waits = mutableListOf<Long>()
        var refused = 0
        while (true) {
            val wait = registry.nextLook() ?: return waits to refused
            waits += wait
            now += wait
            refused += registry.look()
        }
    }

    @Test
    fun `holds an offer whose icon ATAK holds no picture for yet, and shows it as soon as ATAK does`() {
        val late = button(icon = "fi.example.atak.chat.late")
        assertNull(registry.nextLook(), "nothing held")
        assertEquals(Verdict.HELD, registry.offer(late), "held, not refused")
        assertEquals(emptyList(), registry.buttons, "not on the bar yet")
        assertEquals(0L, registry.nextLook(), "the next main-loop turn")
        assertEquals(0, registry.look())
        assertEquals(0L, registry.nextLook(), "and the one after")
        atak += late.icon // ATAK adds the provider's toolbar item a turn after its offer
        assertEquals(0, registry.look())
        assertEquals(listOf(BarButton(late)), registry.buttons, "shown at the look that finds the picture")
        assertNull(registry.nextLook(), "nothing held any more")
        assertEquals(Verdict.TAKEN, registry.offer(late), "a repeat of a button shown")
    }

    @Test
    fun `refuses a held offer only when its wait ends without the picture`() {
        assertEquals(Verdict.HELD, registry.offer(button(icon = "fi.example.atak.chat.gone")))
        val start = now
        val (waits, refused) = lookUntilDone()
        assertEquals(listOf(0L, 0L, 250L, 750L, 2_000L), waits, "two turns, then 250 ms, 1 s and 3 s after the offer")
        assertEquals(BarRegistry.HOLD_MS, now - start)
        assertEquals(1, refused, "one refusal, of an icon ATAK lacks, as the window ends")
        assertEquals(emptyList(), registry.buttons)
        assertEquals(3_000L, BarRegistry.HOLD_MS)
        atak += "fi.example.atak.chat.gone"
        assertEquals(Verdict.TAKEN, registry.offer(button(icon = "fi.example.atak.chat.gone")), "a later offer, once ATAK holds it")
    }

    @Test
    fun `a picture found late shows the button, and a look that comes late ends the wait after the looks due`() {
        val late = button(icon = "fi.example.atak.chat.late")
        registry.offer(late)
        now += BarRegistry.HOLD_MS - 1
        assertEquals(0, registry.look(), "still within the window")
        atak += late.icon
        now += 1
        assertEquals(0, registry.look(), "found at the last look")
        assertEquals(listOf(BarButton(late)), registry.buttons)
        registry.withdraw(Withdraw(late.provider))
        atak -= late.icon
        registry.offer(late)
        now += 60_000 // a timer that fired late
        assertEquals(0, registry.look(), "one look, of five")
        assertEquals(listOf(0L, 0L, 0L, 0L) to 1, lookUntilDone(), "the other four on the next turns, then refused")
    }

    @Test
    fun `after a stall before the first look, the looks catch up and find a picture ATAK adds behind it`() {
        val late = button(icon = "fi.example.atak.chat.late")
        assertEquals(Verdict.HELD, registry.offer(late))
        now += 3_500 // ATAK's main loop stalls past the window before the first look
        assertEquals(0, registry.look(), "the first look, late, refuses nothing")
        assertEquals(0L, registry.nextLook(), "the looks due meanwhile follow on the next turns")
        assertEquals(0, registry.look())
        atak += late.icon // ATAK takes the toolbar item in on a turn it queued during the stall
        assertEquals(0, registry.look())
        assertEquals(listOf(BarButton(late)), registry.buttons, "shown at a catch-up look")
        assertNull(registry.nextLook())
    }

    @Test
    fun `a repeat of a held offer is free, looks again at once, and keeps its window`() {
        val late = button(icon = "fi.example.atak.chat.late")
        registry.offer(late)
        repeat(BarRegistry.MAX_OFFERS_PER_MINUTE + 1) { assertEquals(Verdict.HELD, registry.offer(late), "free") }
        now += BarRegistry.HOLD_MS
        assertEquals(Verdict.HELD, registry.offer(late), "a repeat does not start the wait again")
        assertEquals(listOf(0L, 0L, 0L, 0L, 0L) to 1, lookUntilDone(), "every look due now, none later")
        assertEquals(Verdict.HELD, registry.offer(late))
        atak += late.icon
        assertEquals(Verdict.TAKEN, registry.offer(late), "shown at the repeat that finds the picture")
        assertEquals(listOf(BarButton(late)), registry.buttons)
        assertNull(registry.nextLook())
    }

    @Test
    fun `a held offer takes its place under the limits, so it never pushes a live button off`() {
        val chat = button()
        val late = voice.copy(icon = "fi.example.atak.voice.late")
        val third = button(provider = "fi.example.atak.third", label = "Third")
        room = 2
        assertEquals(Verdict.HELD, registry.offer(late))
        assertEquals(Verdict.TAKEN, registry.offer(chat))
        assertEquals(Verdict.ROOM, registry.offer(third), "one live and one held are two")
        assertEquals(Verdict.SECOND, registry.offer(button(topic = "second", label = "Second")), "one per provider")
        atak += late.icon
        registry.look()
        assertEquals(listOf(chat, late), registry.buttons.map { it.offer })
        assertEquals(Verdict.ROOM, registry.offer(third.copy(icon = "fi.example.atak.third.late")), "none held past the caps")
        assertNull(registry.nextLook())
    }

    @Test
    fun `a BAR_WITHDRAW or a newer offer of its provider drops a held offer, a forged one nothing`() {
        val late = voice.copy(icon = "fi.example.atak.voice.late")
        registry.offer(late)
        assertEquals(Verdict.FORGED, registry.withdraw(Withdraw(late.provider), OTHER))
        assertEquals(Verdict.FORGED, registry.offer(voice, OTHER))
        assertEquals(0L, registry.nextLook(), "still held")
        registry.withdraw(Withdraw(late.provider, late.topic))
        assertNull(registry.nextLook(), "withdrawn")
        atak += late.icon
        assertEquals(0, registry.look())
        assertEquals(emptyList(), registry.buttons, "never shown")
        atak -= late.icon
        registry.offer(late)
        val renamed = late.copy(label = "Talk")
        assertEquals(Verdict.HELD, registry.offer(renamed), "a newer offer of the button is no claim: it takes the place")
        val other = voice.copy(topic = Topic("other"))
        assertEquals(Verdict.TAKEN, registry.offer(other), "a newer offer of another topic, with a picture")
        assertNull(registry.nextLook(), "the held one went")
        atak += late.icon
        registry.look()
        assertEquals(listOf(other), registry.buttons.map { it.offer })
        registry.withdraw(Withdraw(voice.provider))
        atak -= late.icon
        registry.offer(late)
        assertEquals(Verdict.RESERVED, registry.offer(late.copy(topic = Topic("x"), label = "Inbox")))
        assertEquals(0L, registry.nextLook(), "a refused offer drops nothing")
    }

    @Test
    fun `a held offer keeps its badge for when it shows, and takes no tap`() {
        val late = button(icon = "fi.example.atak.chat.late")
        registry.offer(late)
        assertEquals(Verdict.TAKEN, registry.badge(badge(3, late)))
        assertNull(registry.tap(late.id), "not on the bar")
        atak += late.icon
        registry.look()
        assertEquals(listOf(BarButton(late, 3)), registry.buttons)
        assertNotNull(registry.tap(late.id))
    }

    @Test
    fun `at most five buttons, one per provider, and further offers refused`() {
        val chat = button()
        assertEquals(Verdict.TAKEN, registry.offer(chat))
        assertEquals(Verdict.SECOND, registry.offer(button(topic = "second", label = "Second")), "one per provider")
        val others = ('a'..'d').map { button(provider = "fi.example.atak.p$it", label = "P$it").also { atak += it.icon } }
        others.forEach { assertEquals(Verdict.TAKEN, registry.offer(it)) }
        val sixth = button(provider = "fi.example.atak.third", label = "Third")
        assertEquals(Verdict.FULL, registry.offer(sixth))
        assertEquals(listOf(chat) + others, registry.buttons.map { it.offer })
        registry.withdraw(Withdraw(chat.provider))
        assertEquals(Verdict.TAKEN, registry.offer(sixth), "room again after a WITHDRAW")
        assertEquals(others + sixth, registry.buttons.map { it.offer }, "by provider id, not the order they came")
        assertEquals(5, BarRegistry.MAX_BUTTONS)
    }

    @Test
    fun `an offer the bar has no room for is refused, and a trim refuses the newest till the rest fit`() {
        val chat = button()
        val third = button(provider = "fi.example.atak.third", label = "Third")
        registry.offer(voice)
        registry.offer(chat)
        room = 2
        assertEquals(Verdict.ROOM, registry.offer(third), "no room left")
        assertEquals(Verdict.TAKEN, registry.offer(chat), "a repeat of a button held is free")
        room = 1
        assertEquals(listOf(chat.provider), registry.trim(), "the newest goes")
        assertEquals(listOf(voice), registry.buttons.map { it.offer })
        assertEquals(emptyList(), registry.trim(), "the rest fits")
        room = 0
        assertEquals(listOf(voice.provider), registry.trim())
        assertEquals(emptyList(), registry.buttons)
    }

    @Test
    fun `the log names whose button the bar lacks and why, once for each provider and cause`() {
        val chat = button()
        val third = button(provider = "fi.example.atak.third", label = "Third")
        registry.offer(voice)
        registry.offer(chat)
        room = 2
        val roomless = registry.offer(third)
        assertEquals("fi.example.atak.third has no button on the bar: no room beside ATAK's corner", registry.missing(third, roomless))
        assertNull(registry.missing(third, registry.offer(third)), "named once")
        val second = button(topic = "second", label = "Second")
        assertEquals(
            "${chat.provider} has no button on the bar: it has another button there",
            registry.missing(second, registry.offer(second)),
        )
        room = Int.MAX_VALUE
        val others = ('a'..'c').map { button(provider = "fi.example.atak.p$it", label = "P$it").also { atak += it.icon } }
        others.forEach { registry.offer(it) }
        assertEquals(
            "fi.example.atak.third has no button on the bar: the bar has 5",
            registry.missing(third, registry.offer(third)),
            "another cause",
        )
        listOf(Verdict.TAKEN, Verdict.HELD, Verdict.FORGED, Verdict.RATE).forEach { assertNull(registry.missing(third, it), it.name) }
    }

    @Test
    fun `the log names at most so many providers and causes each start`() {
        repeat(
            BarRegistry.MAX_BUTTONS,
        ) { registry.offer(button(provider = "fi.example.atak.p$it", label = "P$it").also { atak += it.icon }) }
        val named =
            (0 until BarRegistry.MAX_NAMED + 3).count {
                now += 60_000L // a minute apart, past the rate's count of providers
                val late = button(provider = "fi.example.atak.late$it", label = "Late$it")
                registry.missing(late, registry.offer(late)) != null
            }
        assertEquals(BarRegistry.MAX_NAMED, named)
    }

    @Test
    fun `a button's labels and icon hold until withdrawn, and the rest updates in place`() {
        val chat = button(labelFi = "Keskustelu")
        registry.offer(chat)
        registry.badge(badge(4))
        listOf(
            chat.copy(label = "Talk"),
            chat.copy(labelFi = null),
            chat.copy(labelFi = "Puhe"),
            chat.copy(icon = "fi.example.atak.chat.other"),
        ).forEach { assertEquals(Verdict.CLAIMED, registry.offer(it), it.toString()) }
        val restarted = chat.copy(key = OTHER, appVersion = "1.0.1", app = "Chatter 2")
        assertEquals(Verdict.TAKEN, registry.offer(restarted), "a new key, as after a provider restart")
        assertEquals(listOf(BarButton(restarted, 4)), registry.buttons, "in place, with its badge")
    }

    @Test
    fun `more than ten new offers a minute from one provider are ignored for that minute`() {
        val chat = button()
        registry.offer(chat)
        val last = BarRegistry.MAX_OFFERS_PER_MINUTE - 1
        (1..last).forEach { assertEquals(Verdict.TAKEN, registry.offer(chat.copy(appVersion = "1.0.$it"))) }
        assertEquals(Verdict.RATE, registry.offer(chat.copy(appVersion = "2.0")))
        assertEquals(Verdict.DROPPED, registry.offer(chat.copy(appVersion = "2.1")), "reported once")
        assertEquals(Verdict.TAKEN, registry.offer(chat.copy(appVersion = "1.0.$last")), "a repeat is free")
        now += 60_000
        assertEquals(Verdict.TAKEN, registry.offer(chat.copy(appVersion = "2.1")), "a new minute")
    }

    @Test
    fun `offers outside the versions are refused, reported once a version`() {
        assertEquals(Verdict.VERSION, registry.offer(button(version = 2)))
        assertEquals(Verdict.DROPPED, registry.offer(button(version = 2, label = "Other")))
        assertEquals(Verdict.VERSION, registry.offer(button(version = 3)))
        assertEquals(emptyList(), registry.buttons)
    }

    @Test
    fun `badges count for a button held, and repeats are free`() {
        val chat = button()
        assertEquals(Verdict.ABSENT, registry.badge(badge(3)), "no button yet")
        registry.offer(chat)
        assertEquals(Verdict.TAKEN, registry.badge(badge(3)))
        assertEquals(3, registry.buttons.single().count)
        assertEquals(Verdict.ABSENT, registry.badge(badge(3, voice)))
        assertEquals(Verdict.ABSENT, registry.badge(BarBadge(chat.provider, Topic("other"), 3)))
        // The first count was one change; these are the rest of the minute's.
        (1 until BarRegistry.MAX_BADGES_PER_MINUTE).forEach { assertEquals(Verdict.TAKEN, registry.badge(badge(it % 2))) }
        assertEquals(Verdict.TAKEN, registry.badge(badge(1)), "the count it shows is free")
        assertEquals(Verdict.RATE, registry.badge(badge(9)))
        assertEquals(Verdict.DROPPED, registry.badge(badge(8)), "reported once")
        assertEquals(1, registry.buttons.single().count, "the count before the rate")
        now += 60_000
        assertEquals(Verdict.TAKEN, registry.badge(badge(8)))
        assertEquals(8, registry.buttons.single().count)
        registry.withdraw(Withdraw(chat.provider))
        registry.offer(chat)
        assertEquals(0, registry.buttons.single().count, "a button offered again has no badge until it is sent")
    }

    @Test
    fun `a tap goes to a live button with a fresh call, and nothing else`() {
        val chat = button()
        assertNull(registry.tap(chat.id), "not live")
        registry.offer(chat)
        val first = assertNotNull(registry.tap(chat.id))
        val second = assertNotNull(registry.tap(chat.id))
        assertEquals(chat, first.offer)
        assertNotEquals(first.call, second.call)
        assertTrue(HandoffApi.isToken(first.call))
        nextId = { "not a token" }
        assertNull(registry.tap(chat.id))
    }

    @Test
    fun `three taps in a row without an answer take the button off, and an offer brings it back`() {
        val chat = button()
        registry.offer(chat)
        registry.offer(voice)
        repeat(BarRegistry.MAX_MISSES) {
            assertNotNull(registry.tap(chat.id))
            assertFalse(registry.sweep(), "not due yet")
            now += BarRegistry.ANSWER_MS
        }
        assertTrue(registry.sweep(), "the third miss")
        assertEquals(listOf(voice), registry.buttons.map { it.offer }, "only the provider that missed")
        assertFalse(registry.sweep())
        assertEquals(Verdict.TAKEN, registry.offer(chat), "a later offer, as the answer to the menu's DISCOVER")
        assertNotNull(registry.tap(chat.id))
        now += BarRegistry.ANSWER_MS
        assertFalse(registry.sweep(), "a clean count")
        assertEquals(2, registry.buttons.size)
    }

    @Test
    fun `an answer within the time clears the count`() {
        val chat = button()
        registry.offer(chat)
        repeat(2) {
            registry.tap(chat.id)
            now += BarRegistry.ANSWER_MS
        }
        registry.tap(chat.id)
        now += 100
        assertEquals(Verdict.TAKEN, registry.offer(chat), "the answer to the tap's DISCOVER")
        now += BarRegistry.ANSWER_MS
        assertFalse(registry.sweep())
        repeat(2) {
            registry.tap(chat.id)
            now += BarRegistry.ANSWER_MS
        }
        registry.tap(chat.id)
        registry.badge(badge(1)) // a badge answers too
        now += BarRegistry.ANSWER_MS
        assertFalse(registry.sweep())
        assertEquals(1, registry.buttons.size)
    }

    @Test
    fun `a lost timer still counts the misses at the next tap`() {
        val chat = button()
        registry.offer(chat)
        repeat(BarRegistry.MAX_MISSES) {
            registry.tap(chat.id)
            now += BarRegistry.ANSWER_MS
        }
        assertNull(registry.tap(chat.id), "gone at the tap's own sweep")
        assertEquals(emptyList(), registry.buttons)
    }

    @Test
    fun `a tap on one button goes out when its sweep takes another off`() {
        val chat = button()
        registry.offer(chat)
        registry.offer(voice)
        repeat(BarRegistry.MAX_MISSES) {
            registry.tap(chat.id)
            now += BarRegistry.ANSWER_MS
        }
        val tap = assertNotNull(registry.tap(voice.id), "the third miss of another button falls due at this tap")
        assertEquals(voice, tap.offer)
        assertEquals(listOf(voice), registry.buttons.map { it.offer }, "only the button that missed went")
        now += 100
        registry.offer(voice) // the answer to the tap's DISCOVER
        now += BarRegistry.ANSWER_MS
        assertFalse(registry.sweep(), "the tap that went out was answered")
    }

    @Test
    fun `a forged or stray message answers no tap`() {
        val chat = button()
        registry.offer(chat)
        repeat(BarRegistry.MAX_MISSES) {
            registry.tap(chat.id)
            registry.offer(chat, OTHER)
            registry.badge(badge(1), null)
            registry.badge(badge(1, voice))
            now += BarRegistry.ANSWER_MS
        }
        assertTrue(registry.sweep())
    }
}
