package com.atak.plugins.impl

// A stand-in for ATAK's ClassLoaderHelper, under its name, which loads a class by name through ATAK's own loader.
open class ClassLoaderHelper {
    fun load(name: String): Any = name
}
