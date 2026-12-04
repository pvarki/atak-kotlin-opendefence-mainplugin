package android.os

// Stand-ins for the framework's BaseBundle and Bundle, under android.jar's names, each with the call that deserializes
// a value. They declare the members and call nothing. Bundle.get is BaseBundle's, which `bundle[key]` reaches through
// Bundle: one probe calls it on each type.
open class BaseBundle {
    fun get(key: String): Any? = key
}

class Bundle : BaseBundle() {
    fun getSerializable(key: String): Any? = key
}
