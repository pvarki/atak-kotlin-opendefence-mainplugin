package com.atakmap.android.cot

// A stand-in for ATAK's CotMapComponent, under main.jar's name, with the call that has ATAK download a tool profile;
// [probe] makes that call, so the stand-in is refused by that rule alone.
object CotMapComponent {
    fun addToolProfileRequest(tool: String): Boolean = tool.isEmpty()

    fun probe(): Boolean = addToolProfileRequest("odmain-setup")
}
