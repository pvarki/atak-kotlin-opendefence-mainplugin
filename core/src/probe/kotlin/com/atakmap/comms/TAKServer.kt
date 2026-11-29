package com.atakmap.comms

// A stand-in for ATAK's TAKServer, under its name: its members hand out the stored password of a TAK server (getPassword)
// and the server's own Bundle, which holds that password and the passwords of its client certificate and truststore
// (getData). It declares the members and calls nothing: each probe makes one call.
class TAKServer {
    fun getPassword(): String = ""

    fun getData(): Any = this
}
