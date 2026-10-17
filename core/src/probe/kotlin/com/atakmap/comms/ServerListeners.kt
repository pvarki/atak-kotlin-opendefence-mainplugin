package com.atakmap.comms

// Stand-ins for ATAK's server listeners, under main.jar's names: ATAK hands each of them a server's Bundle, its stored
// passwords included. Each probe below implements or extends one, and its class rule refuses it.
class CotServiceRemote {
    interface OutputsChangedListener {
        fun onCotOutputUpdated(data: Any?)

        fun onCotOutputRemoved(data: Any?)
    }

    interface ConnectionListener {
        fun onCotServiceConnected(data: Any?)

        fun onCotServiceDisconnected()
    }
}

open class CotStreamListener {
    open fun onCotOutputUpdated(data: Any?) = Unit
}

object OutputsListenerProbe : CotServiceRemote.OutputsChangedListener {
    override fun onCotOutputUpdated(data: Any?) = Unit

    override fun onCotOutputRemoved(data: Any?) = Unit
}

object ConnectionListenerProbe : CotServiceRemote.ConnectionListener {
    override fun onCotServiceConnected(data: Any?) = Unit

    override fun onCotServiceDisconnected() = Unit
}

object StreamListenerProbe : CotStreamListener()
