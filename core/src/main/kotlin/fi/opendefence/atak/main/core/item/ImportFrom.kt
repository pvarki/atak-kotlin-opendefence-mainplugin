package fi.opendefence.atak.main.core.item

/**
 * ATAK's `from` extra on a map item's import event: `internal` for this device's own dispatch, `StateSaver` and
 * `MissionPackage` for what it restores here, and `DataSync` for Data Sync's catch-up after offline time. A copy from
 * the network carries its event's own uid there, so a peer's mark whose uid is one of those names still came from the
 * network, and never passes as this device's own, a catch-up or a restore. A restore of such a uid counts as from the
 * network too: an extra alert, never a missed one. ATAK fires the event once the import has changed the item, so the
 * item as ATAK restored it is read at its restore, before any copy from the network changes it.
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

    /** Whether the import of [uid] with [from] is ATAK putting back what it saved, at its start: never an arrival. */
    fun isRestore(
        from: String?,
        uid: String,
    ): Boolean = from == STATE_SAVER && uid != STATE_SAVER

    private const val STATE_SAVER = "StateSaver"
    private val LOCAL = setOf("internal", STATE_SAVER, "MissionPackage")
    private const val DATA_SYNC = "DataSync"
}
