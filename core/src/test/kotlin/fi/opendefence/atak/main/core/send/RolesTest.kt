package fi.opendefence.atak.main.core.send

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RolesTest {
    private val phones = (1..80).map { "ANDROID-$it" }

    @Test
    fun `a first send reaches the first 64 online`() {
        assertEquals(phones.take(Roles.MAX_RECIPIENTS), Roles.recipients(phones))
        assertEquals(phones.take(3), Roles.recipients(phones.take(3)))
        assertEquals(emptyList(), Roles.recipients(emptyList()))
    }

    @Test
    fun `a later send keeps those it went to before, and adds others up to 64 with them`() {
        val before = listOf("ANDROID-70", "ANDROID-2", "GONE-1")
        val to = Roles.recipients(phones, before)
        assertEquals(listOf("ANDROID-2", "ANDROID-70"), to.take(2), "those still online, in their order")
        assertEquals(Roles.MAX_RECIPIENTS - before.size, to.size - 2)
        assertTrue("GONE-1" !in to, "a phone no longer online is not sent to")
    }

    @Test
    fun `with 64 sent to before, only those still online get it again`() {
        val before = phones.drop(16)
        assertEquals(phones.drop(16), Roles.recipients(phones, before))
        assertEquals(phones.drop(16).take(10), Roles.recipients(phones.drop(16).take(10), before + "more"), "never a negative room")
    }

    @Test
    fun `a contact is reachable when well formed, not this phone, and seen lately`() {
        assertTrue(Roles.isReachable("ANDROID-1", "ANDROID-0", current = true))
        assertTrue(Roles.isReachable("ANDROID-1", null, current = true))
        assertFalse(Roles.isReachable("ANDROID-0", "ANDROID-0", current = true), "this phone")
        assertFalse(Roles.isReachable("ANDROID-1", "ANDROID-0", current = false), "not seen lately")
        assertFalse(Roles.isReachable("bad uid", "ANDROID-0", current = true), "a malformed uid")
    }
}
