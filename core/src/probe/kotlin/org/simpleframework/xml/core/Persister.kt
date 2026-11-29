package org.simpleframework.xml.core

// A stand-in for the Simple XML Persister ATAK ships, under its name: its read builds the class a class="..." attribute
// names. Refused by its package, as any class there is.
class Persister {
    fun read(xml: String): Any? = xml
}
