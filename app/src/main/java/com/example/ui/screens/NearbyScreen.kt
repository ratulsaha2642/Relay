package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.ContentPasteGo
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.transport.NearbyPeer
import com.example.transport.RelayQrCodec
import com.example.ui.components.QrCodeImage
import com.example.ui.components.SectionHeader
import com.example.ui.components.TransportBadge
import com.example.ui.components.formatFileSize
import com.example.ui.viewmodel.RelayScreen
import com.example.ui.viewmodel.RelayViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NearbyScreen(
    viewModel: RelayViewModel,
    modifier: Modifier = Modifier,
) {
    val connectivity by viewModel.connectivityState.collectAsStateWithLifecycle()
    val peers by viewModel.discoveredPeers.collectAsStateWithLifecycle()
    val transfers by viewModel.transfers.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val trustedDevices by viewModel.trustedDevices.collectAsStateWithLifecycle()

    var showPairingQr by remember { mutableStateOf(false) }
    var showDirectIpDialog by remember { mutableStateOf(false) }
    var showEmergencyDialog by remember { mutableStateOf(false) }

    val wifiPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) viewModel.scanNearby()
        else viewModel.showMessage("Permission denied — LAN discovery remains active")
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
                title = {
                    Column {
                        Text("Nearby Hub", style = MaterialTheme.typography.headlineMedium)
                        Text(
                            "Zero-internet Wi-Fi Direct & LAN communication",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { showPairingQr = true },
                        modifier = Modifier.testTag("nearby_show_qr_button"),
                    ) {
                        Icon(Icons.Filled.QrCode2, contentDescription = "Show Pairing QR Code")
                    }
                    IconButton(
                        onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                wifiPermissionLauncher.launch(Manifest.permission.NEARBY_WIFI_DEVICES)
                            } else {
                                wifiPermissionLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                            }
                        },
                        modifier = Modifier.testTag("nearby_scan_button"),
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Scan nearby devices")
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 92.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Standout Atmospheric Hero Banner
            item {
                NearbyHeroBanner(
                    localIp = connectivity.localIpAddress,
                    port = connectivity.transportPort,
                    wifiDirectStatus = connectivity.wifiDirectStatus,
                    isDiscoveryActive = connectivity.isDiscoveryActive,
                    connectedCount = connectivity.activeConnectionsCount,
                    onScan = { viewModel.scanNearby() },
                    onConnectIp = { showDirectIpDialog = true },
                )
            }

            // 2x2 Expressive Feature Grid
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    HubActionTile(
                        title = "Walkie-Talkie",
                        subtitle = "PTT & Live Audio",
                        icon = Icons.Filled.GraphicEq,
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        onClick = { viewModel.navigateTo(RelayScreen.WalkieTalkie) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("hub_tile_walkie"),
                    )
                    HubActionTile(
                        title = "Quick Share",
                        subtitle = "AirDrop Text & Files",
                        icon = Icons.Filled.ContentPasteGo,
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        onClick = { viewModel.navigateTo(RelayScreen.QuickShare) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("hub_tile_quickshare"),
                    )
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    HubActionTile(
                        title = "Local Rooms",
                        subtitle = "QR Group Chat",
                        icon = Icons.Filled.Groups,
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        onClick = { viewModel.navigateTo(RelayScreen.LocalRooms) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("hub_tile_rooms"),
                    )
                    HubActionTile(
                        title = "Emergency",
                        subtitle = "Broadcast Alert",
                        icon = Icons.Filled.Campaign,
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        onClick = { showEmergencyDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("hub_tile_emergency"),
                    )
                }
            }

            // Active File Transfers
            if (transfers.isNotEmpty()) {
                item {
                    SectionHeader(title = "Active Transfers")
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
                                            transfer.isCompleted -> "Done"
                                            else -> "${formatFileSize(transfer.bytesTransferred)} / ${formatFileSize(transfer.totalBytes)}"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (transfer.isFailed || transfer.isCancelled) MaterialTheme.colorScheme.error
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (!transfer.isCompleted && !transfer.isFailed && !transfer.isCancelled) {
                                    IconButton(
                                        onClick = { viewModel.cancelTransfer(transfer.transferId) },
                                        modifier = Modifier.testTag("cancel_transfer_${transfer.transferId}"),
                                    ) {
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

            // Discovered Nearby Peers
            item {
                SectionHeader(
                    title = "Nearby Devices (${peers.size})",
                    subtitle = "No account or internet required — peers appear automatically on the same Wi-Fi, hotspot, or Wi-Fi Direct",
                )
            }

            if (peers.isEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                Icons.Filled.Wifi,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(36.dp),
                            )
                            Text(
                                "Listening for nearby devices…",
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                "Open Relay on another phone on this Wi-Fi or hotspot, or connect directly by IP / QR code.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                FilledTonalButton(onClick = { viewModel.scanNearby() }) {
                                    Text("Scan Again")
                                }
                                if (trustedDevices.isNotEmpty()) {
                                    OutlinedButton(
                                        onClick = { viewModel.reconnectTrustedDevices() },
                                        modifier = Modifier.testTag("nearby_reconnect_trusted_button"),
                                    ) {
                                        Text("Reconnect")
                                    }
                                } else {
                                    OutlinedButton(onClick = { showDirectIpDialog = true }) {
                                        Text("Connect IP")
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                items(peers, key = { it.deviceId }) { peer ->
                    NearbyPeerCard(
                        peer = peer,
                        onConnect = { viewModel.connectPeer(peer) },
                        onOpenQuickShare = { viewModel.navigateTo(RelayScreen.QuickShare) },
                    )
                }
            }
        }
    }

    if (showPairingQr) {
        val qrPayload = RelayQrCodec.encodePairingUri(
            deviceId = viewModel.container.identity.deviceId,
            displayName = settings.displayName.ifBlank { viewModel.container.identity.defaultDeviceName },
            host = connectivity.localIpAddress,
            port = connectivity.transportPort,
            fingerprint = viewModel.container.identity.fingerprint,
            pubKeyBase64 = viewModel.container.identity.publicKeyBase64,
        )
        var pasteCode by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showPairingQr = false },
            title = { Text("Device Pairing QR") },
            text = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    QrCodeImage(payload = qrPayload, size = 190.dp)
                    Text(
                        text = viewModel.container.identity.fingerprint.take(19),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "${connectivity.localIpAddress ?: "No Wi-Fi IP"}:${connectivity.transportPort}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = pasteCode,
                        onValueChange = { pasteCode = it },
                        label = { Text("Paste scanned relay:// link") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (pasteCode.isNotBlank()) viewModel.handleQrPayload(pasteCode)
                    showPairingQr = false
                }) { Text(if (pasteCode.isNotBlank()) "Connect" else "Done") }
            },
        )
    }

    if (showDirectIpDialog) {
        var host by remember { mutableStateOf("") }
        var port by remember { mutableStateOf("45679") }
        AlertDialog(
            onDismissRequest = { showDirectIpDialog = false },
            title = { Text("Direct LAN / PC Connect") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Connect directly to another Android device or Windows Relay companion on the same Wi-Fi or hotspot.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = host,
                        onValueChange = { host = it },
                        label = { Text("IPv4 Address (e.g. 192.168.1.42)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("direct_ip_input"),
                    )
                    OutlinedTextField(
                        value = port,
                        onValueChange = { port = it },
                        label = { Text("TCP Port") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.connectByIp(host, port.toIntOrNull() ?: 45679)
                        showDirectIpDialog = false
                    },
                    modifier = Modifier.testTag("direct_ip_connect_button"),
                ) { Text("Connect") }
            },
            dismissButton = { TextButton(onClick = { showDirectIpDialog = false }) { Text("Cancel") } },
        )
    }

    if (showEmergencyDialog) {
        var alertText by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showEmergencyDialog = false },
            title = { Text("Emergency Broadcast") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Send a high-priority alert immediately to every connected nearby device on your local network.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = alertText,
                        onValueChange = { alertText = it },
                        label = { Text("Alert message") },
                        placeholder = { Text("e.g., Power outage — meet at main hall") },
                        minLines = 2,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("emergency_alert_input"),
                    )
                }
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        if (alertText.isNotBlank()) viewModel.sendEmergencyBroadcast(alertText)
                        showEmergencyDialog = false
                    },
                    modifier = Modifier.testTag("emergency_send_button"),
                ) { Text("Broadcast") }
            },
            dismissButton = { TextButton(onClick = { showEmergencyDialog = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun NearbyHeroBanner(
    localIp: String?,
    port: Int,
    wifiDirectStatus: String,
    isDiscoveryActive: Boolean,
    connectedCount: Int,
    onScan: () -> Unit,
    onConnectIp: () -> Unit,
) {
    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_nearby_mesh_bg)
    } else null

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(176.dp)
            .clip(RoundedCornerShape(24.dp)),
    ) {
        AsyncImage(
            model = R.drawable.img_nearby_mesh_bg,
            contentDescription = "Local mesh radar background",
            placeholder = previewPainter,
            error = previewPainter,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        listOf(Color(0xE6081A1D), Color(0x99081A1D), Color(0x33081A1D))
                    )
                )
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(18.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    color = if (isDiscoveryActive) Color(0xFF2DD4BF).copy(alpha = 0.22f)
                    else Color.White.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(
                        text = if (isDiscoveryActive) "LIVE · $connectedCount CONNECTED" else "PAUSED",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF99F6E4),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = localIp?.let { "$it:$port" } ?: "Wi-Fi LAN Ready",
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                )
                Text(
                    text = wifiDirectStatus,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFCBD5E1),
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onScan,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF2DD4BF),
                        contentColor = Color(0xFF042F2E),
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    modifier = Modifier.testTag("hero_scan_button"),
                ) {
                    Text("Scan Peers", fontWeight = FontWeight.SemiBold)
                }
                OutlinedButton(
                    onClick = onConnectIp,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    Text("Direct IP")
                }
            }
        }
    }
}

