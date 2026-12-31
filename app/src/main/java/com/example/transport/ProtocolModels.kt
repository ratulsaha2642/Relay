package com.example.transport

import android.net.Uri
import com.example.data.local.TransportType
import org.json.JSONObject

const val RELAY_PROTOCOL_VERSION = 1
const val RELAY_SERVICE_TYPE = "_relaymesh._tcp."
const val RELAY_TCP_PORT = 45679
const val RELAY_BEACON_UDP_PORT = 45678
const val RELAY_AUDIO_UDP_PORT = 45680
const val RELAY_MAX_FILE_BYTES = 25 * 1024 * 1024L // 25 MB safety limit per local transfer

data class NearbyPeer(
    val deviceId: String,
    val displayName: String,
    val deviceType: String = "ANDROID", // ANDROID, WINDOWS, OTHER
    val host: String? = null,
    val port: Int = RELAY_TCP_PORT,
    val p2pAddress: String? = null,
    val transport: TransportType = TransportType.LOCAL_LAN,
    val fingerprint: String = "",
    val publicKeyBase64: String? = null,
    val signalLevel: Int = 3, // 1..4 when available
    val isConnected: Boolean = false,
    val isTrusted: Boolean = false,
    val lastSeenAt: Long = System.currentTimeMillis(),
)

data class ConnectivityState(
    val hasInternet: Boolean = false,
    val isWifiConnected: Boolean = false,
    val isCellularConnected: Boolean = false,
    val isHotspotLikelyActive: Boolean = false,
    val localIpAddress: String? = null,
    val transportPort: Int = RELAY_TCP_PORT,
    val isDiscoveryActive: Boolean = false,
    val isServerRunning: Boolean = false,
    val wifiDirectStatus: String = "Ready",
    val activeConnectionsCount: Int = 0,
    val lastError: String? = null,
)

data class PendingConnectionRequest(
    val requestId: String,
    val deviceId: String,
    val displayName: String,
    val deviceType: String,
    val fingerprint: String,
    val host: String,
    val publicKeyBase64: String,
)

data class IncomingQuickShare(
    val shareId: String,
    val senderId: String,
    val senderName: String,
    val contentType: String, // TEXT, LINK, CODE
    val preview: String,
    val fullContent: String,
    val timestamp: Long = System.currentTimeMillis(),
)

data class EmergencyAlertEvent(
    val id: String,
    val senderName: String,
    val message: String,
    val timestamp: Long,
)

data class ActiveLocalCall(
    val callId: String,
    val peerId: String,
    val peerName: String,
    val peerHost: String,
    val isVideo: Boolean,
    val isOutgoing: Boolean,
    val state: String, // RINGING, INCOMING, CONNECTED, ENDED
    val startedAt: Long = System.currentTimeMillis(),
)

data class FileTransferProgress(
    val transferId: String,
    val fileName: String,
    val bytesTransferred: Long,
    val totalBytes: Long,
    val isOutgoing: Boolean,
    val peerName: String,
    val isCompleted: Boolean = false,
    val isFailed: Boolean = false,
    val isCancelled: Boolean = false,
)

object RelayQrCodec {
    fun encodePairingUri(
        deviceId: String,
        displayName: String,
        host: String?,
        port: Int,
        fingerprint: String,
        pubKeyBase64: String,
    ): String {
        val builder = Uri.Builder()
            .scheme("relay")
            .authority("pair")
            .appendQueryParameter("v", RELAY_PROTOCOL_VERSION.toString())
            .appendQueryParameter("id", deviceId)
            .appendQueryParameter("name", displayName.take(40))
            .appendQueryParameter("port", port.toString())
            .appendQueryParameter("fp", fingerprint)
            .appendQueryParameter("pk", pubKeyBase64)
        if (!host.isNullOrBlank()) {
            builder.appendQueryParameter("host", host)
        }
        return builder.build().toString()
    }

