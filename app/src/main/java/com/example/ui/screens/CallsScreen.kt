package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.components.AvatarMonogram
import com.example.ui.components.SectionHeader
import com.example.ui.components.TransportBadge
import com.example.ui.components.formatDuration
import com.example.ui.components.formatTimestamp
import com.example.ui.viewmodel.RelayViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CallsScreen(
    viewModel: RelayViewModel,
    modifier: Modifier = Modifier,
) {
    val calls by viewModel.callHistory.collectAsStateWithLifecycle()
    val peers by viewModel.discoveredPeers.collectAsStateWithLifecycle()
    val connected = peers.filter { it.isConnected }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = {
                    Column {
                        Text("Calls", style = MaterialTheme.typography.headlineMedium)
                        Text(
                            "Local LAN voice calls work offline with zero data",
                            style = MaterialTheme.typography.bodySmall,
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (connected.isNotEmpty()) {
                item {
                    SectionHeader(title = "Ready to Call (Nearby)")
                }
                items(connected, key = { "call_peer_${it.deviceId}" }) { peer ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = RoundedCornerShape(18.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AvatarMonogram(title = peer.displayName, seed = peer.deviceId.hashCode(), size = 44.dp, isConnectedDot = true)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(peer.displayName, style = MaterialTheme.typography.titleMedium)
                                TransportBadge(transport = peer.transport.name, compact = true)
                            }
                            IconButton(onClick = { viewModel.startLocalCall(peer.deviceId, peer.displayName, isVideo = false) }) {
                                Icon(Icons.Filled.Call, contentDescription = "Start local voice call", tint = MaterialTheme.colorScheme.primary)
                            }
                            IconButton(onClick = { viewModel.startLocalCall(peer.deviceId, peer.displayName, isVideo = true) }) {
                                Icon(Icons.Filled.Videocam, contentDescription = "Start local video call", tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }

            item {
                SectionHeader(title = "Call History")
            }

            if (calls.isEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Filled.Call, contentDescription = null, modifier = Modifier.size(34.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("No calls yet", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Connect to a nearby device on Wi-Fi or LAN to place direct encrypted calls without internet.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                items(calls, key = { it.id }) { call ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AvatarMonogram(title = call.peerName, seed = call.peerId.hashCode(), size = 44.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(call.peerName, style = MaterialTheme.typography.titleMedium)
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        if (call.isOutgoing) Icons.AutoMirrored.Filled.CallMade
                                        else Icons.AutoMirrored.Filled.CallReceived,
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp),
                                        tint = if (call.isMissed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                    )
                                    Text(
                                        "${formatTimestamp(call.startedAt)} · ${formatDuration(call.durationSec)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    TransportBadge(transport = call.transport, compact = true)
                                }
                            }
                            IconButton(onClick = { viewModel.startLocalCall(call.peerId, call.peerName, call.isVideo) }) {
                                Icon(
                                    if (call.isVideo) Icons.Filled.Videocam else Icons.Filled.Call,
                                    contentDescription = "Call again",
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
