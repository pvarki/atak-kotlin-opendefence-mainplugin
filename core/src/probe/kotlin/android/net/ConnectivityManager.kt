package android.net

// A stand-in for the framework's ConnectivityManager, under android.jar's name, with the two calls that bind the whole
// process to one network: every socket ATAK opens without a network of its own then goes over it. It declares the
// members and calls nothing: each probe makes one call.
class ConnectivityManager {
    fun bindProcessToNetwork(network: Any?): Boolean = network == null

    fun setProcessDefaultNetwork(network: Any?): Boolean = network == null
}
