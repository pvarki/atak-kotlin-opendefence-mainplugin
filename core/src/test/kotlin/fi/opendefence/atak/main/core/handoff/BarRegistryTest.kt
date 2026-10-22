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
    private val registry = BarRegistry({ now }, { nextId() }, NONCE, setOf(INBOX)) { it in atak }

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

    @Test
    fun `refuses an icon ATAK holds no picture for`() {
        assertEquals(Verdict.UNKNOWN, registry.offer(button(icon = "fi.example.atak.chat.gone")))
        assertEquals(emptyList(), registry.buttons)
        atak += "fi.example.atak.chat.gone"
        assertEquals(Verdict.TAKEN, registry.offer(button(icon = "fi.example.atak.chat.gone")), "once ATAK holds it")
    }

    @Test
    fun `at most two buttons, one per provider, and further offers refused`() {
        val chat = button()
        assertEquals(Verdict.TAKEN, registry.offer(chat))
        assertEquals(Verdict.FULL, registry.offer(button(topic = "second", label = "Second")), "one per provider")
        assertEquals(Verdict.TAKEN, registry.offer(voice))
        val third = button(provider = "fi.example.atak.third", label = "Third")
        assertEquals(Verdict.FULL, registry.offer(third))
        assertEquals(listOf(chat, voice), registry.buttons.map { it.offer })
        registry.withdraw(Withdraw(chat.provider))
        assertEquals(Verdict.TAKEN, registry.offer(third), "room again after a WITHDRAW")
        assertEquals(listOf(third, voice), registry.buttons.map { it.offer }, "by provider id, not the order they came")
        assertEquals(2, BarRegistry.MAX_BUTTONS)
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
