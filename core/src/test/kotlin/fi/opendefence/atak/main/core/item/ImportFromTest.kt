package fi.opendefence.atak.main.core.item

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ImportFromTest {
    @Test
    fun `this device's own dispatch and restores are local, anything else came from the network`() {
        listOf("internal", "StateSaver", "MissionPackage").forEach { assertFalse(ImportFrom.isNetwork(it, "ANDROID-1"), it) }
        assertTrue(ImportFrom.isNetwork("ANDROID-1", "ANDROID-1"), "a copy carries its event's uid")
        assertTrue(ImportFrom.isNetwork("DataSync", "u-1"))
        assertTrue(ImportFrom.isNetwork(null, "u-1"))
    }

    @Test
    fun `a peer's mark named like a local source still came from the network`() {
        listOf("internal", "StateSaver", "MissionPackage").forEach { assertTrue(ImportFrom.isNetwork(it, it), it) }
    }

    @Test
    fun `a save with no from or a local one is a change here, an import's save from the network never is`() {
        assertTrue(ImportFrom.isLocalSave(null, "u-1"), "ATAK's details save with no from")
        listOf("internal", "StateSaver", "MissionPackage").forEach { assertTrue(ImportFrom.isLocalSave(it, "u-1"), it) }
        assertFalse(ImportFrom.isLocalSave("u-1", "u-1"), "the save of a copy from the network")
        assertFalse(ImportFrom.isLocalSave("DataSync", "u-1"), "a catch-up's save")
        assertFalse(ImportFrom.isLocalSave("internal", "internal"), "a peer's mark named like a local source")
    }

    @Test
    fun `only Data Sync's own import is a catch-up, never a peer's mark with uid DataSync`() {
        assertTrue(ImportFrom.isCatchUp("DataSync", "u-1"))
        assertFalse(ImportFrom.isCatchUp("DataSync", "DataSync"))
        assertFalse(ImportFrom.isCatchUp("u-1", "u-1"))
        assertFalse(ImportFrom.isCatchUp(null, "u-1"))
    }

    @Test
    fun `only ATAK's own put back is a restore, never a copy from the network, nor a peer's mark with uid StateSaver`() {
        assertTrue(ImportFrom.isRestore("StateSaver", "u-1"))
        assertFalse(ImportFrom.isNetwork("StateSaver", "u-1"), "a restore never arrives")
        assertFalse(ImportFrom.isRestore("u-1", "u-1"), "a move sent after the restart: from the network")
        assertTrue(ImportFrom.isNetwork("u-1", "u-1"))
        assertFalse(ImportFrom.isRestore("StateSaver", "StateSaver"))
        listOf("internal", "MissionPackage", "DataSync", null).forEach { assertFalse(ImportFrom.isRestore(it, "u-1"), "$it") }
    }
}
