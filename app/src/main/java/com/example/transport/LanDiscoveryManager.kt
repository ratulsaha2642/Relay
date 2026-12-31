package com.example.transport

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Log
import com.example.data.local.TransportType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress

/**
 * Real LAN peer discovery using Android NsdManager (_relaymesh._tcp.)
 * plus lightweight UDP broadcast beacons on port 45678 for hotspot/router resilience
 * and cross-platform Windows companion interoperability.
 */
class LanDiscoveryManager(
    context: Context,
    private val selfDeviceId: String,
    private val selfFingerprint: String,
    private val getDisplayName: () -> String,
    private val getTcpPort: () -> Int,
    private val onPeerFound: (NearbyPeer) -> Unit,
    private val onPeerLost: (String) -> Unit,
) {
    private val appContext = context.applicationContext
    private val nsdManager = appContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val wifiManager = appContext.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private var multicastLock: WifiManager.MulticastLock? = null

    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var registeredServiceName: String? = null
    private var beaconReceiveJob: Job? = null
    private var beaconSendJob: Job? = null
    private var beaconSocket: DatagramSocket? = null
    private var isActiveFlag = false

    fun start(scope: CoroutineScope) {
        if (isActiveFlag) return
        isActiveFlag = true
        acquireMulticastLock()
        registerNsdService()
        startNsdDiscovery()
        startUdpBeacon(scope)
    }

    fun stop() {
        if (!isActiveFlag) return
        isActiveFlag = false
        beaconSendJob?.cancel()
        beaconReceiveJob?.cancel()
        runCatching { beaconSocket?.close() }
        beaconSocket = null
        discoveryListener?.let { listener ->
            runCatching { nsdManager?.stopServiceDiscovery(listener) }
        }
        discoveryListener = null
        registrationListener?.let { listener ->
            runCatching { nsdManager?.unregisterService(listener) }
        }
        registrationListener = null
        releaseMulticastLock()
    }

    fun sendManualBeacon(scope: CoroutineScope) {
        scope.launch(Dispatchers.IO) {
            broadcastSingleBeacon()
        }
    }

    private fun acquireMulticastLock() {
        runCatching {
            val lock = multicastLock ?: wifiManager?.createMulticastLock("RelayMeshDiscovery")?.apply {
                setReferenceCounted(false)
            }
            multicastLock = lock
            if (lock?.isHeld == false) lock.acquire()
        }
    }

    private fun releaseMulticastLock() {
        runCatching {
            if (multicastLock?.isHeld == true) multicastLock?.release()
        }
    }

    private fun registerNsdService() {
        val mgr = nsdManager ?: return
        val port = getTcpPort()
        val info = NsdServiceInfo().apply {
            serviceName = "Relay-${selfDeviceId.take(6)}"
            serviceType = RELAY_SERVICE_TYPE
            this.port = port
            setAttribute("ver", RELAY_PROTOCOL_VERSION.toString())
            setAttribute("id", selfDeviceId)
            setAttribute("name", getDisplayName().take(30))
            setAttribute("type", "ANDROID")
            setAttribute("fp", selfFingerprint.take(19))
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {
                registeredServiceName = serviceInfo.serviceName
                Log.d(TAG, "NSD registered: ${serviceInfo.serviceName}")
            }

            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                Log.w(TAG, "NSD registration failed: $errorCode")
            }

            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {
                registeredServiceName = null
            }

            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
        }
        registrationListener = listener
        runCatching {
            mgr.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure { Log.w(TAG, "registerService unavailable: ${it.message}") }
    }

    private fun startNsdDiscovery() {
        val mgr = nsdManager ?: return
        val listener = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                Log.w(TAG, "NSD discovery failed: $errorCode")
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onDiscoveryStarted(serviceType: String) {
                Log.d(TAG, "NSD discovery started for $serviceType")
            }

            override fun onDiscoveryStopped(serviceType: String) {}

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (serviceInfo.serviceType != RELAY_SERVICE_TYPE) return
                if (serviceInfo.serviceName == registeredServiceName) return
                resolveService(mgr, serviceInfo)
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                val suffix = serviceInfo.serviceName.removePrefix("Relay-")
                if (suffix.isNotBlank()) {
                    onPeerLost(suffix)
                }
            }
        }
        discoveryListener = listener
        runCatching {
            mgr.discoverServices(RELAY_SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure { Log.w(TAG, "discoverServices unavailable: ${it.message}") }
    }

    @Suppress("DEPRECATION")
    private fun resolveService(mgr: NsdManager, info: NsdServiceInfo) {
        runCatching {
            mgr.resolveService(
                info,
                object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
                    override fun onServiceResolved(resolved: NsdServiceInfo) {
                        val attrs = resolved.attributes
                        val peerId = attrs["id"]?.let { String(it, Charsets.UTF_8) }.orEmpty()
                        if (peerId.isBlank() || peerId == selfDeviceId) return
                        val peerName = attrs["name"]?.let { String(it, Charsets.UTF_8) }
                            ?.ifBlank { resolved.serviceName } ?: resolved.serviceName
                        val peerType = attrs["type"]?.let { String(it, Charsets.UTF_8) } ?: "OTHER"
                        val fp = attrs["fp"]?.let { String(it, Charsets.UTF_8) }.orEmpty()
                        val hostAddress = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                            resolved.hostAddresses.firstOrNull()?.hostAddress
                        } else {
                            resolved.host?.hostAddress
                        }
                        if (!hostAddress.isNullOrBlank()) {
                            onPeerFound(
                                NearbyPeer(
                                    deviceId = peerId,
                                    displayName = peerName,
                                    deviceType = peerType,
                                    host = hostAddress,
                                    port = resolved.port,
                                    transport = TransportType.LOCAL_LAN,
                                    fingerprint = fp,
                                    signalLevel = 4,
                                )
                            )
                        }
                    }
                }
            )
        }
    }

    private fun startUdpBeacon(scope: CoroutineScope) {
        beaconReceiveJob = scope.launch(Dispatchers.IO) {
            try {
                val sock = DatagramSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    bind(InetSocketAddress(RELAY_BEACON_UDP_PORT))
                }
                beaconSocket = sock
                val buffer = ByteArray(2048)
                while (isActive && isActiveFlag) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    sock.receive(packet)
                    val text = String(packet.data, 0, packet.length, Charsets.UTF_8).trim()
                    val json = runCatching { JSONObject(text) }.getOrNull() ?: continue
                    if (json.optString("type") != "BEACON") continue
                    val peerId = json.optString("deviceId")
                    if (peerId.isBlank() || peerId == selfDeviceId) continue
                    val host = packet.address?.hostAddress ?: continue
                    onPeerFound(
                        NearbyPeer(
                            deviceId = peerId,
                            displayName = json.optString("name", "Relay Peer"),
                            deviceType = json.optString("deviceType", "OTHER"),
                            host = host,
                            port = json.optInt("port", RELAY_TCP_PORT),
                            transport = TransportType.LOCAL_LAN,
                            fingerprint = json.optString("fp"),
                            signalLevel = 3,
                        )
                    )
                }
            } catch (e: Exception) {
                if (isActiveFlag) Log.d(TAG, "UDP beacon listener stopped: ${e.message}")
            }
        }

        beaconSendJob = scope.launch(Dispatchers.IO) {
            while (isActive && isActiveFlag) {
                broadcastSingleBeacon()
                delay(BEACON_INTERVAL_MS)
            }
        }
    }

    private fun broadcastSingleBeacon() {
        runCatching {
            val payload = ProtocolJson.beaconFrame(
                deviceId = selfDeviceId,
                displayName = getDisplayName(),
                port = getTcpPort(),
                fingerprint = selfFingerprint,
            ).toByteArray(Charsets.UTF_8)
            DatagramSocket().use { sender ->
                sender.broadcast = true
                val packet = DatagramPacket(
                    payload,
                    payload.size,
                    InetAddress.getByName("255.255.255.255"),
                    RELAY_BEACON_UDP_PORT,
                )
                sender.send(packet)
            }
        }
    }

    companion object {
        private const val TAG = "LanDiscovery"
        private const val BEACON_INTERVAL_MS = 12_000L // Battery-conscious beacon cadence
    }
}
