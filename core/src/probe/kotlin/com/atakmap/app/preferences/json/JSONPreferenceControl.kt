package com.atakmap.app.preferences.json

import java.io.File

// A stand-in for ATAK's JSONPreferenceControl, under its name, which holds ATAK's TAKServerSerializer: save writes every
// serializer, the stored TAK server passwords among them, to a file the caller names, and getSerializers hands them out
// under their interface type. It declares the members and calls nothing: its own name is what the class rule refuses.
class JSONPreferenceControl {
    fun getInstance(): JSONPreferenceControl = this

    fun getSerializers(): List<Any> = emptyList()

    fun save(file: File): Boolean = file.path.isNotEmpty()
}
