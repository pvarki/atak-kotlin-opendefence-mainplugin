package android.app

// A stand-in for the framework's Fragment, under android.jar's name, with the factory that builds the Fragment class a
// string names. It declares the member and calls nothing: the probe's call is what the method rule refuses.
open class Fragment {
    fun instantiate(
        context: Any,
        className: String,
    ): Any = context.toString() + className
}
