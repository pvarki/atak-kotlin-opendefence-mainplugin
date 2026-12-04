package android.view

// A stand-in for the framework's LayoutInflater, under android.jar's name, with the two calls that build the View class
// a string names. It declares the members and calls nothing: each probe's call is what its method rule refuses.
open class LayoutInflater {
    fun createView(
        name: String,
        prefix: String?,
    ): Any? = if (prefix == null) null else name

    fun onCreateView(
        name: String,
        attrs: Any?,
    ): Any? = if (attrs == null) null else name
}
