package android.content

// A stand-in for the framework's Intent, under android.jar's name, with the call that deserializes an extra. It
// declares the member and calls nothing: the probe's call is what the method rule refuses.
class Intent {
    fun getSerializableExtra(name: String): Any? = name
}
