package com.atakmap.android.importexport

import com.atakmap.comms.CotServiceRemote

// A stand-in for one of ATAK's own classes that implement a listener (ImportExportMapComponent does, and a plugin calls
// it): the subtype rule refuses the class itself, and ListenerReferenceProbe, which only refers to it, passes.
open class ImportExportMapComponent : CotServiceRemote.ConnectionListener {
    override fun onCotServiceConnected(data: Any?) = Unit

    override fun onCotServiceDisconnected() = Unit
}
