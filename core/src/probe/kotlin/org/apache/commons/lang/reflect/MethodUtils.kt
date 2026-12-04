package org.apache.commons.lang.reflect

// A stand-in for the commons-lang reflection helper ATAK ships, under its name: its methods call members by name.
open class MethodUtils {
    fun invoke(name: String): Any? = name
}
