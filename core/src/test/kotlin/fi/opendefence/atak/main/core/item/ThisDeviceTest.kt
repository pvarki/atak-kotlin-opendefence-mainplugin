package fi.opendefence.atak.main.core.item

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ThisDeviceTest {
    private val device = "ANDROID-0a1b2c3d4e5f"

    @Test
    fun `a uid is this device when it equals the device's uid`() {
        assertTrue(isThisDevice(device, device))
        assertFalse(isThisDevice("ANDROID-ffffffffffff", device), "another device")
        assertFalse(isThisDevice("android-0a1b2c3d4e5f", device), "a uid is case sensitive")
    }

    @Test
    fun `nothing is this device while either side is not given`() {
        assertFalse(isThisDevice(null, device), "no claim")
        assertFalse(isThisDevice(device, null), "this device unknown")
        assertFalse(isThisDevice(null, null), "nothing known on either side")
    }

    @Test
    fun `a device uid that is no uid is never matched`() {
        assertFalse(isThisDevice("", ""), "an empty device")
        assertFalse(isThisDevice("a b", "a b"), "a device with a space")
        assertFalse(isThisDevice("a".repeat(65), "a".repeat(65)), "a device over 64 characters")
    }
}
