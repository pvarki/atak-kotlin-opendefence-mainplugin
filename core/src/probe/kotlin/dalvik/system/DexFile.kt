package dalvik.system

// A stand-in for ART's DexFile, under its name: no ClassLoader in its supertypes, so only the package rule refuses it.
open class DexFile {
    fun entries(): Any = this
}
