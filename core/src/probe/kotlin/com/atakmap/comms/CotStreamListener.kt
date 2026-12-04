package com.atakmap.comms

// A stand-in for ATAK's CotStreamListener, under its name, the third listener ATAK hands every TAK server's Bundle.
open class CotStreamListener {
    open fun onCotOutputUpdated(data: Any?) = Unit
}
