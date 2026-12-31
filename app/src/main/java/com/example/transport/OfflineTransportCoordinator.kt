package com.example.transport

import android.content.Context
import android.net.Uri
import android.util.Base64
import android.util.Log
import com.example.data.local.CallHistoryEntity
import com.example.data.local.ConversationEntity
import com.example.data.local.MessageEntity
import com.example.data.local.MessageStatus
import com.example.data.local.MessageType
import com.example.data.local.QuickShareHistoryEntity
import com.example.data.local.RelayDatabase
import com.example.data.local.TransportType
import com.example.data.local.TrustedDeviceEntity
import com.example.notifications.RelayNotificationHelper
import com.example.security.DeviceIdentityManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Coordinates all local device-to-device networking completely independent of internet
 * and Firebase. Handles discovery, ECDH/AES-256-GCM pairing, encrypted messaging,
 * offline message queue drain, Quick Share, Local Rooms, Emergency Broadcast,
 * chunked file transfers, voice notes, and local LAN call signaling.
 */
class OfflineTransportCoordinator(
    private val context: Context,
    private val database: RelayDatabase,
    val identity: DeviceIdentityManager,
    private val getDisplayName: () -> String,
    private val isClipboardReceiveAllowed: () -> Boolean,
    private val isAutoAcceptTrusted: () -> Boolean,
    private val notificationHelper: RelayNotificationHelper? = null,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val connectivityMonitor = ConnectivityMonitor(context)
    val walkieEngine = WalkieTalkieEngine(context)

    private val _discoveredPeers = MutableStateFlow<Map<String, NearbyPeer>>(emptyMap())
    val discoveredPeers: StateFlow<Map<String, NearbyPeer>> = _discoveredPeers.asStateFlow()

    private val _pendingConnection = MutableStateFlow<PendingConnectionRequest?>(null)
    val pendingConnection: StateFlow<PendingConnectionRequest?> = _pendingConnection.asStateFlow()

    private val _incomingQuickShare = MutableStateFlow<IncomingQuickShare?>(null)
    val incomingQuickShare: StateFlow<IncomingQuickShare?> = _incomingQuickShare.asStateFlow()

    private val _emergencyAlerts = MutableSharedFlow<EmergencyAlertEvent>(extraBufferCapacity = 8)
    val emergencyAlerts: SharedFlow<EmergencyAlertEvent> = _emergencyAlerts.asSharedFlow()

    private val _activeCall = MutableStateFlow<ActiveLocalCall?>(null)
    val activeCall: StateFlow<ActiveLocalCall?> = _activeCall.asStateFlow()

    private val _transfers = MutableStateFlow<List<FileTransferProgress>>(emptyList())
    val transfers: StateFlow<List<FileTransferProgress>> = _transfers.asStateFlow()

    private val _statusToast = MutableSharedFlow<String>(extraBufferCapacity = 12)
    val statusToast: SharedFlow<String> = _statusToast.asSharedFlow()

    private val activeSessions = ConcurrentHashMap<String, PeerSession>()
    private val pendingApprovals = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()
    private val activeIncomingFiles = ConcurrentHashMap<String, IncomingFileState>()
    private val cancelledTransfers = ConcurrentHashMap.newKeySet<String>()

    private var serverSocket: ServerSocket? = null
    private var serverJob: Job? = null
    private var tcpPort: Int = RELAY_TCP_PORT

    private val lanDiscovery = LanDiscoveryManager(
        context = context,
        selfDeviceId = identity.deviceId,
        selfFingerprint = identity.fingerprint,
        getDisplayName = getDisplayName,
        getTcpPort = { tcpPort },
        onPeerFound = { peer -> registerDiscoveredPeer(peer) },
        onPeerLost = { suffix -> removeDiscoveredPeerBySuffix(suffix) },
    )

    val wifiDirectManager = WifiDirectManager(
        context = context,
        onPeersChanged = { p2pPeers ->
            _discoveredPeers.update { current ->
                val mutable = current.toMutableMap()
                p2pPeers.forEach { p -> mutable[p.deviceId] = p }
                mutable
            }
        },
        onStatusChanged = { status ->
            connectivityMonitor.updateTransportFlags(wifiDirectStatus = status)
        },
        onGroupConnected = { ownerIp, isGroupOwner ->
            connectivityMonitor.refresh()
            if (!isGroupOwner) {
                connectToHost(ownerIp, RELAY_TCP_PORT, TransportType.WIFI_DIRECT)
            }
        },
    )

    private data class PeerSession(
        val deviceId: String,
        val displayName: String,
        val deviceType: String,
        val host: String,
        val port: Int,
        val transport: TransportType,
        val fingerprint: String,
        val sessionKey: ByteArray,
        val socket: Socket,
        val writer: BufferedWriter,
    ) {
        @Synchronized
        fun writeLine(jsonLine: String) {
            writer.write(jsonLine)
            writer.newLine()
            writer.flush()
        }
    }

    private data class IncomingFileState(
        val transferId: String,
        val convId: String,
        val fileName: String,
        val mimeType: String,
        val expectedSize: Long,
        val expectedSha256: String,
        val file: File,
        val output: FileOutputStream,
        val digest: MessageDigest,
        var receivedBytes: Long = 0L,
        val peerName: String,
    )

    fun startCoreNetworking(enableDiscovery: Boolean = true, enableWifiDirect: Boolean = true) {
        connectivityMonitor.start()
        startTcpServer()
        walkieEngine.startLiveReceiver(scope)
        if (enableDiscovery) {
            setDiscoveryActive(true)
        }
        if (enableWifiDirect) {
            wifiDirectManager.start()
        }
        scope.launch {
            kotlinx.coroutines.delay(1500)
            reconnectTrustedDevices()
        }
    }

    fun setDiscoveryActive(enabled: Boolean) {
        if (enabled) {
            lanDiscovery.start(scope)
            connectivityMonitor.updateTransportFlags(isDiscoveryActive = true)
        } else {
            lanDiscovery.stop()
            connectivityMonitor.updateTransportFlags(isDiscoveryActive = false)
        }
    }

    fun triggerManualScan() {
        connectivityMonitor.refresh()
        if (!connectivityMonitor.state.value.isDiscoveryActive) {
            setDiscoveryActive(true)
        }
        lanDiscovery.sendManualBeacon(scope)
        wifiDirectManager.discoverPeers()
        reconnectTrustedDevices()
        _statusToast.tryEmit("Scanning nearby Wi-Fi & LAN devices…")
    }

    fun stopAll() {
        lanDiscovery.stop()
        wifiDirectManager.stop()
        walkieEngine.release()
        connectivityMonitor.stop()
        serverJob?.cancel()
        runCatching { serverSocket?.close() }
        activeSessions.values.forEach { runCatching { it.socket.close() } }
        activeSessions.clear()
    }

    fun connectedPeerHosts(): List<String> = activeSessions.values.map { it.host }.distinct()

    fun getTcpPort(): Int = tcpPort

    private fun startTcpServer() {
        if (serverJob?.isActive == true) return
        serverJob = scope.launch {
            try {
                val ss = runCatching { ServerSocket(RELAY_TCP_PORT) }.getOrElse { ServerSocket(0) }
                serverSocket = ss
                tcpPort = ss.localPort
                connectivityMonitor.updateTransportFlags(
                    isServerRunning = true,
                    transportPort = tcpPort,
                    clearError = true,
                )
                Log.d(TAG, "TCP server listening on port $tcpPort")
                while (isActive) {
                    val socket = ss.accept()
                    launch { handleIncomingSocket(socket) }
                }
            } catch (e: Exception) {
                connectivityMonitor.updateTransportFlags(
                    isServerRunning = false,
                    lastError = "Local server stopped: ${e.message}",
                )
            }
        }
    }

    fun connectToPeer(peer: NearbyPeer) {
        if (peer.transport == TransportType.WIFI_DIRECT && peer.host.isNullOrBlank() && !peer.p2pAddress.isNullOrBlank()) {
            wifiDirectManager.connectToDevice(peer.p2pAddress)
            return
        }
        val host = peer.host ?: run {
            _statusToast.tryEmit("Waiting for IP address for ${peer.displayName}")
            return
        }
        connectToHost(host, peer.port, peer.transport)
    }

    fun connectToHost(host: String, port: Int = RELAY_TCP_PORT, transport: TransportType = TransportType.LOCAL_LAN) {
        val cleanHost = host.trim()
        if (cleanHost.isBlank()) return
        scope.launch {
            try {
                val socket = Socket()
                socket.connect(InetSocketAddress(cleanHost, port), 5000)
                val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
                val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8))
                val nonce = identity.randomNonceBase64()
                writer.write(ProtocolJson.helloFrame(identity.deviceId, getDisplayName(), identity.publicKeyBase64, nonce))
                writer.newLine()
                writer.flush()

                val ackLine = withTimeoutOrNull(30_000L) { reader.readLine() }
                    ?: run {
                        socket.close()
                        _statusToast.tryEmit("Connection timed out waiting for peer approval")
                        return@launch
                    }
                val ack = JSONObject(ackLine)
                if (ack.optString("type") != "HELLO_ACK" || !ack.optBoolean("accepted", false)) {
                    socket.close()
                    _statusToast.tryEmit(ack.optString("reason", "Connection declined"))
                    return@launch
                }
                val peerId = ack.optString("deviceId").ifBlank { UUID.randomUUID().toString().take(12) }
                val peerName = ack.optString("name", "Relay Peer")
                val peerType = ack.optString("deviceType", "ANDROID")
                val peerPub = ack.optString("pubKey")
                val sessionKey = identity.deriveSessionKey(peerPub)
                val fp = identity.fingerprintFor(peerPub)

                val session = PeerSession(
                    deviceId = peerId,
                    displayName = peerName,
                    deviceType = peerType,
                    host = cleanHost,
                    port = port,
                    transport = transport,
                    fingerprint = fp,
                    sessionKey = sessionKey,
                    socket = socket,
                    writer = writer,
                )
                registerSessionAndFlushQueue(session, peerPub)
                _statusToast.tryEmit("Encrypted link active with $peerName")
                readSessionLoop(session, reader)
            } catch (e: Exception) {
                Log.w(TAG, "Outbound connect failed: ${e.message}")
                _statusToast.tryEmit("Could not connect to $cleanHost:$port")
            }
        }
    }

    private suspend fun handleIncomingSocket(socket: Socket) {
        val remoteIp = socket.inetAddress?.hostAddress ?: "unknown"
        try {
            val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
            val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8))
            val helloLine = withTimeoutOrNull(10_000L) { reader.readLine() } ?: run {
                socket.close(); return
            }
            val hello = JSONObject(helloLine)
            if (hello.optString("type") != "HELLO") {
                socket.close(); return
            }
            val ver = hello.optInt("ver", 0)
            if (ver != RELAY_PROTOCOL_VERSION) {
                writer.write(ProtocolJson.helloAckFrame(identity.deviceId, getDisplayName(), identity.publicKeyBase64, false, "Protocol version mismatch"))
                writer.newLine(); writer.flush(); socket.close(); return
            }
            val peerId = hello.optString("deviceId")
            val peerName = hello.optString("name", "Nearby Peer")
            val peerType = hello.optString("deviceType", "ANDROID")
            val peerPub = hello.optString("pubKey")
            val fp = identity.fingerprintFor(peerPub)

            val existing = database.trustedDeviceDao().getById(peerId)
            if (existing?.isBlocked == true) {
                writer.write(ProtocolJson.helloAckFrame(identity.deviceId, getDisplayName(), identity.publicKeyBase64, false, "Blocked"))
                writer.newLine(); writer.flush(); socket.close(); return
            }

            val accepted = if (existing?.isTrusted == true && isAutoAcceptTrusted()) {
                true
            } else {
                val reqId = UUID.randomUUID().toString()
                val deferred = CompletableDeferred<Boolean>()
                pendingApprovals[reqId] = deferred
                _pendingConnection.value = PendingConnectionRequest(
                    requestId = reqId,
                    deviceId = peerId,
                    displayName = peerName,
                    deviceType = peerType,
                    fingerprint = fp,
                    host = remoteIp,
                    publicKeyBase64 = peerPub,
                )
                val decision = withTimeoutOrNull(45_000L) { deferred.await() } ?: false
                pendingApprovals.remove(reqId)
                if (_pendingConnection.value?.requestId == reqId) {
                    _pendingConnection.value = null
                }
                decision
            }

            if (!accepted) {
                writer.write(ProtocolJson.helloAckFrame(identity.deviceId, getDisplayName(), identity.publicKeyBase64, false, "User declined"))
                writer.newLine(); writer.flush(); socket.close(); return
            }

            writer.write(ProtocolJson.helloAckFrame(identity.deviceId, getDisplayName(), identity.publicKeyBase64, true))
            writer.newLine(); writer.flush()

            val sessionKey = identity.deriveSessionKey(peerPub)
            val session = PeerSession(
                deviceId = peerId,
                displayName = peerName,
                deviceType = peerType,
                host = remoteIp,
                port = RELAY_TCP_PORT,
                transport = TransportType.LOCAL_LAN,
                fingerprint = fp,
                sessionKey = sessionKey,
                socket = socket,
                writer = writer,
            )
            registerSessionAndFlushQueue(session, peerPub)
            readSessionLoop(session, reader)
        } catch (e: Exception) {
            Log.d(TAG, "Incoming socket closed: ${e.message}")
            runCatching { socket.close() }
        }
    }

    fun respondToConnectionRequest(requestId: String, accept: Boolean) {
        pendingApprovals[requestId]?.complete(accept)
    }

    private suspend fun registerSessionAndFlushQueue(session: PeerSession, peerPubKey: String) {
        activeSessions[session.deviceId] = session
        connectivityMonitor.updateTransportFlags(activeConnectionsCount = activeSessions.size)
        database.trustedDeviceDao().upsert(
            TrustedDeviceEntity(
                deviceId = session.deviceId,
                displayName = session.displayName,
                deviceType = session.deviceType,
                publicKeyBase64 = peerPubKey,
                fingerprint = session.fingerprint,
                lastKnownIp = session.host,
                lastKnownPort = session.port,
                lastSeenAt = System.currentTimeMillis(),
                isTrusted = true,
            )
        )
        _discoveredPeers.update { map ->
            map + (session.deviceId to NearbyPeer(
                deviceId = session.deviceId,
                displayName = session.displayName,
                deviceType = session.deviceType,
                host = session.host,
                port = session.port,
                transport = session.transport,
                fingerprint = session.fingerprint,
                publicKeyBase64 = peerPubKey,
                isConnected = true,
                isTrusted = true,
            ))
        }
        val convId = "local_${session.deviceId}"
        val existingConv = database.conversationDao().getById(convId)
        if (existingConv == null) {
            database.conversationDao().upsert(
                ConversationEntity(
                    id = convId,
                    title = session.displayName,
                    isGroup = false,
                    transportType = session.transport.name,
                    remotePeerId = session.deviceId,
                    remoteHost = session.host,
                    remotePort = session.port,
                    lastMessagePreview = "Encrypted local connection established",
                    lastMessageTimestamp = System.currentTimeMillis(),
                    isPeerConnected = true,
                    peerFingerprint = session.fingerprint,
                    avatarSeed = session.deviceId.hashCode(),
                )
            )
        } else {
            database.conversationDao().updatePeerConnection(session.deviceId, true, session.host, session.port)
        }
        drainOfflineQueueForPeer(session)
    }

    private suspend fun readSessionLoop(session: PeerSession, reader: BufferedReader) {
        try {
            while (scope.isActive) {
                val line = reader.readLine() ?: break
                val env = runCatching { JSONObject(line) }.getOrNull() ?: continue
                if (env.optString("type") != "SECURE_FRAME") continue
                val nonce = env.optString("nonce")
                val ts = env.optLong("ts", 0L)
                if (!identity.validateFreshnessAndRecord(nonce, ts)) continue
                val ct = env.optString("ct")
                val decrypted = runCatching { identity.decryptAesGcm(session.sessionKey, nonce, ct) }.getOrNull()
                    ?: continue
                handleInnerFrame(session, JSONObject(decrypted))
            }
        } finally {
            activeSessions.remove(session.deviceId)
            connectivityMonitor.updateTransportFlags(activeConnectionsCount = activeSessions.size)
            runCatching { session.socket.close() }
            database.conversationDao().updatePeerConnection(session.deviceId, false, session.host, session.port)
            _discoveredPeers.update { map ->
                val prev = map[session.deviceId] ?: return@update map
                map + (session.deviceId to prev.copy(isConnected = false))
            }
        }
    }

    private suspend fun handleInnerFrame(session: PeerSession, json: JSONObject) {
        when (json.optString("type")) {
            "CHAT_MSG" -> {
                val msgId = json.optString("msgId").ifBlank { UUID.randomUUID().toString() }
                val roomCode = json.optString("roomCode").takeIf { it.isNotBlank() }
                val convId = if (roomCode != null) "room_$roomCode" else "local_${session.deviceId}"
                val msgType = json.optString("msgType", MessageType.TEXT.name)
                val content = json.optString("content")
                val replyPreview = json.optString("replyPreview").takeIf { it.isNotBlank() }
                val ts = json.optLong("ts", System.currentTimeMillis())

                if (roomCode != null && database.conversationDao().getById(convId) == null) {
                    database.conversationDao().upsert(
                        ConversationEntity(
                            id = convId,
                            title = json.optString("roomTitle", "Room $roomCode"),
                            isGroup = true,
                            transportType = TransportType.LOCAL_ROOM.name,
                            roomCode = roomCode,
                            lastMessagePreview = content.take(120),
                            lastMessageTimestamp = ts,
                            isPeerConnected = true,
                            avatarSeed = roomCode.hashCode(),
                        )
                    )
                }

                val inserted = database.messageDao().insertIgnore(
                    MessageEntity(
                        id = msgId,
                        conversationId = convId,
                        senderId = session.deviceId,
                        senderName = session.displayName,
                        isOutgoing = false,
                        content = content,
                        type = msgType,
                        status = MessageStatus.DELIVERED.name,
                        transport = session.transport.name,
                        timestamp = ts,
                        replyPreview = replyPreview,
                        isEncrypted = true,
                    )
                )
                if (inserted > 0L) {
                    database.conversationDao().updateLastMessageAndIncrementUnread(convId, content.take(120), ts)
                    val conv = database.conversationDao().getById(convId)
                    if (conv?.isMuted != true) {
                        notificationHelper?.showMessage(session.displayName, content, convId)
                    }
                    sendEncrypted(
                        session,
                        JSONObject().apply {
                            put("type", "MSG_ACK")
                            put("msgId", msgId)
                            put("status", MessageStatus.DELIVERED.name)
                        }
                    )
                }
            }

            "MSG_ACK" -> {
                val msgId = json.optString("msgId")
                val status = json.optString("status", MessageStatus.DELIVERED.name)
                if (msgId.isNotBlank()) {
                    database.messageDao().updateStatus(msgId, status)
                }
            }

            "QUICK_SHARE" -> {
                if (!isClipboardReceiveAllowed()) {
                    sendEncrypted(
                        session,
                        JSONObject().apply {
                            put("type", "QUICK_SHARE_ACK")
                            put("shareId", json.optString("shareId"))
                            put("status", "REJECTED")
                        }
                    )
                    return
                }
                val shareId = json.optString("shareId", UUID.randomUUID().toString())
                val contentType = json.optString("contentType", "TEXT")
                val body = json.optString("body")
                val preview = json.optString("preview", body.take(120))
                database.quickShareDao().upsert(
                    QuickShareHistoryEntity(
                        id = shareId,
                        peerId = session.deviceId,
                        peerName = session.displayName,
                        direction = "RECEIVED",
                        contentType = contentType,
                        preview = preview,
                        fullContent = body,
                        timestamp = System.currentTimeMillis(),
                        status = "PENDING",
                    )
                )
                _incomingQuickShare.value = IncomingQuickShare(
                    shareId = shareId,
                    senderId = session.deviceId,
                    senderName = session.displayName,
                    contentType = contentType,
                    preview = preview,
                    fullContent = body,
                )
                notificationHelper?.showQuickShare(session.displayName, preview, shareId)
            }

            "QUICK_SHARE_ACK" -> {
                val shareId = json.optString("shareId")
                val status = json.optString("status", "COMPLETED")
                if (shareId.isNotBlank()) {
                    database.quickShareDao().updateStatus(shareId, status)
                    _statusToast.tryEmit("Quick Share $status by ${session.displayName}")
                }
            }

            "EMERGENCY_BROADCAST" -> {
                val alertId = json.optString("alertId", UUID.randomUUID().toString())
                val text = json.optString("message")
                val ts = json.optLong("ts", System.currentTimeMillis())
                val convId = "local_${session.deviceId}"
                database.messageDao().insertIgnore(
                    MessageEntity(
                        id = alertId,
                        conversationId = convId,
                        senderId = session.deviceId,
                        senderName = session.displayName,
                        isOutgoing = false,
                        content = text,
                        type = MessageType.EMERGENCY.name,
                        status = MessageStatus.DELIVERED.name,
                        transport = session.transport.name,
                        timestamp = ts,
                        isEncrypted = true,
                    )
                )
                database.conversationDao().updateLastMessageAndIncrementUnread(convId, "ALERT: ${text.take(80)}", ts)
                _emergencyAlerts.tryEmit(EmergencyAlertEvent(alertId, session.displayName, text, ts))
                notificationHelper?.showEmergencyAlert(session.displayName, text, alertId)
            }

            "ROOM_JOIN" -> {
                val roomCode = json.optString("roomCode").uppercase().take(6)
                if (roomCode.isBlank()) return
                val convId = "room_$roomCode"
                val existing = database.conversationDao().getById(convId)
                if (existing != null) {
                    val newCount = (existing.memberCount + 1).coerceAtMost(250)
                    database.conversationDao().updateMemberCount(convId, newCount)
                } else {
                    database.conversationDao().upsert(
                        ConversationEntity(
                            id = convId,
                            title = json.optString("roomTitle", "Room $roomCode"),
                            isGroup = true,
                            transportType = TransportType.LOCAL_ROOM.name,
                            roomCode = roomCode,
                            lastMessagePreview = "${session.displayName} joined",
                            lastMessageTimestamp = System.currentTimeMillis(),
                            memberCount = 2,
                            isPeerConnected = true,
                            avatarSeed = roomCode.hashCode(),
                        )
                    )
                }
                _statusToast.tryEmit("${session.displayName} joined room $roomCode")
            }

            "ROOM_ANNOUNCE" -> {
                val roomCode = json.optString("roomCode").uppercase().take(6)
                val msgId = json.optString("msgId").ifBlank { UUID.randomUUID().toString() }
                val content = json.optString("content")
                val ts = json.optLong("ts", System.currentTimeMillis())
                if (roomCode.isBlank() || content.isBlank()) return
                val convId = "room_$roomCode"
                if (database.conversationDao().getById(convId) == null) {
                    database.conversationDao().upsert(
                        ConversationEntity(
                            id = convId,
                            title = json.optString("roomTitle", "Room $roomCode"),
                            isGroup = true,
                            transportType = TransportType.LOCAL_ROOM.name,
                            roomCode = roomCode,
                            lastMessagePreview = "Announcement: ${content.take(80)}",
                            lastMessageTimestamp = ts,
                            isPeerConnected = true,
                            avatarSeed = roomCode.hashCode(),
                        )
                    )
                }
                val inserted = database.messageDao().insertIgnore(
                    MessageEntity(
                        id = msgId,
                        conversationId = convId,
                        senderId = session.deviceId,
                        senderName = session.displayName,
                        isOutgoing = false,
                        content = content,
                        type = MessageType.ANNOUNCEMENT.name,
                        status = MessageStatus.DELIVERED.name,
                        transport = session.transport.name,
                        timestamp = ts,
                        isEncrypted = true,
                    )
                )
                if (inserted > 0L) {
                    database.conversationDao().updateLastMessageAndIncrementUnread(convId, "Announcement: ${content.take(80)}", ts)
                    val conv = database.conversationDao().getById(convId)
                    if (conv?.isMuted != true) {
                        notificationHelper?.showMessage("${conv?.title ?: "Room $roomCode"} Announcement", content, convId)
                    }
                }
            }

            "VOICE_NOTE" -> {
                val msgId = json.optString("msgId", UUID.randomUUID().toString())
                val durationMs = json.optLong("durationMs", 0L)
                val b64 = json.optString("audioB64")
                val bytes = runCatching { Base64.decode(b64, Base64.NO_WRAP) }.getOrNull() ?: return
                val dir = File(context.filesDir, "voice").apply { mkdirs() }
                val outFile = File(dir, "rx_${msgId.take(8)}.wav")
                outFile.writeBytes(bytes)
                val convId = "local_${session.deviceId}"
                database.messageDao().insertIgnore(
                    MessageEntity(
                        id = msgId,
                        conversationId = convId,
                        senderId = session.deviceId,
                        senderName = session.displayName,
                        isOutgoing = false,
                        content = "Voice message (${(durationMs / 1000).coerceAtLeast(1)}s)",
                        type = MessageType.VOICE.name,
                        status = MessageStatus.DELIVERED.name,
                        transport = session.transport.name,
                        timestamp = System.currentTimeMillis(),
                        attachmentUri = outFile.absolutePath,
                        attachmentSizeBytes = bytes.size.toLong(),
                        voiceDurationMs = durationMs,
                        isEncrypted = true,
                    )
                )
                database.conversationDao().updateLastMessageAndIncrementUnread(convId, "Voice message", System.currentTimeMillis())
                if (database.conversationDao().getById(convId)?.isMuted != true) {
                    notificationHelper?.showMessage(session.displayName, "Voice message (${(durationMs / 1000).coerceAtLeast(1)}s)", convId)
                }
            }

            "FILE_META" -> {
                val transferId = json.optString("transferId")
                val fileName = json.optString("fileName", "received_file").replace(Regex("[^a-zA-Z0-9._-]"), "_")
                val expectedSize = json.optLong("sizeBytes", 0L)
                if (expectedSize <= 0L || expectedSize > RELAY_MAX_FILE_BYTES) return
                val dir = File(context.filesDir, "received").apply { mkdirs() }
                val targetFile = File(dir, "${transferId.take(6)}_$fileName")
                val state = IncomingFileState(
                    transferId = transferId,
                    convId = "local_${session.deviceId}",
                    fileName = fileName,
                    mimeType = json.optString("mimeType", "application/octet-stream"),
                    expectedSize = expectedSize,
                    expectedSha256 = json.optString("sha256"),
                    file = targetFile,
                    output = FileOutputStream(targetFile),
                    digest = MessageDigest.getInstance("SHA-256"),
                    peerName = session.displayName,
                )
                activeIncomingFiles[transferId] = state
                updateTransferProgress(FileTransferProgress(transferId, fileName, 0L, expectedSize, false, session.displayName))
            }

            "FILE_CHUNK" -> {
                val transferId = json.optString("transferId")
                if (cancelledTransfers.contains(transferId)) return
                val state = activeIncomingFiles[transferId] ?: return
                val chunk = runCatching { Base64.decode(json.optString("data"), Base64.NO_WRAP) }.getOrNull() ?: return
                state.output.write(chunk)
                state.digest.update(chunk)
                state.receivedBytes += chunk.size
                updateTransferProgress(
                    FileTransferProgress(transferId, state.fileName, state.receivedBytes, state.expectedSize, false, state.peerName)
                )
            }

            "FILE_CANCEL" -> {
                val transferId = json.optString("transferId")
                if (transferId.isBlank()) return
                cancelledTransfers.add(transferId)
                val state = activeIncomingFiles.remove(transferId)
                if (state != null) {
                    runCatching { state.output.close() }
                    runCatching { state.file.delete() }
                    updateTransferProgress(
                        FileTransferProgress(
                            transferId = transferId,
                            fileName = state.fileName,
                            bytesTransferred = state.receivedBytes,
                            totalBytes = state.expectedSize,
                            isOutgoing = false,
                            peerName = state.peerName,
                            isCancelled = true,
                        )
                    )
                }
            }

            "FILE_DONE" -> {
                val transferId = json.optString("transferId")
                val state = activeIncomingFiles.remove(transferId) ?: return
                runCatching { state.output.flush(); state.output.close() }
                if (cancelledTransfers.remove(transferId)) {
                    runCatching { state.file.delete() }
                    return
                }
                val actualHex = state.digest.digest().joinToString("") { "%02x".format(it) }
                val valid = state.expectedSha256.isBlank() || actualHex.equals(state.expectedSha256, ignoreCase = true)
                if (valid) {
                    val isImg = state.mimeType.startsWith("image/")
                    database.messageDao().insertIgnore(
                        MessageEntity(
                            id = transferId,
                            conversationId = state.convId,
                            senderId = session.deviceId,
                            senderName = session.displayName,
                            isOutgoing = false,
                            content = state.fileName,
                            type = if (isImg) MessageType.IMAGE.name else MessageType.FILE.name,
                            status = MessageStatus.DELIVERED.name,
                            transport = session.transport.name,
                            timestamp = System.currentTimeMillis(),
                            attachmentUri = state.file.absolutePath,
                            attachmentName = state.fileName,
                            attachmentSizeBytes = state.receivedBytes,
                            attachmentMimeType = state.mimeType,
                            isEncrypted = true,
                        )
                    )
                    database.conversationDao().updateLastMessageAndIncrementUnread(state.convId, "File: ${state.fileName}", System.currentTimeMillis())
                    if (database.conversationDao().getById(state.convId)?.isMuted != true) {
                        notificationHelper?.showMessage(session.displayName, "Sent file: ${state.fileName}", state.convId)
                    }
                } else {
                    state.file.delete()
                }
                updateTransferProgress(
                    FileTransferProgress(
                        transferId = transferId,
                        fileName = state.fileName,
                        bytesTransferred = state.receivedBytes,
                        totalBytes = state.expectedSize,
                        isOutgoing = false,
                        peerName = state.peerName,
                        isCompleted = valid,
                        isFailed = !valid,
                    )
                )
            }

            "CALL_SIGNAL" -> {
                val action = json.optString("action")
                val callId = json.optString("callId", UUID.randomUUID().toString())
                val isVideo = json.optBoolean("isVideo", false)
                when (action) {
                    "RING" -> {
                        _activeCall.value = ActiveLocalCall(
                            callId = callId,
                            peerId = session.deviceId,
                            peerName = session.displayName,
                            peerHost = session.host,
                            isVideo = isVideo,
                            isOutgoing = false,
                            state = "INCOMING",
                        )
                    }
                    "ACCEPT" -> {
                        _activeCall.update { it?.copy(state = "CONNECTED", startedAt = System.currentTimeMillis()) }
                        walkieEngine.startLiveTransmit(scope, listOf(session.host))
                    }
                    "REJECT", "END" -> {
                        walkieEngine.stopLiveTransmit()
                        _activeCall.value = null
                    }
                }
            }
        }
    }

    private fun sendEncrypted(session: PeerSession, inner: JSONObject): Boolean {
        return runCatching {
            val encrypted = identity.encryptAesGcm(session.sessionKey, inner.toString())
            val envelope = ProtocolJson.secureEnvelope(
                senderId = identity.deviceId,
                nonceBase64 = encrypted.nonceBase64,
                ciphertextBase64 = encrypted.ciphertextBase64,
            )
            session.writeLine(envelope)
            true
        }.getOrDefault(false)
    }

    suspend fun sendChatMessage(conversation: ConversationEntity, message: MessageEntity): MessageStatus {
        val payload = JSONObject().apply {
            put("type", "CHAT_MSG")
            put("msgId", message.id)
            put("content", message.content)
            put("msgType", message.type)
            put("ts", message.timestamp)
            message.replyPreview?.let { put("replyPreview", it) }
            conversation.roomCode?.let {
                put("roomCode", it)
                put("roomTitle", conversation.title)
            }
        }
        return if (conversation.isGroup && conversation.roomCode != null) {
            val targets = activeSessions.values
            if (targets.isEmpty()) {
                MessageStatus.QUEUED
            } else {
                var anySent = false
                targets.forEach { if (sendEncrypted(it, payload)) anySent = true }
                if (anySent) MessageStatus.SENT else MessageStatus.QUEUED
            }
        } else {
            val session = conversation.remotePeerId?.let { activeSessions[it] }
            if (session != null && sendEncrypted(session, payload)) {
                MessageStatus.SENT
            } else {
                MessageStatus.QUEUED
            }
        }
    }

    suspend fun sendReadReceipt(peerId: String, msgId: String) {
        val session = activeSessions[peerId] ?: return
        scope.launch {
            sendEncrypted(
                session,
                JSONObject().apply {
                    put("type", "MSG_ACK")
                    put("msgId", msgId)
                    put("status", MessageStatus.READ.name)
                }
            )
        }
    }

    suspend fun sendQuickShare(peerId: String, contentType: String, content: String): Boolean {
        val shareId = UUID.randomUUID().toString()
        val peer = _discoveredPeers.value[peerId]
        val session = activeSessions[peerId]
        val entry = QuickShareHistoryEntity(
            id = shareId,
            peerId = peerId,
            peerName = session?.displayName ?: peer?.displayName ?: "Nearby Peer",
            direction = "SENT",
            contentType = contentType,
            preview = content.take(120),
            fullContent = content,
            timestamp = System.currentTimeMillis(),
            status = if (session != null) "PENDING" else "FAILED",
        )
        database.quickShareDao().upsert(entry)
        if (session == null) {
            _statusToast.tryEmit("Connect to peer first to send Quick Share")
            return false
        }
        val ok = withContext(Dispatchers.IO) {
            sendEncrypted(
                session,
                JSONObject().apply {
                    put("type", "QUICK_SHARE")
                    put("shareId", shareId)
                    put("contentType", contentType)
                    put("preview", content.take(120))
                    put("body", content)
                }
            )
        }
        if (!ok) database.quickShareDao().updateStatus(shareId, "FAILED")
        return ok
    }

    suspend fun respondToIncomingQuickShare(accept: Boolean) {
        val current = _incomingQuickShare.value ?: return
        _incomingQuickShare.value = null
        val status = if (accept) "ACCEPTED" else "REJECTED"
        database.quickShareDao().updateStatus(current.shareId, status)
        activeSessions[current.senderId]?.let { session ->
            scope.launch {
                sendEncrypted(
                    session,
                    JSONObject().apply {
                        put("type", "QUICK_SHARE_ACK")
                        put("shareId", current.shareId)
                        put("status", status)
                    }
                )
            }
        }
    }

    suspend fun sendEmergencyBroadcast(message: String): Int {
        val alertId = UUID.randomUUID().toString()
        val ts = System.currentTimeMillis()
        val payload = JSONObject().apply {
            put("type", "EMERGENCY_BROADCAST")
            put("alertId", alertId)
            put("message", message.trim())
            put("ts", ts)
        }
        var sentCount = 0
        withContext(Dispatchers.IO) {
            activeSessions.values.forEach { session ->
                if (sendEncrypted(session, payload)) sentCount++
            }
        }
        _emergencyAlerts.tryEmit(EmergencyAlertEvent(alertId, "You (Broadcast)", message.trim(), ts))
        return sentCount
    }

    suspend fun sendVoiceNoteToPeerOrRoom(conversation: ConversationEntity, file: File, durationMs: Long) {
        val bytes = withContext(Dispatchers.IO) { file.readBytes() }
        val msgId = UUID.randomUUID().toString()
        val msg = MessageEntity(
            id = msgId,
            conversationId = conversation.id,
            senderId = identity.deviceId,
            senderName = getDisplayName(),
            isOutgoing = true,
            content = "Voice message (${(durationMs / 1000).coerceAtLeast(1)}s)",
            type = MessageType.VOICE.name,
            status = MessageStatus.SENDING.name,
            transport = conversation.transportType,
            timestamp = System.currentTimeMillis(),
            attachmentUri = file.absolutePath,
            attachmentSizeBytes = bytes.size.toLong(),
            voiceDurationMs = durationMs,
            isEncrypted = true,
        )
        database.messageDao().upsert(msg)
        database.conversationDao().updateLastMessage(conversation.id, msg.content, msg.timestamp)

        val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
        val frame = JSONObject().apply {
            put("type", "VOICE_NOTE")
            put("msgId", msgId)
            put("durationMs", durationMs)
            put("audioB64", b64)
        }
        val sent = withContext(Dispatchers.IO) {
            val targets = if (conversation.isGroup) activeSessions.values.toList()
            else listOfNotNull(conversation.remotePeerId?.let { activeSessions[it] })
            targets.any { sendEncrypted(it, frame) }
        }
        database.messageDao().updateStatus(msgId, if (sent) MessageStatus.SENT.name else MessageStatus.QUEUED.name)
    }

    fun sendFileFromUri(conversation: ConversationEntity, uri: Uri, displayName: String, mimeType: String) {
        scope.launch {
            val bytes = runCatching {
                context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            }.getOrNull() ?: run {
                _statusToast.tryEmit("Unable to read selected file")
                return@launch
            }
            if (bytes.size > RELAY_MAX_FILE_BYTES) {
                _statusToast.tryEmit("File exceeds 25 MB local transfer limit")
                return@launch
            }
            val transferId = UUID.randomUUID().toString()
            val shaHex = DeviceIdentityManager.sha256Hex(bytes)
            val isImg = mimeType.startsWith("image/")
            val localCopy = File(File(context.filesDir, "sent").apply { mkdirs() }, "${transferId.take(6)}_$displayName")
            runCatching { localCopy.writeBytes(bytes) }

            database.messageDao().upsert(
                MessageEntity(
                    id = transferId,
                    conversationId = conversation.id,
                    senderId = identity.deviceId,
                    senderName = getDisplayName(),
                    isOutgoing = true,
                    content = displayName,
                    type = if (isImg) MessageType.IMAGE.name else MessageType.FILE.name,
                    status = MessageStatus.SENDING.name,
                    transport = conversation.transportType,
                    timestamp = System.currentTimeMillis(),
                    attachmentUri = localCopy.absolutePath,
                    attachmentName = displayName,
                    attachmentSizeBytes = bytes.size.toLong(),
                    attachmentMimeType = mimeType,
                    isEncrypted = true,
                )
            )
            database.conversationDao().updateLastMessage(conversation.id, "File: $displayName", System.currentTimeMillis())

            val session = conversation.remotePeerId?.let { activeSessions[it] }
            if (session == null) {
                database.messageDao().updateStatus(transferId, MessageStatus.QUEUED.name)
                _statusToast.tryEmit("File saved locally; connect peer to transfer")
                return@launch
            }

            updateTransferProgress(FileTransferProgress(transferId, displayName, 0L, bytes.size.toLong(), true, session.displayName))
            val metaOk = sendEncrypted(
                session,
                JSONObject().apply {
                    put("type", "FILE_META")
                    put("transferId", transferId)
                    put("fileName", displayName)
                    put("mimeType", mimeType)
                    put("sizeBytes", bytes.size.toLong())
                    put("sha256", shaHex)
                }
            )
            if (!metaOk) {
                database.messageDao().updateStatus(transferId, MessageStatus.FAILED.name)
                return@launch
            }
            var offset = 0
            val chunkSize = 24 * 1024
            while (offset < bytes.size) {
                if (cancelledTransfers.remove(transferId)) {
                    sendEncrypted(session, JSONObject().apply { put("type", "FILE_CANCEL"); put("transferId", transferId) })
                    database.messageDao().updateStatus(transferId, MessageStatus.FAILED.name)
                    updateTransferProgress(
                        FileTransferProgress(transferId, displayName, offset.toLong(), bytes.size.toLong(), true, session.displayName, isCancelled = true)
                    )
                    return@launch
                }
                val end = (offset + chunkSize).coerceAtMost(bytes.size)
                val slice = bytes.copyOfRange(offset, end)
                val ok = sendEncrypted(
                    session,
                    JSONObject().apply {
                        put("type", "FILE_CHUNK")
                        put("transferId", transferId)
                        put("data", Base64.encodeToString(slice, Base64.NO_WRAP))
                    }
                )
                if (!ok) {
                    database.messageDao().updateStatus(transferId, MessageStatus.FAILED.name)
                    updateTransferProgress(
                        FileTransferProgress(transferId, displayName, offset.toLong(), bytes.size.toLong(), true, session.displayName, isFailed = true)
                    )
                    return@launch
                }
                offset = end
                updateTransferProgress(FileTransferProgress(transferId, displayName, offset.toLong(), bytes.size.toLong(), true, session.displayName))
            }
            sendEncrypted(session, JSONObject().apply { put("type", "FILE_DONE"); put("transferId", transferId) })
            database.messageDao().updateStatus(transferId, MessageStatus.SENT.name)
            updateTransferProgress(FileTransferProgress(transferId, displayName, bytes.size.toLong(), bytes.size.toLong(), true, session.displayName, isCompleted = true))
        }
    }

    fun sendQuickShareFile(peerId: String, uri: Uri, displayName: String, mimeType: String) {
        scope.launch {
            val session = activeSessions[peerId]
            val peer = _discoveredPeers.value[peerId]
            val convId = "local_$peerId"
            var conv = database.conversationDao().getById(convId)
            if (conv == null) {
                conv = ConversationEntity(
                    id = convId,
                    title = session?.displayName ?: peer?.displayName ?: "Nearby Peer",
                    isGroup = false,
                    transportType = (session?.transport ?: peer?.transport ?: TransportType.LOCAL_LAN).name,
                    remotePeerId = peerId,
                    remoteHost = session?.host ?: peer?.host,
                    remotePort = session?.port ?: peer?.port ?: RELAY_TCP_PORT,
                    lastMessagePreview = "Quick Share: $displayName",
                    lastMessageTimestamp = System.currentTimeMillis(),
                    isPeerConnected = session != null,
                    avatarSeed = peerId.hashCode(),
                )
                database.conversationDao().upsert(conv)
            }
            database.quickShareDao().upsert(
                QuickShareHistoryEntity(
                    id = UUID.randomUUID().toString(),
                    peerId = peerId,
                    peerName = session?.displayName ?: peer?.displayName ?: "Nearby Peer",
                    direction = "SENT",
                    contentType = if (mimeType.startsWith("image/")) "IMAGE" else "FILE",
                    preview = displayName,
                    fullContent = uri.toString(),
                    timestamp = System.currentTimeMillis(),
                    status = if (session != null) "ACCEPTED" else "FAILED",
                )
            )
            sendFileFromUri(conv, uri, displayName, mimeType)
        }
    }

    fun cancelTransfer(transferId: String) {
        cancelledTransfers.add(transferId)
        val incoming = activeIncomingFiles.remove(transferId)
        if (incoming != null) {
            runCatching { incoming.output.close() }
            runCatching { incoming.file.delete() }
            updateTransferProgress(
                FileTransferProgress(
                    transferId = transferId,
                    fileName = incoming.fileName,
                    bytesTransferred = incoming.receivedBytes,
                    totalBytes = incoming.expectedSize,
                    isOutgoing = false,
                    peerName = incoming.peerName,
                    isCancelled = true,
                )
            )
        } else {
            val current = _transfers.value.firstOrNull { it.transferId == transferId }
            if (current != null && !current.isCompleted && !current.isFailed) {
                updateTransferProgress(current.copy(isCancelled = true))
            }
        }
        scope.launch {
            activeSessions.values.forEach { session ->
                sendEncrypted(session, JSONObject().apply { put("type", "FILE_CANCEL"); put("transferId", transferId) })
            }
        }
    }

    suspend fun sendRoomAnnouncement(conversation: ConversationEntity, text: String): MessageStatus {
        val code = conversation.roomCode ?: return MessageStatus.QUEUED
        val msgId = UUID.randomUUID().toString()
        val ts = System.currentTimeMillis()
        database.messageDao().upsert(
            MessageEntity(
                id = msgId,
                conversationId = conversation.id,
                senderId = identity.deviceId,
                senderName = getDisplayName(),
                isOutgoing = true,
                content = text.trim(),
                type = MessageType.ANNOUNCEMENT.name,
                status = MessageStatus.SENDING.name,
                transport = conversation.transportType,
                timestamp = ts,
                isEncrypted = true,
            )
        )
        database.conversationDao().updateLastMessage(conversation.id, "Announcement: ${text.trim().take(80)}", ts)
        val payload = JSONObject().apply {
            put("type", "ROOM_ANNOUNCE")
            put("msgId", msgId)
            put("roomCode", code)
            put("roomTitle", conversation.title)
            put("content", text.trim())
            put("ts", ts)
        }
        val anySent = withContext(Dispatchers.IO) {
            activeSessions.values.any { sendEncrypted(it, payload) }
        }
        val finalStatus = if (anySent) MessageStatus.SENT else MessageStatus.QUEUED
        database.messageDao().updateStatus(msgId, finalStatus.name)
        return finalStatus
    }

    fun notifyRoomJoined(roomCode: String, roomTitle: String) {
        scope.launch {
            val payload = JSONObject().apply {
                put("type", "ROOM_JOIN")
                put("roomCode", roomCode)
                put("roomTitle", roomTitle)
            }
            activeSessions.values.forEach { sendEncrypted(it, payload) }
        }
    }

    suspend fun flushAllQueuedMessages(): Int {
        val queued = database.messageDao().getQueuedMessages()
        var flushed = 0
        for (msg in queued) {
            val conv = database.conversationDao().getById(msg.conversationId) ?: continue
            val status = sendChatMessage(conv, msg)
            if (status == MessageStatus.SENT) {
                database.messageDao().updateStatus(msg.id, MessageStatus.SENT.name)
                flushed++
            }
        }
        return flushed
    }

    fun reconnectTrustedDevices() {
        scope.launch {
            val trusted = runCatching { database.trustedDeviceDao().getAutoReconnectDevices() }.getOrDefault(emptyList())
            for (device in trusted) {
                if (activeSessions.containsKey(device.deviceId)) continue
                val host = device.lastKnownIp ?: continue
                connectToHost(host, device.lastKnownPort, TransportType.LOCAL_LAN)
            }
        }
    }

    fun sendReadReceiptsForConversation(peerId: String, msgIds: List<String>) {
        val session = activeSessions[peerId] ?: return
        if (msgIds.isEmpty()) return
        scope.launch {
            msgIds.forEach { id ->
                sendEncrypted(
                    session,
                    JSONObject().apply {
                        put("type", "MSG_ACK")
                        put("msgId", id)
                        put("status", MessageStatus.READ.name)
                    }
                )
            }
        }
    }

    fun startLocalCall(peerId: String, peerName: String, isVideo: Boolean) {
        val session = activeSessions[peerId]
        val callId = UUID.randomUUID().toString()
        if (session == null) {
            _statusToast.tryEmit("Connect to $peerName over Wi-Fi/LAN first for local calls")
            return
        }
        _activeCall.value = ActiveLocalCall(
            callId = callId,
            peerId = peerId,
            peerName = peerName,
            peerHost = session.host,
            isVideo = isVideo,
            isOutgoing = true,
            state = "RINGING",
        )
        scope.launch {
            sendEncrypted(
                session,
                JSONObject().apply {
                    put("type", "CALL_SIGNAL")
                    put("action", "RING")
                    put("callId", callId)
                    put("isVideo", isVideo)
                }
            )
            database.callHistoryDao().insert(
                CallHistoryEntity(
                    id = callId,
                    peerId = peerId,
                    peerName = peerName,
                    isVideo = isVideo,
                    isOutgoing = true,
                    isMissed = false,
                    transport = session.transport.name,
                    startedAt = System.currentTimeMillis(),
                )
            )
        }
    }

    fun answerIncomingCall() {
        val call = _activeCall.value ?: return
        _activeCall.value = call.copy(state = "CONNECTED", startedAt = System.currentTimeMillis())
        walkieEngine.startLiveTransmit(scope, listOf(call.peerHost))
        activeSessions[call.peerId]?.let { session ->
            scope.launch {
                sendEncrypted(session, JSONObject().apply { put("type", "CALL_SIGNAL"); put("action", "ACCEPT"); put("callId", call.callId) })
            }
        }
    }

    fun endActiveCall() {
        val call = _activeCall.value ?: return
        walkieEngine.stopLiveTransmit()
        _activeCall.value = null
        activeSessions[call.peerId]?.let { session ->
            scope.launch {
                sendEncrypted(session, JSONObject().apply { put("type", "CALL_SIGNAL"); put("action", "END"); put("callId", call.callId) })
            }
        }
    }

    private suspend fun drainOfflineQueueForPeer(session: PeerSession) {
        val queued = database.messageDao().getQueuedMessages()
        var flushed = 0
        for (msg in queued) {
            val conv = database.conversationDao().getById(msg.conversationId) ?: continue
            if (conv.remotePeerId == session.deviceId || (conv.isGroup && conv.roomCode != null)) {
                val status = sendChatMessage(conv, msg)
                if (status == MessageStatus.SENT) {
                    database.messageDao().updateStatus(msg.id, MessageStatus.SENT.name)
                    flushed++
                }
            }
        }
        if (flushed > 0) {
            _statusToast.tryEmit("Delivered $flushed queued message(s) to ${session.displayName}")
        }
    }

    private fun registerDiscoveredPeer(peer: NearbyPeer) {
        _discoveredPeers.update { current ->
            val existing = current[peer.deviceId]
            val merged = if (existing?.isConnected == true) {
                peer.copy(isConnected = true, isTrusted = existing.isTrusted)
            } else {
                peer
            }
            current + (peer.deviceId to merged)
        }
    }

    private fun removeDiscoveredPeerBySuffix(suffix: String) {
        _discoveredPeers.update { current ->
            current.filterValues { !it.deviceId.startsWith(suffix) || it.isConnected }
        }
    }

    private fun updateTransferProgress(progress: FileTransferProgress) {
        _transfers.update { list ->
            val without = list.filterNot { it.transferId == progress.transferId }
            (listOf(progress) + without).take(10)
        }
    }

    companion object {
        private const val TAG = "OfflineTransport"
    }
}
