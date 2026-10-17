package com.atakmap.net

// A stand-in for ATAK's profile downloader, under main.jar's name; refused by its own class rule, so it is the probe.
open class DeviceProfileClient {
    fun getProfile(tool: String): Boolean = tool.isEmpty()
}
