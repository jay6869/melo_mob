package app.melo.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class NetworkStatus(val online: Boolean, val metered: Boolean = true, val network: String = "")

/** One OS callback for the process; no polling or connectivity-probe requests. */
class NetworkMonitor(context: Context) {
    private val manager = context.getSystemService(ConnectivityManager::class.java)
    private val mutableState = MutableStateFlow(snapshot())
    val state = mutableState.asStateFlow()
    private fun status(network: Network, caps: NetworkCapabilities) = NetworkStatus(
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
        !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED), network.toString())
    private fun snapshot(): NetworkStatus = runCatching {
        val network = manager?.activeNetwork ?: return@runCatching NetworkStatus(false)
        manager.getNetworkCapabilities(network)?.let { status(network, it) } ?: NetworkStatus(false)
    }.getOrDefault(NetworkStatus(true))
    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            mutableState.value = status(network, capabilities)
        }
        override fun onLost(network: Network) {
            if (mutableState.value.network == network.toString()) mutableState.value = NetworkStatus(false)
        }
    }
    init { runCatching { manager?.registerDefaultNetworkCallback(callback) } }
}
