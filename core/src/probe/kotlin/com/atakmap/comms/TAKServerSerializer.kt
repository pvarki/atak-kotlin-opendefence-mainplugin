package com.atakmap.comms

// A stand-in for ATAK's TAKServerSerializer, under its name: it writes clientPassword and caPassword to JSON. It declares
// the member and calls nothing: its own name is what the class rule refuses.
open class TAKServerSerializer {
    fun writeJSON(json: Any): Boolean = json === this
}
