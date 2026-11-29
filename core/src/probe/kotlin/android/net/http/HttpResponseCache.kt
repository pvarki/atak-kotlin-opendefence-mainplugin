package android.net.http

import java.io.File

// A stand-in for the framework's HttpResponseCache, under android.jar's name, with the call that installs a
// process-wide response cache. It declares the member and calls nothing.
class HttpResponseCache {
    fun install(
        directory: File,
        maxSize: Long,
    ): Long = directory.path.length + maxSize
}
