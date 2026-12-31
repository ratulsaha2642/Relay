package com.example.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Forward
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import java.io.File
import com.example.data.local.ConversationEntity
import com.example.data.local.MessageEntity
import com.example.data.local.MessageStatus
import com.example.data.local.MessageType
import com.example.data.local.TransportType
import com.example.data.online.OnlineMessage
import com.example.transport.RelayQrCodec
import com.example.transport.WalkieState
import com.example.ui.components.AvatarMonogram
import com.example.ui.components.QrCodeImage
import com.example.ui.components.TransportBadge
import com.example.ui.components.formatFileSize
import com.example.ui.components.formatTimestamp
import com.example.ui.theme.DarkIncomingBubble
import com.example.ui.theme.DarkOutgoingBubble
import com.example.ui.theme.LightIncomingBubble
import com.example.ui.theme.LightOutgoingBubble
import com.example.ui.viewmodel.OnlineSyncState
import com.example.ui.viewmodel.RelayViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatDetailScreen(
    conversationId: String,
    isOnlineCloud: Boolean,
    viewModel: RelayViewModel,
    onBack: () -> Unit,
) {
    BackHandler { onBack() }

    val context = LocalContext.current
    val currentUser by viewModel.currentUser.collectAsStateWithLifecycle()
    val onlineState by viewModel.onlineSyncState.collectAsStateWithLifecycle()
    val onlineMsgs by viewModel.onlineMessages.collectAsStateWithLifecycle()
    val localConv by viewModel.observeConversation(conversationId).collectAsStateWithLifecycle(initialValue = null)
    val localMsgs by viewModel.observeMessages(conversationId).collectAsStateWithLifecycle(initialValue = emptyList())
    val allLocalConvs by viewModel.localConversations.collectAsStateWithLifecycle()
    val walkie by viewModel.walkieState.collectAsStateWithLifecycle()
    val connectivity by viewModel.connectivityState.collectAsStateWithLifecycle()
    val darkTheme = MaterialTheme.colorScheme.background.red < 0.2f

    val onlineConv = remember(onlineState, conversationId) {
        (onlineState as? OnlineSyncState.Connected)?.conversations?.firstOrNull { it.id == conversationId }
    }

    var composerText by remember { mutableStateOf("") }
    var draftLoaded by remember { mutableStateOf(false) }
    var replyingTo by remember { mutableStateOf<MessageEntity?>(null) }
    var editingMessage by remember { mutableStateOf<MessageEntity?>(null) }
    var selectedMessage by remember { mutableStateOf<MessageEntity?>(null) }
    var forwardingMessage by remember { mutableStateOf<MessageEntity?>(null) }
    var showSearch by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var showAttachMenu by remember { mutableStateOf(false) }
    var showRoomQr by remember { mutableStateOf(false) }
    var showTimerDialog by remember { mutableStateOf(false) }
    var showAnnouncementDialog by remember { mutableStateOf(false) }

    val listState = rememberLazyListState()

    LaunchedEffect(localConv?.id) {
        if (!draftLoaded && localConv != null) {
            composerText = localConv!!.draftText
            draftLoaded = true
        }
        localConv?.let { viewModel.enforceDisappearing(it) }
    }

    LaunchedEffect(localConv?.id, localMsgs.size) {
        if (!isOnlineCloud && localConv != null && localMsgs.isNotEmpty()) {
            viewModel.markMessagesRead(localConv!!, localMsgs)
            viewModel.enforceDisappearing(localConv!!)
        }
    }

    LaunchedEffect(localMsgs.size, onlineMsgs.size) {
        val count = if (isOnlineCloud) onlineMsgs.size else localMsgs.size
        if (count > 0) listState.animateScrollToItem(count - 1)
    }

    // Zero-permission Android Photo Picker
    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val conv = localConv ?: return@rememberLauncherForActivityResult
        if (uri != null) {
            val name = resolveDisplayName(context, uri, "image_${System.currentTimeMillis()}.jpg")
            viewModel.sendAttachment(conv, uri, name, context.contentResolver.getType(uri) ?: "image/jpeg")
        }
    }

    // Zero-permission Storage Access Framework document picker
    val docPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        val conv = localConv ?: return@rememberLauncherForActivityResult
        if (uri != null) {
            val name = resolveDisplayName(context, uri, "document_${System.currentTimeMillis()}")
            viewModel.sendAttachment(conv, uri, name, context.contentResolver.getType(uri) ?: "application/octet-stream")
        }
    }

    val micPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) viewModel.showMessage("Microphone ready — hold mic button to record")
        else viewModel.showMessage("Microphone permission needed for voice messages")
    }

    val title = if (isOnlineCloud) onlineConv?.title ?: "Cloud Chat" else localConv?.title ?: "Conversation"
    val transportLabel = if (isOnlineCloud) TransportType.ONLINE.name
    else localConv?.transportType ?: TransportType.LOCAL_LAN.name

    val filteredLocalMsgs = remember(localMsgs, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) localMsgs else localMsgs.filter { it.content.lowercase().contains(q) }
    }
    val pinnedLocalMsg = remember(localMsgs) { localMsgs.lastOrNull { it.isPinned && !it.isDeleted } }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("chat_detail_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AvatarMonogram(
                            title = title,
                            seed = localConv?.avatarSeed ?: conversationId.hashCode(),
                            size = 38.dp,
                            isGroup = if (isOnlineCloud) onlineConv?.groupChat == true else localConv?.isGroup == true,
                            isConnectedDot = if (!isOnlineCloud && localConv?.isGroup == false) localConv?.isPeerConnected else null,
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                TransportBadge(transport = transportLabel, compact = true)
                                val sub = when {
                                    isOnlineCloud -> "Cloud synced"
                                    localConv?.roomCode != null -> "Code ${localConv?.roomCode}"
                                    localConv?.isPeerConnected == true -> "Connected"
                                    else -> "Queued offline"
                                }
                                val timerSuffix = when (localConv?.disappearingAfterSec ?: 0) {
                                    3600 -> " · 1h"
                                    86400 -> " · 24h"
                                    604800 -> " · 7d"
                                    else -> ""
                                }
                                Text(
                                    text = sub + timerSuffix,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                },
                actions = {
                    if (!isOnlineCloud && localConv?.roomCode != null) {
                        IconButton(
                            onClick = { showAnnouncementDialog = true },
                            modifier = Modifier.testTag("chat_room_announce_button"),
                        ) {
                            Icon(Icons.Filled.Campaign, contentDescription = "Broadcast room announcement")
                        }
                        IconButton(onClick = { showRoomQr = true }) {
                            Icon(Icons.Filled.QrCode2, contentDescription = "Show room QR")
                        }
                    }
                    if (!isOnlineCloud && localConv?.remotePeerId != null) {
                        IconButton(
                            onClick = {
                                val conv = localConv ?: return@IconButton
                                viewModel.startLocalCall(conv.remotePeerId!!, conv.title, isVideo = false)
                            },
                            modifier = Modifier.testTag("chat_call_button"),
                        ) {
                            Icon(Icons.Filled.Call, contentDescription = "Local voice call")
                        }
                    }
                    IconButton(onClick = { showSearch = !showSearch; if (!showSearch) searchQuery = "" }) {
                        Icon(Icons.Filled.Search, contentDescription = "Search in chat")
                    }
                    if (!isOnlineCloud) {
                        IconButton(onClick = { showTimerDialog = true }) {
                            Icon(Icons.Filled.Timer, contentDescription = "Disappearing messages")
                        }
                    }
                },
            )
        },
        bottomBar = {
            Column(modifier = Modifier.fillMaxWidth()) {
                AnimatedVisibility(visible = replyingTo != null || editingMessage != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                if (editingMessage != null) Icons.Filled.Edit else Icons.AutoMirrored.Filled.Reply,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = editingMessage?.content ?: replyingTo?.content.orEmpty(),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = {
                                    replyingTo = null
                                    editingMessage = null
                                    composerText = ""
                                }
                            ) {
                                Icon(Icons.Filled.Close, contentDescription = "Cancel", modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }

                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 2.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (!isOnlineCloud) {
                            Box {
                                IconButton(
                                    onClick = { showAttachMenu = true },
                                    modifier = Modifier.testTag("chat_attach_button"),
                                ) {
                                    Icon(Icons.Filled.AttachFile, contentDescription = "Attach file or photo")
                                }
                                DropdownMenu(
                                    expanded = showAttachMenu,
                                    onDismissRequest = { showAttachMenu = false },
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Photo (Photo Picker)") },
                                        leadingIcon = { Icon(Icons.Filled.Image, contentDescription = null) },
                                        onClick = {
                                            showAttachMenu = false
                                            photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Document / PDF / ZIP") },
                                        leadingIcon = { Icon(Icons.Filled.InsertDriveFile, contentDescription = null) },
                                        onClick = {
                                            showAttachMenu = false
                                            docPicker.launch(arrayOf("*/*"))
                                        },
                                    )
                                }
                            }
                        }

                        OutlinedTextField(
                            value = composerText,
                            onValueChange = {
                                composerText = it
                                if (!isOnlineCloud && localConv != null && editingMessage == null) {
                                    viewModel.saveDraft(localConv!!.id, it)
                                }
                            },
                            placeholder = {
                                Text(
                                    if (walkie.state == WalkieState.RECORDING_PTT) "Recording voice…"
                                    else "Message"
                                )
                            },
                            shape = RoundedCornerShape(24.dp),
                            maxLines = 4,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("chat_message_input"),
                        )

                        Spacer(Modifier.width(6.dp))

                        if (composerText.isNotBlank() || editingMessage != null) {
                            Surface(
                                color = MaterialTheme.colorScheme.primary,
                                shape = CircleShape,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        val txt = composerText.trim()
                                        if (txt.isEmpty()) return@clickable
                                        if (editingMessage != null) {
                                            viewModel.editMessage(editingMessage!!.id, txt)
                                            editingMessage = null
                                        } else if (isOnlineCloud && onlineConv != null) {
                                            viewModel.sendOnlineMessage(onlineConv, txt, replyingTo?.content)
                                        } else if (localConv != null) {
                                            viewModel.sendLocalMessage(localConv!!, txt, replyingTo)
                                        }
                                        composerText = ""
                                        replyingTo = null
                                    }
                                    .testTag("chat_send_button"),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.Send,
                                        contentDescription = "Send",
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        } else if (!isOnlineCloud) {
                            Surface(
                                color = if (walkie.state == WalkieState.RECORDING_PTT) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.primaryContainer,
                                shape = CircleShape,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .pointerInput(localConv?.id) {
                                        detectTapGestures(
                                            onPress = {
                                                if (!viewModel.container.transport.walkieEngine.hasRecordPermission()) {
                                                    micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                                    return@detectTapGestures
                                                }
                                                viewModel.startPttRecording()
                                                tryAwaitRelease()
                                                viewModel.stopPttAndSend(localConv)
                                            }
                                        )
                                    }
                                    .testTag("chat_voice_record_button"),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        Icons.Filled.Mic,
                                        contentDescription = "Hold to record voice message",
                                        tint = if (walkie.state == WalkieState.RECORDING_PTT) MaterialTheme.colorScheme.onError
                                        else MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(MaterialTheme.colorScheme.background),
        ) {
            AnimatedVisibility(visible = showSearch) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search this conversation") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }

            if (pinnedLocalMsg != null && !isOnlineCloud) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            Icons.Filled.PushPin,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = pinnedLocalMsg.content,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (isOnlineCloud) {
                    items(onlineMsgs, key = { it.id }) { msg ->
                        OnlineMessageBubble(
                            message = msg,
                            isOutgoing = msg.senderId == currentUser?.uid,
                            darkTheme = darkTheme,
                            onDelete = {
                                if (msg.senderId == currentUser?.uid) {
                                    viewModel.deleteOnlineMessage(conversationId, msg.id)
                                }
                            },
                        )
                    }
                } else {
                    items(filteredLocalMsgs, key = { it.id }) { msg ->
                        LocalMessageBubble(
                            message = msg,
                            darkTheme = darkTheme,
                            onLongClick = { selectedMessage = msg },
                            onPlayVoice = { path -> viewModel.playVoiceClip(path) },
                            onRetry = {
                                localConv?.let { conv -> viewModel.retryMessage(conv, msg) }
                            },
                        )
                    }
                }
            }
        }
    }

    selectedMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { selectedMessage = null },
            title = { Text("Message Options") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        listOf("👍", "❤️", "😂", "🔥", "✅").forEach { emoji ->
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        viewModel.toggleReaction(msg, emoji)
                                        selectedMessage = null
                                    },
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(emoji, style = MaterialTheme.typography.titleMedium)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = { replyingTo = msg; selectedMessage = null }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.AutoMirrored.Filled.Reply, contentDescription = null)
                        Spacer(Modifier.width(8.dp)); Text("Reply")
                    }
                    TextButton(onClick = { forwardingMessage = msg; selectedMessage = null }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.AutoMirrored.Filled.Forward, contentDescription = null)
                        Spacer(Modifier.width(8.dp)); Text("Forward")
                    }
                    TextButton(onClick = {
                        val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cb.setPrimaryClip(ClipData.newPlainText("Relay message", msg.content))
                        viewModel.showMessage("Copied to clipboard")
                        selectedMessage = null
                    }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = null)
                        Spacer(Modifier.width(8.dp)); Text("Copy")
                    }
                    TextButton(onClick = { viewModel.togglePinMessage(msg); selectedMessage = null }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Filled.PushPin, contentDescription = null)
                        Spacer(Modifier.width(8.dp)); Text(if (msg.isPinned) "Unpin" else "Pin")
                    }
                    TextButton(onClick = { viewModel.toggleStarMessage(msg); selectedMessage = null }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Filled.Star, contentDescription = null)
                        Spacer(Modifier.width(8.dp)); Text(if (msg.isStarred) "Unstar" else "Star")
                    }
                    if (msg.isOutgoing && !msg.isDeleted) {
                        TextButton(onClick = {
                            editingMessage = msg
                            composerText = msg.content
                            selectedMessage = null
                        }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Filled.Edit, contentDescription = null)
                            Spacer(Modifier.width(8.dp)); Text("Edit")
                        }
                        TextButton(onClick = { viewModel.deleteMessage(msg.id); selectedMessage = null }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Filled.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                            Spacer(Modifier.width(8.dp)); Text("Delete", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { selectedMessage = null }) { Text("Close") }
            },
        )
    }

    if (showRoomQr && localConv?.roomCode != null) {
        val conv = localConv!!
        val uri = RelayQrCodec.encodeRoomUri(
            roomCode = conv.roomCode!!,
            roomTitle = conv.title,
            host = connectivity.localIpAddress,
            port = connectivity.transportPort,
        )
        AlertDialog(
            onDismissRequest = { showRoomQr = false },
            title = { Text("Join ${conv.title}") },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    QrCodeImage(payload = uri, size = 210.dp)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "Code: ${conv.roomCode}",
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Text(
                        text = "Scan or enter this code on the same Wi-Fi/Hotspot",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = { Button(onClick = { showRoomQr = false }) { Text("Done") } },
        )
    }

    if (showTimerDialog && localConv != null) {
        AlertDialog(
            onDismissRequest = { showTimerDialog = false },
            title = { Text("Disappearing Messages") },
            text = {
                Column {
                    listOf(0 to "Off", 3600 to "1 hour", 86400 to "24 hours", 604800 to "7 days").forEach { (sec, label) ->
                        TextButton(
                            onClick = {
                                viewModel.setDisappearing(localConv!!.id, sec)
                                showTimerDialog = false
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(label) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showTimerDialog = false }) { Text("Close") } },
        )
    }

    forwardingMessage?.let { msgToForward ->
        val targets = allLocalConvs.filter { it.id != conversationId }
        AlertDialog(
            onDismissRequest = { forwardingMessage = null },
            title = { Text("Forward Message") },
            text = {
                if (targets.isEmpty()) {
                    Text(
                        "Create or connect to another local conversation first.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        targets.take(8).forEach { target ->
                            TextButton(
                                onClick = {
                                    viewModel.forwardMessage(target, msgToForward)
                                    forwardingMessage = null
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(target.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    TransportBadge(transport = target.transportType, compact = true)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { forwardingMessage = null }) { Text("Close") }
            },
        )
    }

    if (showAnnouncementDialog && localConv != null) {
        var announceText by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAnnouncementDialog = false },
            title = { Text("Room Announcement") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Broadcast a highlighted announcement to everyone connected in ${localConv!!.title}.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = announceText,
                        onValueChange = { announceText = it },
                        label = { Text("Announcement text") },
                        minLines = 2,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("room_announcement_input"),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.sendRoomAnnouncement(localConv!!, announceText)
                        showAnnouncementDialog = false
                    },
                    modifier = Modifier.testTag("room_announcement_send"),
                ) { Text("Broadcast") }
            },
            dismissButton = {
                TextButton(onClick = { showAnnouncementDialog = false }) { Text("Cancel") }
            },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LocalMessageBubble(
    message: MessageEntity,
    darkTheme: Boolean,
    onLongClick: () -> Unit,
    onPlayVoice: (String) -> Unit,
    onRetry: () -> Unit,
) {
    val isEmergency = message.type == MessageType.EMERGENCY.name
    val isAnnouncement = message.type == MessageType.ANNOUNCEMENT.name
    val bubbleColor = when {
        isEmergency -> MaterialTheme.colorScheme.errorContainer
        isAnnouncement -> MaterialTheme.colorScheme.tertiaryContainer
        message.isOutgoing -> if (darkTheme) DarkOutgoingBubble else LightOutgoingBubble
        else -> if (darkTheme) DarkIncomingBubble else LightIncomingBubble
    }
    val textColor = when {
        isEmergency -> MaterialTheme.colorScheme.onErrorContainer
        isAnnouncement -> MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isEmergency || isAnnouncement) Alignment.CenterHorizontally
        else if (message.isOutgoing) Alignment.End else Alignment.Start,
    ) {
        Surface(
            color = bubbleColor,
            shape = RoundedCornerShape(
                topStart = 18.dp,
                topEnd = 18.dp,
                bottomStart = if (message.isOutgoing && !isAnnouncement) 18.dp else 4.dp,
                bottomEnd = if (message.isOutgoing && !isAnnouncement) 4.dp else 18.dp,
            ),
            tonalElevation = if (message.isOutgoing) 0.dp else 1.dp,
            modifier = Modifier
                .widthIn(max = 300.dp)
                .combinedClickable(onClick = {}, onLongClick = onLongClick),
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                if (isEmergency) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(Icons.Filled.Warning, contentDescription = null, modifier = Modifier.size(16.dp), tint = textColor)
                        Text("EMERGENCY BROADCAST", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = textColor)
                    }
                    Spacer(Modifier.height(4.dp))
                } else if (isAnnouncement) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(Icons.Filled.Campaign, contentDescription = null, modifier = Modifier.size(16.dp), tint = textColor)
                        Text("ROOM ANNOUNCEMENT", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = textColor)
                    }
                    Spacer(Modifier.height(4.dp))
                } else if (!message.isOutgoing) {
                    Text(
                        text = message.senderName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }

                if (!message.replyPreview.isNullOrBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 4.dp),
                    ) {
                        Text(
                            text = message.replyPreview,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }

                when (message.type) {
                    MessageType.VOICE.name -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.clickable {
                                message.attachmentUri?.let { onPlayVoice(it) }
                            },
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = "Play voice note", tint = MaterialTheme.colorScheme.primary)
                            Text(message.content, style = MaterialTheme.typography.bodyMedium, color = textColor)
                        }
                    }
                    MessageType.IMAGE.name -> {
                        val imgFile = message.attachmentUri?.let { File(it) }?.takeIf { it.exists() }
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (imgFile != null) {
                                AsyncImage(
                                    model = imgFile,
                                    contentDescription = message.attachmentName ?: "Image attachment",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(170.dp)
                                        .clip(RoundedCornerShape(12.dp)),
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(Icons.Filled.Image, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                                Text(
                                    text = message.attachmentName ?: message.content,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = textColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    MessageType.FILE.name -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Filled.InsertDriveFile, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Column {
                                Text(message.attachmentName ?: message.content, style = MaterialTheme.typography.bodyMedium, color = textColor)
                                if (message.attachmentSizeBytes > 0) {
                                    Text(formatFileSize(message.attachmentSizeBytes), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    else -> {
                        Text(
                            text = message.content,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontStyle = if (message.isDeleted) FontStyle.Italic else FontStyle.Normal,
                            ),
                            color = if (message.isDeleted) MaterialTheme.colorScheme.onSurfaceVariant else textColor,
                        )
                    }
                }

                Spacer(Modifier.height(3.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.align(Alignment.End),
                ) {
                    if (message.isStarred) {
                        Icon(Icons.Filled.Star, contentDescription = "Starred", modifier = Modifier.size(12.dp), tint = MaterialTheme.colorScheme.secondary)
                    }
                    if (message.isEdited) {
                        Text("edited", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(
                        text = formatTimestamp(message.timestamp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (message.isOutgoing) {
                        val icon = when (message.status) {
                            MessageStatus.QUEUED.name -> Icons.Filled.Schedule
                            MessageStatus.FAILED.name -> Icons.Filled.ErrorOutline
                            MessageStatus.DELIVERED.name, MessageStatus.READ.name -> Icons.Filled.DoneAll
                            else -> Icons.Filled.Check
                        }
                        Icon(
                            imageVector = icon,
                            contentDescription = message.status,
                            modifier = Modifier.size(14.dp),
                            tint = when (message.status) {
                                MessageStatus.READ.name -> MaterialTheme.colorScheme.primary
                                MessageStatus.FAILED.name -> MaterialTheme.colorScheme.error
                                MessageStatus.QUEUED.name -> MaterialTheme.colorScheme.secondary
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                        if (message.status == MessageStatus.QUEUED.name || message.status == MessageStatus.FAILED.name) {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = "Retry sending",
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(16.dp)
                                    .clickable(onClick = onRetry),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
        }

        if (message.reactionsCsv.isNotBlank()) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(top = 2.dp, start = 6.dp, end = 6.dp),
            ) {
                message.reactionsCsv.split(",").filter { it.isNotBlank() }.forEach { emoji ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(emoji, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun OnlineMessageBubble(
    message: OnlineMessage,
    isOutgoing: Boolean,
    darkTheme: Boolean,
    onDelete: () -> Unit,
) {
    val bubbleColor = if (isOutgoing) {
        if (darkTheme) DarkOutgoingBubble else LightOutgoingBubble
    } else {
        if (darkTheme) DarkIncomingBubble else LightIncomingBubble
    }
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = if (isOutgoing) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Surface(
            color = bubbleColor,
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier
                .widthIn(max = 300.dp)
                .combinedClickable(onClick = {}, onLongClick = onDelete),
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                if (!isOutgoing) {
                    Text(message.senderName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                }
                Text(
                    text = message.content,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontStyle = if (message.deleted) FontStyle.Italic else FontStyle.Normal,
                    ),
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = formatTimestamp(message.createdAt?.toDate()?.time ?: 0L),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.End),
                )
            }
        }
    }
}

private fun resolveDisplayName(context: Context, uri: android.net.Uri, fallback: String): String {
    return runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else fallback
        } ?: fallback
    }.getOrDefault(fallback)
}
