package com.atakmap.app.preferences.json

import java.io.File

// A stand-in for ATAK's JSONPreferenceControl, under main.jar's name, which holds ATAK's TAKServerSerializer: save
// writes the stored TAK server passwords to a file the caller names. Refused by its class rule, as is the probe below,
// which exports them without naming the serializer.
object JSONPreferenceControl {
    fun getInstance(): JSONPreferenceControl = this

    fun getSerializers(): List<Any> = emptyList()

    fun save(file: File): Boolean = file.path.isEmpty()
}

object PreferenceExportProbe {
    fun probe(file: File) = JSONPreferenceControl.getInstance().save(file)
}
