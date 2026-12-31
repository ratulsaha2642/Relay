package com.example.ui.viewmodel

import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AudioQuality
import com.example.data.local.ConversationEntity
import com.example.data.local.MessageEntity
import com.example.data.local.MessageType
import com.example.data.local.ThemeMode
import com.example.data.local.TransportType
import com.example.data.local.UserSettings
import com.example.data.online.OnlineConversation
import com.example.data.online.OnlineMessage
import com.example.di.RelayAppContainer
import com.example.transport.NearbyPeer
import com.example.transport.RelayQrCodec
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface RelayScreen {
    data object Chats : RelayScreen
    data object Nearby : RelayScreen
    data object Calls : RelayScreen
    data object Settings : RelayScreen
    data class ChatDetail(val conversationId: String, val isOnlineCloud: Boolean = false) : RelayScreen
    data object WalkieTalkie : RelayScreen
    data object QuickShare : RelayScreen
    data object LocalRooms : RelayScreen
    data object StarredMessages : RelayScreen
}

sealed interface OnlineSyncState {
    data object SignedOut : OnlineSyncState
    data object Loading : OnlineSyncState
    data class Connected(val conversations: List<OnlineConversation>) : OnlineSyncState
    data class Error(val message: String) : OnlineSyncState
}

enum class ChatFilter(val label: String) {
    ALL("All"),
    ONLINE("Online"),
    OFFLINE("Offline"),
    GROUPS("Groups"),
    UNREAD("Unread"),
}

