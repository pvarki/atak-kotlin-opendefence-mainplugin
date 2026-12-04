package org.apache.commons.lang

// A stand-in for the commons-lang ClassUtils ATAK ships, under its name: getClass(String) loads a class by name.
open class ClassUtils {
    fun getClass(name: String): Any = name
}
