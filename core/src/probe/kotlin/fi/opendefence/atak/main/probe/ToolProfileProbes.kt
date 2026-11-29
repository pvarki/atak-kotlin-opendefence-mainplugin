package fi.opendefence.atak.main.probe

import com.atakmap.android.cot.CotMapComponent
import com.atakmap.net.DeviceProfileClient

// ATAK's own ways to fetch a TAK server profile: ODMain reads its setup through its one TAK client class instead.
object ToolProfileRequestProbe {
    fun probe(component: CotMapComponent): Boolean = component.addToolProfileRequest("probe")
}

object DeviceProfileProbe {
    fun probe(client: DeviceProfileClient): Boolean = client.getProfile("probe")
}
