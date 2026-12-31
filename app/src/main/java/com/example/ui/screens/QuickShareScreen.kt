package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.data.local.QuickShareHistoryEntity
import com.example.ui.components.SectionHeader
import com.example.ui.components.formatFileSize
import com.example.ui.components.formatTimestamp
import com.example.ui.viewmodel.RelayViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickShareScreen(
    viewModel: RelayViewModel,
    onBack: () -> Unit,
) {
    BackHandler { onBack() }

    val context = LocalContext.current
    val peers by viewModel.discoveredPeers.collectAsStateWithLifecycle()
    val history by viewModel.quickShareHistory.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val sharedDraft by viewModel.sharedTextDraft.collectAsStateWithLifecycle()
    val transfers by viewModel.transfers.collectAsStateWithLifecycle()

    var payloadText by remember { mutableStateOf("") }
    var contentType by remember { mutableStateOf("TEXT") }
    var selectedPeerId by remember { mutableStateOf<String?>(null) }

    val connectedTargetPeer = remember(peers, selectedPeerId) {
        peers.firstOrNull { it.deviceId == selectedPeerId && it.isConnected }
            ?: peers.firstOrNull { it.isConnected }
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val peer = connectedTargetPeer
        if (uri != null && peer != null) {
            val name = runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            }.getOrNull() ?: "photo_${System.currentTimeMillis()}.jpg"
            viewModel.sendQuickShareFile(peer.deviceId, uri, name, context.contentResolver.getType(uri) ?: "image/jpeg")
        } else if (uri != null) {
            viewModel.showMessage("Pair with a nearby device first to send photos")
        }
    }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        val peer = connectedTargetPeer
        if (uri != null && peer != null) {
            val name = runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            }.getOrNull() ?: "file_${System.currentTimeMillis()}"
            viewModel.sendQuickShareFile(peer.deviceId, uri, name, context.contentResolver.getType(uri) ?: "application/octet-stream")
        } else if (uri != null) {
            viewModel.showMessage("Pair with a nearby device first to send files")
        }
    }

    LaunchedEffect(sharedDraft) {
        if (!sharedDraft.isNullOrBlank()) {
            payloadText = sharedDraft!!
            contentType = if (sharedDraft!!.startsWith("http://") || sharedDraft!!.startsWith("https://")) "LINK" else "TEXT"
            viewModel.setSharedTextDraft(null)
        }
    }

    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_quickshare_banner)
    } else null

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("quickshare_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    Column {
                        Text("Quick Share", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "AirDrop-style local text & clipboard transfer",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                AsyncImage(
                    model = R.drawable.img_quickshare_banner,
                    contentDescription = "Quick Share between phone and PC",
                    placeholder = previewPainter,
                    error = previewPainter,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                        .clip(RoundedCornerShape(22.dp)),
                )
            }

            // Explicit Receive Mode Toggle (Privacy-First!)
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Receive Mode", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Explicit user approval required before accepting any snippet",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = settings.allowClipboardReceive,
                            onCheckedChange = { viewModel.updateClipboardReceive(it) },
                            modifier = Modifier.testTag("quickshare_receive_toggle"),
                        )
                    }
                }
            }

            // Composer & Explicit Clipboard Load
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Share Snippet", style = MaterialTheme.typography.titleMedium)
                            OutlinedButton(
                                onClick = {
                                    val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    val clipText = cb.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
                                    if (!clipText.isNullOrBlank()) {
                                        payloadText = clipText
                                        contentType = when {
                                            clipText.startsWith("http://") || clipText.startsWith("https://") -> "LINK"
                                            clipText.contains("{") || clipText.contains("fun ") || clipText.contains("const ") -> "CODE"
                                            else -> "TEXT"
                                        }
                                    } else {
                                        viewModel.showMessage("Clipboard is empty")
                                    }
                                },
                                modifier = Modifier.testTag("quickshare_paste_button"),
                            ) {
                                Icon(Icons.Filled.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Load Clipboard")
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("TEXT" to Icons.Filled.TextFields, "LINK" to Icons.Filled.Link, "CODE" to Icons.Filled.Code).forEach { (kind, icon) ->
                                FilterChip(
                                    selected = contentType == kind,
                                    onClick = { contentType = kind },
                                    label = { Text(kind) },
                                    leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                )
                            }
                        }

                        OutlinedTextField(
                            value = payloadText,
                            onValueChange = { payloadText = it },
                            placeholder = { Text("Paste text, link, or code snippet to send securely…") },
                            minLines = 3,
                            maxLines = 6,
                            textStyle = if (contentType == "CODE") {
                                MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace)
                            } else MaterialTheme.typography.bodyMedium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("quickshare_text_input"),
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("quickshare_send_photo"),
                            ) {
                                Icon(Icons.Filled.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Send Photo")
                            }
                            OutlinedButton(
                                onClick = { filePicker.launch(arrayOf("*/*")) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("quickshare_send_file"),
                            ) {
                                Icon(Icons.Filled.AttachFile, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Send File")
                            }
                        }

                        Text(
                            "Never auto-sent: content transmits only after you tap Send. Zero broad storage permissions used.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (transfers.isNotEmpty()) {
                item {
                    SectionHeader(title = "File Transfers")
                }
                items(transfers, key = { it.transferId }) { transfer ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(transfer.fileName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        when {
                                            transfer.isCancelled -> "Cancelled"
                                            transfer.isFailed -> "Failed"
                                            transfer.isCompleted -> "Done · ${transfer.peerName}"
                                            else -> "${formatFileSize(transfer.bytesTransferred)} / ${formatFileSize(transfer.totalBytes)}"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (transfer.isFailed || transfer.isCancelled) MaterialTheme.colorScheme.error
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (!transfer.isCompleted && !transfer.isFailed && !transfer.isCancelled) {
                                    IconButton(onClick = { viewModel.cancelTransfer(transfer.transferId) }) {
                                        Icon(Icons.Filled.Close, contentDescription = "Cancel transfer")
                                    }
                                }
                            }
                            val pct = if (transfer.totalBytes > 0) (transfer.bytesTransferred.toFloat() / transfer.totalBytes).coerceIn(0f, 1f) else 0f
                            LinearProgressIndicator(progress = { pct }, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }

            // Receiver Selector
            item {
                SectionHeader(
                    title = "Select Receiver (${peers.size})",
                    subtitle = "Supports Android and Windows Relay companion over local Wi-Fi",
                )
            }

            if (peers.isEmpty()) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "No nearby devices connected yet. Open Nearby Hub to pair over Wi-Fi LAN or Wi-Fi Direct.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
            } else {
                items(peers, key = { it.deviceId }) { peer ->
                    val isSelected = selectedPeerId == peer.deviceId
                    Surface(
                        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(peer.displayName, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "${peer.deviceType} · ${if (peer.isConnected) "Connected" else "Tap Pair first"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Button(
                                onClick = {
                                    selectedPeerId = peer.deviceId
                                    if (!peer.isConnected) viewModel.connectPeer(peer)
                                    else viewModel.sendQuickShare(peer.deviceId, contentType, payloadText)
                                },
                                modifier = Modifier.testTag("quickshare_send_${peer.deviceId}"),
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (peer.isConnected) "Send" else "Pair")
                            }
                        }
                    }
                }
            }

            // Recent History
            item {
                SectionHeader(title = "Recent Transfers")
            }
            if (history.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "No Quick Share transfers yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                items(history, key = { it.id }) { entry ->
                    QuickShareHistoryRow(
                        entry = entry,
                        onCopy = {
                            val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cb.setPrimaryClip(ClipData.newPlainText("Quick Share", entry.fullContent))
                            viewModel.showMessage("Copied to clipboard")
                        },
                        onOpenLink = {
                            runCatching {
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(entry.fullContent))
                                context.startActivity(intent)
                            }.onFailure { viewModel.showMessage("Unable to open link") }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickShareHistoryRow(
    entry: QuickShareHistoryEntity,
    onCopy: () -> Unit,
    onOpenLink: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "${entry.direction} · ${entry.peerName}",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(6.dp),
                    ) {
                        Text(entry.status, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp))
                    }
                }
                Text(
                    text = entry.preview,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${entry.contentType} · ${formatTimestamp(entry.timestamp)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (entry.contentType == "LINK" && (entry.fullContent.startsWith("http://") || entry.fullContent.startsWith("https://"))) {
                IconButton(onClick = onOpenLink) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "Open link")
                }
            }
            IconButton(onClick = onCopy) {
                Icon(Icons.Filled.ContentCopy, contentDescription = "Copy text")
            }
        }
    }
}
