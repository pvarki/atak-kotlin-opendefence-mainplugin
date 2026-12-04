package com.atakmap.comms.http

// A stand-in for ATAK 5.8's second TAK client, under its name: not a subtype of TakHttpClient, with the same
// redirect-following shortcuts. It declares the members and calls nothing; the probes reach them through Client2Probe.
open class TakHttpClient2 {
    fun get(url: String): String = url

    fun getGZip(
        url: String,
        type: String,
    ): String = url + type

    fun head(url: String): Boolean = url.isEmpty()
}
