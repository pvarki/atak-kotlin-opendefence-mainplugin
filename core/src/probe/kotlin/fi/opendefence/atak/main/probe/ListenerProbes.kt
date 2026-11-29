package fi.opendefence.atak.main.probe

import com.atakmap.android.importexport.ImportExportMapComponent
import com.atakmap.comms.CotServiceRemote
import com.atakmap.comms.CotStreamListener

// A class that implements or extends one of the listeners ATAK hands every TAK server's Bundle: one subtype rule each.
object OutputsListenerProbe : CotServiceRemote.OutputsChangedListener {
    override fun onCotOutputUpdated(data: Any?) = Unit

    override fun onCotOutputRemoved(data: Any?) = Unit
}

object ConnectionListenerProbe : CotServiceRemote.ConnectionListener {
    override fun onCotServiceConnected(data: Any?) = Unit

    override fun onCotServiceDisconnected() = Unit
}

object StreamListenerProbe : CotStreamListener()

// Refers to ATAK's own class that implements a listener: a subtype rule refuses implementers, never references.
object ListenerReferenceProbe {
    fun probe(component: Any): Boolean = component is ImportExportMapComponent
}