@Composable
private fun HubActionTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    containerColor: Color,
    contentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = containerColor,
        shape = RoundedCornerShape(22.dp),
        modifier = modifier
            .height(106.dp)
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(contentColor.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(20.dp))
            }
            Column {
                Text(title, style = MaterialTheme.typography.titleSmall, color = contentColor, maxLines = 1)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = contentColor.copy(alpha = 0.8f), maxLines = 1)
            }
        }
    }
}

@Composable
private fun NearbyPeerCard(
    peer: NearbyPeer,
    onConnect: () -> Unit,
    onOpenQuickShare: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(
                        if (peer.isConnected) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceVariant
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = when (peer.deviceType) {
                        "WINDOWS" -> Icons.Filled.Computer
                        "ANDROID" -> Icons.Filled.PhoneAndroid
                        else -> Icons.Filled.Lan
                    },
                    contentDescription = peer.deviceType,
                    tint = if (peer.isConnected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(peer.displayName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    TransportBadge(transport = peer.transport.name, compact = true)
                    peer.host?.let {
                        Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (peer.isConnected) {
                FilledTonalButton(onClick = onOpenQuickShare) {
                    Text("Share")
                }
            } else {
                Button(onClick = onConnect) {
                    Text("Pair")
                }
            }
        }
    }
}
