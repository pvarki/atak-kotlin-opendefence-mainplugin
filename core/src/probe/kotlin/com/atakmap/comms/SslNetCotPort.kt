package com.atakmap.comms

// A stand-in for ATAK's SslNetCotPort, under its name: each setter changes an API port for every TAK server connection
// in ATAK. It declares the members and calls nothing: each probe makes one call.
class SslNetCotPort {
    fun setSecureServerApiPort(port: Int): Int = port

    fun setUnsecureServerApiPort(port: Int): Int = port

    fun setCertEnrollmentApiPort(port: Int): Int = port
}
