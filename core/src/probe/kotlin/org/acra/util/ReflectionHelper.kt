package org.acra.util

// A stand-in for the ACRA ReflectionHelper ATAK ships, under its name, which calls members and builds classes by name.
open class ReflectionHelper {
    fun call(name: String): Any? = name
}
