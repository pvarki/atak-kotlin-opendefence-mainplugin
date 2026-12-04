package fi.opendefence.atak.main.probe

import com.atakmap.app.preferences.json.JSONPreferenceControl
import com.atakmap.comms.CommsMapComponent
import com.atakmap.comms.CotService
import com.atakmap.comms.TAKServer
import com.atakmap.comms.TAKServerSerializer
import java.io.File

// The ways ATAK hands out the stored TAK server passwords, one call each on a stand-in: refused by the member's pinned
// rule, or for the serializer and the preference control by the class rule.
object PasswordProbe {
    fun probe(server: TAKServer): String = server.getPassword()
}

object ServerDataProbe {
    fun probe(server: TAKServer): Any = server.getData()
}

object AllPortsProbe {
    fun probe(component: CommsMapComponent): Any = component.getAllPortsBundle()
}

object SerializerProbe {
    fun probe(
        serializer: TAKServerSerializer,
        json: Any,
    ): Boolean = serializer.writeJSON(json)
}

// Exports the passwords without naming the serializer.
object PreferenceExportProbe {
    fun probe(
        control: JSONPreferenceControl,
        file: File,
    ): Boolean = control.save(file)
}

object StreamPropertiesProbe {
    fun probe(
        service: CotService,
        context: Any,
    ): List<Any> = service.loadCotStreamProperties(context)
}

object ConnectionsDirProbe {
    fun probe(
        service: CotService,
        context: Any,
    ): File = service.getConnectionsDir(context, "cot_streams")
}

object ConnectionConfigProbe {
    fun probe(
        service: CotService,
        context: Any,
    ): File = service.getConnectionConfig(context, "cot_streams", "connect")
}
