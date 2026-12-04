package com.atakmap.comms

// A stand-in for ATAK's CotServiceRemote, under its name, with two of the listeners ATAK hands every TAK server's Bundle,
// its stored passwords included. The subtype rules refuse a class that implements one, and nothing that only refers to
// them.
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
