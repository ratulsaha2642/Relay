package com.example.transport

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pDeviceList
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.data.local.TransportType

/**
 * Wraps Android Wi-Fi Direct (WifiP2pManager) with graceful handling of permissions,
 * API level differences (NEARBY_WIFI_DEVICES on API 33+ vs COARSE_LOCATION <=32),
 * and hardware unavailability.
 */
class WifiDirectManager(
    context: Context,
    private val onPeersChanged: (List<NearbyPeer>) -> Unit,
    private val onStatusChanged: (String) -> Unit,
    private val onGroupConnected: (ownerIp: String, isGroupOwner: Boolean) -> Unit,
) {
    private val appContext = context.applicationContext
    private val manager: WifiP2pManager? =
        appContext.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
    private var channel: WifiP2pManager.Channel? = null
    private var receiverRegistered = false

    val isSupported: Boolean
        get() = manager != null &&
            appContext.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_DIRECT)

    fun hasRequiredPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                appContext,
                android.Manifest.permission.NEARBY_WIFI_DEVICES,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(
                appContext,
                android.Manifest.permission.ACCESS_COARSE_LOCATION,
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    private val receiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(context: Context, intent: Intent) {
            val ch = channel ?: return
            val mgr = manager ?: return
            when (intent.action) {
                WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION -> {
                    val state = intent.getIntExtra(WifiP2pManager.EXTRA_WIFI_STATE, -1)
                    if (state == WifiP2pManager.WIFI_P2P_STATE_ENABLED) {
                        onStatusChanged("Wi-Fi Direct ready")
                    } else {
                        onStatusChanged("Wi-Fi Direct disabled")
                    }
                }

                WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> {
                    if (!hasRequiredPermission()) return
                    runCatching {
                        mgr.requestPeers(ch) { peers: WifiP2pDeviceList ->
                            val mapped = peers.deviceList.map { it.toNearbyPeer() }
                            onPeersChanged(mapped)
                        }
                    }
                }

                WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> {
                    runCatching {
                        mgr.requestConnectionInfo(ch) { info: WifiP2pInfo? ->
                            val ownerAddress = info?.groupOwnerAddress?.hostAddress
                            if (info?.groupFormed == true && !ownerAddress.isNullOrBlank()) {
                                onStatusChanged(
                                    if (info.isGroupOwner) "Direct host ($ownerAddress)" else "Connected to host"
                                )
                                onGroupConnected(ownerAddress, info.isGroupOwner)
                            }
                        }
                    }
                }
            }
        }
    }

    fun start() {
        if (!isSupported) {
            onStatusChanged("Hardware unavailable (LAN mode active)")
            return
        }
        val mgr = manager ?: return
        if (channel == null) {
            channel = runCatching {
                mgr.initialize(appContext, Looper.getMainLooper(), null)
            }.getOrNull()
        }
        if (!receiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
                addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
                addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
            }
            ContextCompat.registerReceiver(
                appContext,
                receiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            receiverRegistered = true
        }
    }

    fun stop() {
        if (receiverRegistered) {
            runCatching { appContext.unregisterReceiver(receiver) }
            receiverRegistered = false
        }
        val ch = channel
        if (ch != null) {
            runCatching { manager?.stopPeerDiscovery(ch, null) }
        }
    }

    @SuppressLint("MissingPermission")
    fun discoverPeers() {
        if (!isSupported) {
            onStatusChanged("Wi-Fi Direct unavailable on this device")
            return
        }
        if (!hasRequiredPermission()) {
            onStatusChanged("Nearby Wi-Fi permission required")
            return
        }
        val ch = channel ?: return
        val mgr = manager ?: return
        onStatusChanged("Scanning Wi-Fi Direct…")
        runCatching {
            mgr.discoverPeers(
                ch,
                object : WifiP2pManager.ActionListener {
                    override fun onSuccess() {
                        onStatusChanged("Wi-Fi Direct scanning")
                    }

                    override fun onFailure(reason: Int) {
                        val msg = when (reason) {
                            WifiP2pManager.P2P_UNSUPPORTED -> "Wi-Fi Direct unsupported"
                            WifiP2pManager.BUSY -> "Radio busy — try again"
                            else -> "Direct scan error ($reason)"
                        }
                        onStatusChanged(msg)
                        Log.w(TAG, "discoverPeers failed: $reason")
                    }
                }
            )
        }
    }

    @SuppressLint("MissingPermission")
    fun connectToDevice(deviceAddress: String) {
        if (!isSupported || !hasRequiredPermission()) return
        val ch = channel ?: return
        val mgr = manager ?: return
        val config = WifiP2pConfig().apply {
            this.deviceAddress = deviceAddress
        }
        runCatching {
            mgr.connect(
                ch,
                config,
                object : WifiP2pManager.ActionListener {
                    override fun onSuccess() = onStatusChanged("Pairing via Wi-Fi Direct…")
                    override fun onFailure(reason: Int) = onStatusChanged("Direct pairing failed ($reason)")
                }
            )
        }
    }

    fun disconnect() {
        val ch = channel ?: return
        runCatching { manager?.removeGroup(ch, null) }
    }

    private fun WifiP2pDevice.toNearbyPeer(): NearbyPeer {
        val stableId = "p2p_${deviceAddress.replace(":", "").lowercase()}"
        return NearbyPeer(
            deviceId = stableId,
            displayName = deviceName.ifBlank { "Nearby Android" },
            deviceType = "ANDROID",
            p2pAddress = deviceAddress,
            transport = TransportType.WIFI_DIRECT,
            signalLevel = if (status == WifiP2pDevice.CONNECTED) 4 else 3,
            isConnected = status == WifiP2pDevice.CONNECTED,
        )
    }

    companion object {
        private const val TAG = "WifiDirectManager"
    }
}
