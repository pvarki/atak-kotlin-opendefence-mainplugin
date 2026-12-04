package com.atakmap.android.cot

// A stand-in for ATAK's CotMapComponent, under its name, with the call that has ATAK download a tool's TAK server
// profile itself. It declares the member and calls nothing: ToolProfileRequestProbe makes the call.
class CotMapComponent {
    fun addToolProfileRequest(tool: String): Boolean = tool.isEmpty()
}
