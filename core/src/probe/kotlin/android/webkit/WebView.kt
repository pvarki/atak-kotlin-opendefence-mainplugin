package android.webkit

// A stand-in for the framework's WebView, under its name, for PackageLineageProbe: a class in a package whose rule is not
// pinned, above a pinned rule in its supertypes. The supertype is the probe's pick, not copied from Android: ClassLoader's
// rule is pinned, the package's is not. It declares a member and calls nothing; the probe's call of it is what names the
// class.
abstract class WebView : ClassLoader() {
    fun size(): Int = 0
}
