package com.example.transport

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * Monitors real network state (Internet, Wi-Fi LAN, Hotspot interface, local IPv4)
 * using ConnectivityManager callbacks without polling.
 */
class ConnectivityMonitor(context: Context) {

    private val appContext = context.applicationContext
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    private val _state = MutableStateFlow(readCurrentState())
    val state: StateFlow<ConnectivityState> = _state.asStateFlow()

    private var registered = false

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = refresh()
        override fun onLost(network: Network) = refresh()
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = refresh()
    }

    fun start() {
        if (registered) return
        val cm = connectivityManager ?: return
        runCatching {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED)
                .build()
            cm.registerNetworkCallback(request, callback)
            registered = true
        }
        refresh()
    }

    fun stop() {
        if (!registered) return
        runCatching { connectivityManager?.unregisterNetworkCallback(callback) }
        registered = false
    }

    fun refresh() {
        val fresh = readCurrentState()
        _state.update { prev ->
            prev.copy(
                hasInternet = fresh.hasInternet,
                isWifiConnected = fresh.isWifiConnected,
                isCellularConnected = fresh.isCellularConnected,
                isHotspotLikelyActive = fresh.isHotspotLikelyActive,
                localIpAddress = fresh.localIpAddress,
            )
        }
    }

    fun updateTransportFlags(
        isDiscoveryActive: Boolean? = null,
        isServerRunning: Boolean? = null,
        transportPort: Int? = null,
        wifiDirectStatus: String? = null,
        activeConnectionsCount: Int? = null,
        lastError: String? = null,
        clearError: Boolean = false,
    ) {
        _state.update { prev ->
            prev.copy(
                isDiscoveryActive = isDiscoveryActive ?: prev.isDiscoveryActive,
                isServerRunning = isServerRunning ?: prev.isServerRunning,
                transportPort = transportPort ?: prev.transportPort,
                wifiDirectStatus = wifiDirectStatus ?: prev.wifiDirectStatus,
                activeConnectionsCount = activeConnectionsCount ?: prev.activeConnectionsCount,
                lastError = if (clearError) null else (lastError ?: prev.lastError),
            )
        }
    }

    private fun readCurrentState(): ConnectivityState {
        val cm = connectivityManager
        val activeNetwork = cm?.activeNetwork
        val caps = activeNetwork?.let { cm.getNetworkCapabilities(it) }
        val hasInternet = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        val isWifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        val isCell = caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
        val ipInfo = findBestLocalIpv4()
        return ConnectivityState(
            hasInternet = hasInternet,
            isWifiConnected = isWifi,
            isCellularConnected = isCell,
            isHotspotLikelyActive = ipInfo.second,
            localIpAddress = ipInfo.first,
        )
    }

    companion object {
        /**
         * Returns Pair(ipv4Address, isHotspotInterface).
         * Prioritizes Wi-Fi (wlan*), P2P (p2p*), and tether/AP (ap*, swlan*) interfaces.
         */
        fun findBestLocalIpv4(): Pair<String?, Boolean> {
            return runCatching {
                val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                var fallback: String? = null
                for (ni in interfaces) {
                    if (!ni.isUp || ni.isLoopback) continue
                    val name = ni.name.lowercase()
                    val isAp = name.startsWith("ap") || name.startsWith("swlan") || name.startsWith("rndis")
                    val isWifiOrP2p = name.startsWith("wlan") || name.startsWith("p2p") || name.startsWith("eth")
                    for (addr in ni.inetAddresses.toList()) {
                        if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                            val ip = addr.hostAddress ?: continue
                            if (isAp || ip.startsWith("192.168.43.") || ip.startsWith("192.168.49.")) {
                                return ip to isAp
                            }
                            if (isWifiOrP2p) {
                                return ip to false
                            }
                            if (fallback == null) fallback = ip
                        }
                    }
                }
                fallback to false
            }.getOrDefault(null to false)
        }
    }
}
