package androidx.fragment.app

// A stand-in for the Fragment ATAK ships (androidx.fragment), under its name, with the factory that builds the Fragment
// class a string names. It declares the member and calls nothing: the probe's call is what the method rule refuses.
open class Fragment {
    fun instantiate(
        context: Any,
        className: String,
    ): Any = context.toString() + className
}
