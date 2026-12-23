package pub.tushflix.net

import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build

/** Tells [callback] about each new default network; below API 24 about each network with internet. */
fun ConnectivityManager.watchNetworks(callback: ConnectivityManager.NetworkCallback) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
        registerDefaultNetworkCallback(callback)
    } else {
        val request = NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build()
        registerNetworkCallback(request, callback)
    }
}
