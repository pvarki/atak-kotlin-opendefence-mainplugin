package jdk.internal.probe

// A stand-in in a package under jdk/internal/, which holds the JDK's own internals: only the package rule refuses it.
open class Standin {
    fun run(): Any = this
}