class RelayViewModel(
    val container: RelayAppContainer,
) : ViewModel() {

    private val repo = container.repository
    private val transport = container.transport
    private val prefs = container.preferences
    private val auth: FirebaseAuth? = if (container.isFirebaseConfigured) {
        runCatching { Firebase.auth }.getOrNull()
    } else {
        null
    }

    private val _backStack = MutableStateFlow<List<RelayScreen>>(listOf(RelayScreen.Chats))
    val currentScreen: StateFlow<RelayScreen> = _backStack
        .map { it.lastOrNull() ?: RelayScreen.Chats }
        .stateIn(viewModelScope, SharingStarted.Eagerly, RelayScreen.Chats)

    private val _chatFilter = MutableStateFlow(ChatFilter.ALL)
    val chatFilter: StateFlow<ChatFilter> = _chatFilter.asStateFlow()

    private val _chatSearch = MutableStateFlow("")
    val chatSearch: StateFlow<String> = _chatSearch.asStateFlow()

    private val _sharedTextDraft = MutableStateFlow<String?>(null)
    val sharedTextDraft: StateFlow<String?> = _sharedTextDraft.asStateFlow()

    private val _snackbarMessage = MutableSharedFlow<String>(extraBufferCapacity = 12)
    val snackbarMessage = _snackbarMessage.asSharedFlow()

    private val _currentUser = MutableStateFlow<FirebaseUser?>(auth?.currentUser)
    val currentUser: StateFlow<FirebaseUser?> = _currentUser.asStateFlow()

    private val _onlineSyncState = MutableStateFlow<OnlineSyncState>(OnlineSyncState.SignedOut)
    val onlineSyncState: StateFlow<OnlineSyncState> = _onlineSyncState.asStateFlow()

    private val _onlineMessages = MutableStateFlow<List<OnlineMessage>>(emptyList())
    val onlineMessages: StateFlow<List<OnlineMessage>> = _onlineMessages.asStateFlow()

    private var onlineConvJob: Job? = null
    private var onlineMsgJob: Job? = null

    val settings: StateFlow<UserSettings> = prefs.settings
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            UserSettings(displayName = container.identity.defaultDeviceName),
        )

    val localConversations = repo.conversations
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val filteredConversations: StateFlow<List<ConversationEntity>> = combine(
        localConversations,
        _chatFilter,
        _chatSearch,
    ) { list, filter, query ->
        list.filter { conv ->
            val matchesFilter = when (filter) {
                ChatFilter.ALL -> true
                ChatFilter.ONLINE -> conv.transportType == TransportType.ONLINE.name
                ChatFilter.OFFLINE -> conv.transportType != TransportType.ONLINE.name
                ChatFilter.GROUPS -> conv.isGroup
                ChatFilter.UNREAD -> conv.unreadCount > 0
            }
            val q = query.trim().lowercase()
            val matchesQuery = q.isEmpty() ||
                conv.title.lowercase().contains(q) ||
                conv.lastMessagePreview.lowercase().contains(q) ||
                (conv.roomCode?.lowercase()?.contains(q) == true)
            matchesFilter && matchesQuery
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val localRooms: StateFlow<List<ConversationEntity>> = localConversations
        .map { list -> list.filter { it.roomCode != null } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val callHistory = repo.callHistory
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val trustedDevices = repo.trustedDevices
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val quickShareHistory = repo.quickShareHistory
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val queuedMessageCount = repo.queuedMessageCount
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val totalMessageCount = repo.totalMessageCount
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val starredMessages = repo.starredMessages
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val discoveredPeers: StateFlow<List<NearbyPeer>> = transport.discoveredPeers
        .map { it.values.sortedWith(compareByDescending<NearbyPeer> { p -> p.isConnected }.thenByDescending { p -> p.lastSeenAt }) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val connectivityState = transport.connectivityMonitor.state
    val pendingConnection = transport.pendingConnection
    val incomingQuickShare = transport.incomingQuickShare
    val emergencyAlerts = transport.emergencyAlerts
    val activeCall = transport.activeCall
    val transfers = transport.transfers
    val walkieState = transport.walkieEngine.state

    private val authListener = FirebaseAuth.AuthStateListener { firebaseAuth ->
        val user = firebaseAuth.currentUser
        _currentUser.value = user
        if (user != null) {
            startOnlineObservers(user.uid)
        } else {
            stopOnlineObservers()
        }
    }

    init {
        auth?.addAuthStateListener(authListener)

        viewModelScope.launch {
            settings.collect { s ->
                container.latestSettings = s
                transport.walkieEngine.setSampleRate(s.audioQuality.sampleRate)
            }
        }
        viewModelScope.launch {
            transport.statusToast.collect { msg ->
                _snackbarMessage.tryEmit(msg)
            }
        }

        // Start real local-first networking immediately (zero internet/account required!)
        transport.startCoreNetworking(enableDiscovery = true, enableWifiDirect = true)
    }

    fun navigateTo(screen: RelayScreen) {
        val current = _backStack.value
        val isTab = screen is RelayScreen.Chats || screen is RelayScreen.Nearby ||
            screen is RelayScreen.Calls || screen is RelayScreen.Settings
        _backStack.value = if (isTab) {
            listOf(screen)
        } else if (current.lastOrNull() == screen) {
            current
        } else {
            current + screen
        }
    }

    fun navigateBack(): Boolean {
        val current = _backStack.value
        if (current.size > 1) {
            _backStack.value = current.dropLast(1)
            return true
        }
        return false
    }

    fun setSharedTextDraft(text: String?) {
        _sharedTextDraft.value = text
        if (!text.isNullOrBlank()) {
            navigateTo(RelayScreen.QuickShare)
        }
    }

    fun setChatFilter(filter: ChatFilter) {
        _chatFilter.value = filter
    }

    fun setChatSearch(query: String) {
        _chatSearch.value = query
    }

    fun observeConversation(id: String) = repo.observeConversation(id)
    fun observeMessages(id: String) = repo.observeMessages(id)

    fun openConversation(conv: ConversationEntity) {
        viewModelScope.launch { repo.clearUnread(conv.id) }
        navigateTo(RelayScreen.ChatDetail(conv.id, isOnlineCloud = false))
    }

    fun openOnlineConversation(conv: OnlineConversation) {
        val uid = _currentUser.value?.uid ?: return
        observeOnlineMessagesFor(uid, conv.id)
        navigateTo(RelayScreen.ChatDetail(conv.id, isOnlineCloud = true))
    }

    fun createNewLocalChat(title: String, isGroup: Boolean, description: String = "") {
        viewModelScope.launch {
            val conv = repo.createLocalConversation(
                title = title,
                isGroup = isGroup,
                transportType = TransportType.LOCAL_LAN,
                description = description,
            )
            navigateTo(RelayScreen.ChatDetail(conv.id, isOnlineCloud = false))
        }
    }

    fun createOnlineConversation(title: String, isGroup: Boolean, memberUid: String = "") {
        viewModelScope.launch {
            val extra = memberUid.trim().takeIf { it.isNotEmpty() }?.let { listOf(it) } ?: emptyList()
            val result = container.onlineRepository.createConversation(
                title = title,
                groupChat = isGroup,
                additionalMemberUids = extra,
            )
            result.onSuccess { id ->
                val uid = _currentUser.value?.uid ?: return@onSuccess
                observeOnlineMessagesFor(uid, id)
                navigateTo(RelayScreen.ChatDetail(id, isOnlineCloud = true))
                _snackbarMessage.tryEmit("Cloud conversation created")
            }.onFailure {
                _snackbarMessage.tryEmit(it.message ?: "Failed to create online chat")
            }
        }
    }

    fun sendLocalMessage(conv: ConversationEntity, text: String, replyTo: MessageEntity? = null) {
        if (text.isBlank()) return
        viewModelScope.launch {
            val sent = repo.sendMessage(
                conversation = conv,
                text = text,
                replyToId = replyTo?.id,
                replyPreview = replyTo?.content,
            )
            if (sent.status == "QUEUED") {
                _snackbarMessage.tryEmit("Queued offline — will send automatically on reconnect")
            }
        }
    }

    fun sendOnlineMessage(conv: OnlineConversation, text: String, replyPreview: String? = null) {
        val user = _currentUser.value ?: return
        if (text.isBlank()) return
        viewModelScope.launch {
            val senderName = settings.value.displayName.ifBlank { user.displayName ?: "Relay User" }
            val result = container.onlineRepository.sendMessage(
                conversationId = conv.id,
                senderName = senderName,
                content = text,
                memberUids = conv.memberUids,
                replyPreview = replyPreview,
            )
            result.onFailure {
                _snackbarMessage.tryEmit(it.message ?: "Failed to send message")
            }
        }
    }

    fun deleteOnlineMessage(conversationId: String, messageId: String) {
        viewModelScope.launch {
            container.onlineRepository.deleteMessage(conversationId, messageId)
                .onFailure { _snackbarMessage.tryEmit(it.message ?: "Unable to delete message") }
        }
    }

    fun toggleReaction(msg: MessageEntity, emoji: String) {
        viewModelScope.launch { repo.toggleReaction(msg, emoji) }
    }

    fun editMessage(msgId: String, newText: String) {
        if (newText.isBlank()) return
        viewModelScope.launch { repo.editMessage(msgId, newText) }
    }

    fun deleteMessage(msgId: String) {
        viewModelScope.launch { repo.deleteMessage(msgId) }
    }

    fun togglePinMessage(msg: MessageEntity) {
        viewModelScope.launch { repo.togglePinMessage(msg) }
    }

    fun toggleStarMessage(msg: MessageEntity) {
        viewModelScope.launch { repo.toggleStarMessage(msg) }
    }

    fun forwardMessage(targetConv: ConversationEntity, msg: MessageEntity) {
        viewModelScope.launch {
            repo.forwardMessage(targetConv, msg)
            _snackbarMessage.tryEmit("Forwarded to ${targetConv.title}")
        }
    }

    fun saveDraft(convId: String, draft: String) {
        viewModelScope.launch { repo.updateDraft(convId, draft) }
    }

    fun togglePinConversation(conv: ConversationEntity) {
        viewModelScope.launch { repo.setPinned(conv.id, !conv.isPinned) }
    }

    fun toggleMuteConversation(conv: ConversationEntity) {
        viewModelScope.launch { repo.setMuted(conv.id, !conv.isMuted) }
    }

    fun setDisappearing(convId: String, seconds: Int) {
        viewModelScope.launch { repo.setDisappearing(convId, seconds) }
    }

    fun deleteConversation(convId: String) {
        viewModelScope.launch { repo.deleteConversation(convId) }
    }

    fun sendAttachment(conv: ConversationEntity, uri: Uri, name: String, mime: String) {
        repo.sendFile(conv, uri, name, mime)
    }

    fun markMessagesRead(conv: ConversationEntity, messages: List<MessageEntity>) {
        val peerId = conv.remotePeerId ?: return
        val unreadIds = messages.filter { !it.isOutgoing && it.status != "READ" }.map { it.id }
        if (unreadIds.isEmpty()) return
        transport.sendReadReceiptsForConversation(peerId, unreadIds)
        viewModelScope.launch {
            unreadIds.forEach { repo.database.messageDao().updateStatus(it, "READ") }
        }
    }

    fun enforceDisappearing(conv: ConversationEntity) {
        if (conv.disappearingAfterSec <= 0) return
        viewModelScope.launch { repo.enforceDisappearingMessages(conv) }
    }

    fun retryMessage(conv: ConversationEntity, msg: MessageEntity) {
        viewModelScope.launch {
            val status = repo.retryMessage(conv, msg)
            _snackbarMessage.tryEmit(
                if (status.name == "SENT") "Message sent"
                else "Still offline — message remains queued"
            )
        }
    }

    fun retryOfflineQueue() {
        viewModelScope.launch {
            val count = repo.flushQueue()
            _snackbarMessage.tryEmit(
                if (count > 0) "Delivered $count queued message(s)"
                else "No reachable peers for queued messages"
            )
        }
    }

    fun reconnectTrustedDevices() {
        transport.reconnectTrustedDevices()
        _snackbarMessage.tryEmit("Attempting to reconnect trusted devices…")
    }

    fun sendRoomAnnouncement(conv: ConversationEntity, text: String) {
        if (text.isBlank()) return
        viewModelScope.launch {
            val status = repo.sendRoomAnnouncement(conv, text)
            _snackbarMessage.tryEmit(
                if (status.name == "SENT") "Announcement broadcast to room"
                else "Announcement saved locally (queued)"
            )
        }
    }

    fun cancelTransfer(transferId: String) {
        transport.cancelTransfer(transferId)
        _snackbarMessage.tryEmit("Transfer cancelled")
    }

    // --- Nearby, Pairing, Rooms, Emergency Broadcast ---
    fun scanNearby() = transport.triggerManualScan()

    fun connectPeer(peer: NearbyPeer) = transport.connectToPeer(peer)

    fun connectByIp(host: String, port: Int = 45679) {
        if (host.isBlank()) {
            _snackbarMessage.tryEmit("Enter a valid local IPv4 address")
            return
        }
        transport.connectToHost(host, port, TransportType.LOCAL_LAN)
    }

    fun handleQrPayload(raw: String) {
        val parsed = RelayQrCodec.parse(raw)
        if (parsed == null) {
            _snackbarMessage.tryEmit("Invalid Relay QR code")
            return
        }
        when (parsed.kind) {
            "PAIR" -> {
                if (!parsed.host.isNullOrBlank()) {
                    transport.connectToHost(parsed.host, parsed.port, TransportType.LOCAL_LAN)
                } else {
                    _snackbarMessage.tryEmit("Paired metadata saved — connect over same Wi-Fi")
                }
            }
            "ROOM" -> {
                viewModelScope.launch {
                    val room = repo.joinLocalRoomByCode(parsed.roomCode, parsed.name, parsed.host, parsed.port)
                    navigateTo(RelayScreen.ChatDetail(room.id, isOnlineCloud = false))
                }
            }
        }
    }

    fun respondToConnection(requestId: String, accept: Boolean) {
        transport.respondToConnectionRequest(requestId, accept)
    }

    fun createLocalRoom(title: String, description: String) {
        viewModelScope.launch {
            val room = repo.createLocalRoom(title, description)
            _snackbarMessage.tryEmit("Room ${room.roomCode} created")
            navigateTo(RelayScreen.ChatDetail(room.id, isOnlineCloud = false))
        }
    }

    fun joinLocalRoom(code: String, host: String? = null) {
        if (code.trim().length < 4) {
            _snackbarMessage.tryEmit("Enter a valid room code")
            return
        }
        viewModelScope.launch {
            val room = repo.joinLocalRoomByCode(code, "Room ${code.uppercase()}", host, transport.getTcpPort())
            navigateTo(RelayScreen.ChatDetail(room.id, isOnlineCloud = false))
        }
    }

    fun sendEmergencyBroadcast(message: String) {
        if (message.isBlank()) return
        viewModelScope.launch {
            val count = transport.sendEmergencyBroadcast(message)
            _snackbarMessage.tryEmit(
                if (count > 0) "Emergency alert broadcast to $count connected peer(s)"
                else "Alert shown locally — no peers currently connected"
            )
        }
    }

    // --- Quick Share ---
    fun sendQuickShare(peerId: String, contentType: String, content: String) {
        if (content.isBlank()) {
            _snackbarMessage.tryEmit("Enter or paste content first")
            return
        }
        viewModelScope.launch {
            val ok = transport.sendQuickShare(peerId, contentType, content)
            if (ok) _snackbarMessage.tryEmit("Sent via Quick Share")
        }
    }

    fun respondToQuickShare(accept: Boolean) {
        viewModelScope.launch { transport.respondToIncomingQuickShare(accept) }
    }

    fun sendQuickShareFile(peerId: String, uri: Uri, name: String, mime: String) {
        transport.sendQuickShareFile(peerId, uri, name, mime)
        _snackbarMessage.tryEmit("Sending $name via Quick Share…")
    }

    // --- Walkie-Talkie & Voice Notes ---
    fun startPttRecording() = transport.walkieEngine.startPttRecording(viewModelScope)

    fun stopPttAndSend(targetConversation: ConversationEntity? = null) {
        val result = transport.walkieEngine.stopPttRecordingAndSave() ?: return
        val (file, durationMs) = result
        viewModelScope.launch {
            if (targetConversation != null) {
                repo.sendVoiceNote(targetConversation, file, durationMs)
                _snackbarMessage.tryEmit("Voice note sent (${(durationMs / 1000).coerceAtLeast(1)}s)")
            } else {
                val connected = localConversations.value.firstOrNull { it.isPeerConnected }
                if (connected != null) {
                    repo.sendVoiceNote(connected, file, durationMs)
                    _snackbarMessage.tryEmit("PTT sent to ${connected.title}")
                } else {
                    _snackbarMessage.tryEmit("Voice clip saved locally (${(durationMs / 1000).coerceAtLeast(1)}s)")
                }
            }
        }
    }

    fun startLiveWalkie(targetHosts: List<String>? = null) {
        val hosts = targetHosts ?: transport.connectedPeerHosts()
        transport.walkieEngine.startLiveTransmit(viewModelScope, hosts)
    }

    fun stopLiveWalkie() = transport.walkieEngine.stopLiveTransmit()
    fun toggleWalkieMute() = transport.walkieEngine.toggleMute()
    fun toggleWalkieSpeaker() = transport.walkieEngine.toggleSpeaker()
    fun playVoiceClip(path: String) = transport.walkieEngine.playWavFile(viewModelScope, path)

    // --- Calls ---
    fun startLocalCall(peerId: String, peerName: String, isVideo: Boolean) {
        transport.startLocalCall(peerId, peerName, isVideo)
    }

    fun answerCall() = transport.answerIncomingCall()
    fun endCall() = transport.endActiveCall()

    // --- Settings & Privacy ---
    fun updateDisplayName(name: String) = viewModelScope.launch { prefs.updateDisplayName(name) }
    fun updateStatusText(text: String) = viewModelScope.launch { prefs.updateStatusText(text) }
    fun updateThemeMode(mode: ThemeMode) = viewModelScope.launch { prefs.updateThemeMode(mode) }
    fun updateDynamicColor(enabled: Boolean) = viewModelScope.launch { prefs.updateDynamicColor(enabled) }
    fun updateClipboardReceive(enabled: Boolean) = viewModelScope.launch { prefs.updateClipboardReceive(enabled) }
    fun updateAutoAcceptTrusted(enabled: Boolean) = viewModelScope.launch { prefs.updateAutoAcceptTrusted(enabled) }
    fun updateDiscoverable(enabled: Boolean) = viewModelScope.launch {
        prefs.updateDiscoverable(enabled)
        transport.setDiscoveryActive(enabled)
    }
    fun updateWifiDirect(enabled: Boolean) = viewModelScope.launch { prefs.updateWifiDirect(enabled) }
    fun updateNotifications(enabled: Boolean) = viewModelScope.launch { prefs.updateNotifications(enabled) }
    fun updateMediaCompression(enabled: Boolean) = viewModelScope.launch { prefs.updateMediaCompression(enabled) }
    fun updateOriginalQualityFiles(enabled: Boolean) = viewModelScope.launch { prefs.updateOriginalQualityFiles(enabled) }
    fun updateAudioQuality(quality: AudioQuality) = viewModelScope.launch { prefs.updateAudioQuality(quality) }
    fun updateHandsFreeWalkie(enabled: Boolean) = viewModelScope.launch { prefs.updateHandsFreeWalkie(enabled) }

    fun toggleBlockDevice(deviceId: String, block: Boolean) = viewModelScope.launch {
        repo.setDeviceBlocked(deviceId, block)
    }

    fun toggleAutoReconnect(deviceId: String, enabled: Boolean) = viewModelScope.launch {
        repo.setDeviceAutoReconnect(deviceId, enabled)
    }

    fun removeTrustedDevice(deviceId: String) = viewModelScope.launch {
        repo.removeTrustedDevice(deviceId)
    }

    fun cleanupOldMessages(days: Int = 30) = viewModelScope.launch {
        repo.clearOldMessages(days)
        _snackbarMessage.tryEmit("Cleared messages older than $days days")
    }

    fun wipeAllLocalData() = viewModelScope.launch {
        repo.wipeAllLocalData()
        _snackbarMessage.tryEmit("All local data erased")
    }

    fun onGoogleSignedIn() {
        val user = auth?.currentUser ?: return
        _currentUser.value = user
        viewModelScope.launch {
            container.onlineRepository.upsertUserProfile(
                displayName = settings.value.displayName.ifBlank { user.displayName ?: "Relay User" },
                statusText = settings.value.statusText,
                fingerprint = container.identity.fingerprint,
            )
        }
        startOnlineObservers(user.uid)
        _snackbarMessage.tryEmit("Signed in to Online Messaging")
    }

    fun showMessage(msg: String) {
        _snackbarMessage.tryEmit(msg)
    }

    private fun startOnlineObservers(uid: String) {
        onlineConvJob?.cancel()
        _onlineSyncState.value = OnlineSyncState.Loading
        onlineConvJob = viewModelScope.launch {
            container.onlineRepository.observeConversations(uid)
                .map<List<OnlineConversation>, OnlineSyncState> { OnlineSyncState.Connected(it) }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val rootError = firestoreError ?: error
                    Log.w(TAG, "Online sync error", rootError)
                    emit(OnlineSyncState.Error(rootError.message ?: "Unable to sync online conversations"))
                }
                .collect { state ->
                    _onlineSyncState.value = state
                }
        }
    }

    private fun observeOnlineMessagesFor(uid: String, conversationId: String) {
        onlineMsgJob?.cancel()
        _onlineMessages.value = emptyList()
        onlineMsgJob = viewModelScope.launch {
            container.onlineRepository.observeMessages(uid, conversationId)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    Log.w(TAG, "Online messages error", firestoreError ?: error)
                }
                .collect { _onlineMessages.value = it }
        }
    }

    private fun stopOnlineObservers() {
        onlineConvJob?.cancel()
        onlineMsgJob?.cancel()
        onlineConvJob = null
        onlineMsgJob = null
        _onlineMessages.value = emptyList()
        _onlineSyncState.value = OnlineSyncState.SignedOut
    }

    override fun onCleared() {
        super.onCleared()
        auth?.removeAuthStateListener(authListener)
        stopOnlineObservers()
        transport.stopAll()
    }

    companion object {
        private const val TAG = "RelayViewModel"
    }
}
