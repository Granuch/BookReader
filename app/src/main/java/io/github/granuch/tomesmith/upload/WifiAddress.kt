package io.github.granuch.tomesmith.upload

import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import java.net.Inet4Address
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/** The private address of the phone in the Wi-Fi, or null while there is none. Never one of the mobile network. */
fun ConnectivityManager.wifiAddress(): Flow<Inet4Address?> = callbackFlow {
    val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) {
            trySend(properties.linkAddresses.map { it.address }.filterIsInstance<Inet4Address>().firstOrNull { it.isSiteLocalAddress })
        }

        override fun onLost(network: Network) {
            trySend(null)
        }
    }
    trySend(null)
    registerNetworkCallback(NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), callback)
    awaitClose { unregisterNetworkCallback(callback) }
}.distinctUntilChanged()
