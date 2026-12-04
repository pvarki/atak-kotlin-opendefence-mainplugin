package com.atakmap.net

// A stand-in for ATAK's TAK server profile downloader, under its name. It declares a member and calls nothing: its own
// name is what the class rule refuses.
open class DeviceProfileClient {
    fun getProfile(tool: String): Boolean = tool.isEmpty()
}
