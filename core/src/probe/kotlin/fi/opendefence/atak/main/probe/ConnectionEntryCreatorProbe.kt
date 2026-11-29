package fi.opendefence.atak.main.probe

import gov.tak.api.video.ConnectionEntry

object ConnectionEntryCreatorProbe {
    fun probe(): Any = ConnectionEntry.CREATOR
}
