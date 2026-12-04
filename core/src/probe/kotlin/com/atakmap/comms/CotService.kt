package com.atakmap.comms

import java.io.File

// A stand-in for ATAK's CotService, under its name: the saved connection files hold the stored TAK server passwords, and
// its members read them or name them. It declares the members and calls nothing: each probe makes one call.
class CotService {
    fun loadCotStreamProperties(context: Any): List<Any> = listOf(context)

    fun getConnectionsDir(
        context: Any,
        type: String,
    ): File = File(context.toString(), type)

    fun getConnectionConfig(
        context: Any,
        type: String,
        connectString: String,
    ): File = File(context.toString(), type + connectString)
}