    fun encodeRoomUri(
        roomCode: String,
        roomTitle: String,
        host: String?,
        port: Int,
    ): String {
        val builder = Uri.Builder()
            .scheme("relay")
            .authority("room")
            .appendQueryParameter("v", RELAY_PROTOCOL_VERSION.toString())
            .appendQueryParameter("code", roomCode)
            .appendQueryParameter("title", roomTitle.take(60))
            .appendQueryParameter("port", port.toString())
        if (!host.isNullOrBlank()) {
            builder.appendQueryParameter("host", host)
        }
        return builder.build().toString()
    }

    data class ParsedQr(
        val kind: String, // PAIR or ROOM
        val id: String = "",
        val name: String = "",
        val host: String? = null,
        val port: Int = RELAY_TCP_PORT,
        val fingerprint: String = "",
        val pubKey: String = "",
        val roomCode: String = "",
    )

    fun parse(raw: String): ParsedQr? {
        return runCatching {
            val uri = Uri.parse(raw.trim())
            if (uri.scheme != "relay") return null
            when (uri.authority) {
                "pair" -> ParsedQr(
                    kind = "PAIR",
                    id = uri.getQueryParameter("id").orEmpty(),
                    name = uri.getQueryParameter("name").orEmpty(),
                    host = uri.getQueryParameter("host"),
                    port = uri.getQueryParameter("port")?.toIntOrNull() ?: RELAY_TCP_PORT,
                    fingerprint = uri.getQueryParameter("fp").orEmpty(),
                    pubKey = uri.getQueryParameter("pk").orEmpty(),
                )
                "room" -> ParsedQr(
                    kind = "ROOM",
                    name = uri.getQueryParameter("title").orEmpty(),
                    host = uri.getQueryParameter("host"),
                    port = uri.getQueryParameter("port")?.toIntOrNull() ?: RELAY_TCP_PORT,
                    roomCode = uri.getQueryParameter("code").orEmpty().uppercase(),
                )
                else -> null
            }
        }.getOrNull()
    }
}

object ProtocolJson {
    fun beaconFrame(
        deviceId: String,
        displayName: String,
        port: Int,
        fingerprint: String,
    ): String = JSONObject().apply {
        put("type", "BEACON")
        put("ver", RELAY_PROTOCOL_VERSION)
        put("deviceId", deviceId)
        put("name", displayName.take(40))
        put("deviceType", "ANDROID")
        put("port", port)
        put("fp", fingerprint.take(19))
        put("ts", System.currentTimeMillis())
    }.toString()

    fun helloFrame(
        deviceId: String,
        displayName: String,
        pubKeyBase64: String,
        nonce: String,
    ): String = JSONObject().apply {
        put("type", "HELLO")
        put("ver", RELAY_PROTOCOL_VERSION)
        put("deviceId", deviceId)
        put("name", displayName.take(40))
        put("deviceType", "ANDROID")
        put("pubKey", pubKeyBase64)
        put("nonce", nonce)
        put("ts", System.currentTimeMillis())
    }.toString()

    fun helloAckFrame(
        deviceId: String,
        displayName: String,
        pubKeyBase64: String,
        accepted: Boolean,
        reason: String = "",
    ): String = JSONObject().apply {
        put("type", "HELLO_ACK")
        put("ver", RELAY_PROTOCOL_VERSION)
        put("deviceId", deviceId)
        put("name", displayName.take(40))
        put("deviceType", "ANDROID")
        put("pubKey", pubKeyBase64)
        put("accepted", accepted)
        if (reason.isNotBlank()) put("reason", reason)
        put("ts", System.currentTimeMillis())
    }.toString()

    fun secureEnvelope(
        senderId: String,
        nonceBase64: String,
        ciphertextBase64: String,
    ): String = JSONObject().apply {
        put("ver", RELAY_PROTOCOL_VERSION)
        put("type", "SECURE_FRAME")
        put("senderId", senderId)
        put("ts", System.currentTimeMillis())
        put("nonce", nonceBase64)
        put("ct", ciphertextBase64)
    }.toString()
}
