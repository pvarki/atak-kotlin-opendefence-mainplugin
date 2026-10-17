package com.atakmap.comms

// A stand-in for ATAK's SslNetCotPort, under main.jar's name: its setters change the API port for every connection in
// ATAK. Refused itself by [all], which calls each of them; the probes below call one each.
object SslNetCotPort {
    fun setSecureServerApiPort(port: Int): Int = port

    fun setUnsecureServerApiPort(port: Int): Int = port

    fun setCertEnrollmentApiPort(port: Int): Int = port

    fun all(port: Int): Int = setSecureServerApiPort(port) + setUnsecureServerApiPort(port) + setCertEnrollmentApiPort(port)
}

object SecureApiPortProbe {
    fun probe() = SslNetCotPort.setSecureServerApiPort(1)
}

object UnsecureApiPortProbe {
    fun probe() = SslNetCotPort.setUnsecureServerApiPort(1)
}

object EnrollmentApiPortProbe {
    fun probe() = SslNetCotPort.setCertEnrollmentApiPort(1)
}
