package com.atakmap.comms

import java.io.File

// Stand-ins for ATAK's TAKServer, CommsMapComponent, CotService and TAKServerSerializer, under main.jar's names, with
// the members that hand out the stored TAK server passwords (JSONPreferenceControl's export has its own file). Each
// stand-in is refused by its own calls ([TAKServer.all], the probe functions) or, for the serializer, its class rule;
// each probe object below makes one call.
open class TAKServer {
    fun getPassword(): String = ""

    fun getData(): Any = this

    fun all(): Int = getPassword().length + getData().hashCode()
}

object CommsMapComponent {
    fun getAllPortsBundle(): Any = this

    fun probe(): Any = getAllPortsBundle()
}

object CotService {
    fun loadCotStreamProperties(context: Any): List<Any> = listOf(context)

    fun getConnectionsDir(
        context: Any,
        type: String,
    ): File = File(context.toString(), type)

    fun getConnectionConfig(
        context: Any,
        type: String,
        connectString: String,
    ): File = File(getConnectionsDir(context, type), connectString)

    fun probe(): List<Any> = loadCotStreamProperties(this)
}

open class TAKServerSerializer {
    fun writeJSON(json: Any): Boolean = json === this
}

object PasswordProbe {
    fun probe(server: TAKServer) = server.getPassword()
}

object ServerDataProbe {
    fun probe(server: TAKServer) = server.getData()
}

object ConnectionsDirProbe {
    fun probe(context: Any) = CotService.getConnectionsDir(context, "cot_streams")
}

object ConnectionConfigProbe {
    fun probe(
        context: Any,
        connectString: String,
    ) = CotService.getConnectionConfig(context, "cot_streams", connectString)
}
