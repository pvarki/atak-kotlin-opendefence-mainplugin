package fi.opendefence.atak.main.core.item

/**
 * ATAK's `from` extra on a map item's import event: `internal` for this device's own dispatch, `StateSaver` and
 * `MissionPackage` for what it restores here, and `DataSync` for Data Sync's catch-up after offline time. A copy from
 * the network carries its event's own uid there, so a peer's mark whose uid is one of those names still came from the
 * network, and never passes as this device's own or as a catch-up. A restore of such a uid counts as from the network
 * too: an extra alert, never a missed one.
 */
object ImportFrom {
    /** The extra's key. */
    const val KEY = "from"

    /** Whether the import of [uid] with [from] came from the network, Data Sync's catch-up included. */
    fun isNetwork(
        from: String?,
        uid: String,
    ): Boolean = from == uid || from !in LOCAL

    /** Whether the import of [uid] with [from] is Data Sync's catch-up after offline time. */
    fun isCatchUp(
        from: String?,
        uid: String,
    ): Boolean = from == DATA_SYNC && uid != DATA_SYNC

    private val LOCAL = setOf("internal", "StateSaver", "MissionPackage")
    private const val DATA_SYNC = "DataSync"
}
