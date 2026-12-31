package com.example.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.transport.EmergencyAlertEvent
import com.example.ui.components.AvatarMonogram
import com.example.ui.components.formatDuration
import com.example.ui.screens.CallsScreen
import com.example.ui.screens.ChatDetailScreen
import com.example.ui.screens.ChatsScreen
import com.example.ui.screens.LocalRoomsScreen
import com.example.ui.screens.NearbyScreen
import com.example.ui.screens.QuickShareScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.StarredMessagesScreen
import com.example.ui.screens.WalkieTalkieScreen
import com.example.ui.viewmodel.RelayScreen
import com.example.ui.viewmodel.RelayViewModel
import kotlinx.coroutines.delay

private data class NavTab(
    val screen: RelayScreen,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
)

private val PrimaryTabs = listOf(
    NavTab(RelayScreen.Chats, "Chats", Icons.Filled.ChatBubble, Icons.Outlined.ChatBubbleOutline, "nav_chats"),
    NavTab(RelayScreen.Nearby, "Nearby", Icons.Filled.Radar, Icons.Outlined.Radar, "nav_nearby"),
    NavTab(RelayScreen.Calls, "Calls", Icons.Filled.Call, Icons.Outlined.Call, "nav_calls"),
    NavTab(RelayScreen.Settings, "Settings", Icons.Filled.Settings, Icons.Outlined.Settings, "nav_settings"),
)

@Composable
fun RelayApp(viewModel: RelayViewModel) {
    val currentScreen by viewModel.currentScreen.collectAsStateWithLifecycle()
    val pendingConnection by viewModel.pendingConnection.collectAsStateWithLifecycle()
    val incomingShare by viewModel.incomingQuickShare.collectAsStateWithLifecycle()
    val activeCall by viewModel.activeCall.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    var latestEmergency by remember { mutableStateOf<EmergencyAlertEvent?>(null) }

    LaunchedEffect(Unit) {
        viewModel.snackbarMessage.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.emergencyAlerts.collect { alert ->
            latestEmergency = alert
        }
    }

    val isTopLevel = currentScreen in listOf(
        RelayScreen.Chats,
        RelayScreen.Nearby,
        RelayScreen.Calls,
        RelayScreen.Settings,
    )

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.navigationBars,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (isTopLevel && !useRail) {
                    NavigationBar(windowInsets = WindowInsets.navigationBars) {
                        PrimaryTabs.forEach { tab ->
                            val selected = currentScreen == tab.screen
                            NavigationBarItem(
                                selected = selected,
                                onClick = { viewModel.navigateTo(tab.screen) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label,
                                    )
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag(tab.testTag),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (isTopLevel && useRail) {
                    NavigationRail {
                        Spacer(Modifier.height(12.dp))
                        PrimaryTabs.forEach { tab ->
                            val selected = currentScreen == tab.screen
                            NavigationRailItem(
                                selected = selected,
                                onClick = { viewModel.navigateTo(tab.screen) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label,
                                    )
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag(tab.testTag),
                            )
                        }
                    }
                }

                when (val screen = currentScreen) {
                    RelayScreen.Chats -> ChatsScreen(viewModel = viewModel, modifier = Modifier.weight(1f))
                    RelayScreen.Nearby -> NearbyScreen(viewModel = viewModel, modifier = Modifier.weight(1f))
                    RelayScreen.Calls -> CallsScreen(viewModel = viewModel, modifier = Modifier.weight(1f))
                    RelayScreen.Settings -> SettingsScreen(viewModel = viewModel, modifier = Modifier.weight(1f))
                    is RelayScreen.ChatDetail -> ChatDetailScreen(
                        conversationId = screen.conversationId,
                        isOnlineCloud = screen.isOnlineCloud,
                        viewModel = viewModel,
                        onBack = { viewModel.navigateBack() },
                    )
                    RelayScreen.WalkieTalkie -> WalkieTalkieScreen(
                        viewModel = viewModel,
                        onBack = { viewModel.navigateBack() },
                    )
                    RelayScreen.QuickShare -> QuickShareScreen(
                        viewModel = viewModel,
                        onBack = { viewModel.navigateBack() },
                    )
                    RelayScreen.LocalRooms -> LocalRoomsScreen(
                        viewModel = viewModel,
                        onBack = { viewModel.navigateBack() },
                    )
                    RelayScreen.StarredMessages -> StarredMessagesScreen(
                        viewModel = viewModel,
                        onBack = { viewModel.navigateBack() },
                    )
                }
            }
        }
    }

    // Incoming Pairing Approval Dialog (Explicit Security Gate!)
    pendingConnection?.let { req ->
        AlertDialog(
            onDismissRequest = { viewModel.respondToConnection(req.requestId, false) },
            title = { Text("Connection Request") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${req.displayName} (${req.deviceType}) wants to pair over local Wi-Fi.")
                    Text("IP: ${req.host}", style = MaterialTheme.typography.labelSmall)
                    Text("Fingerprint: ${req.fingerprint}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
            },
            confirmButton = {
                Button(onClick = { viewModel.respondToConnection(req.requestId, true) }) {
                    Text("Accept & Trust")
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.respondToConnection(req.requestId, false) }) {
                    Text("Decline")
                }
            },
        )
    }

    // Incoming Quick Share Approval Dialog (Explicit Privacy Gate!)
    incomingShare?.let { share ->
        AlertDialog(
            onDismissRequest = { viewModel.respondToQuickShare(false) },
            title = { Text("Incoming Quick Share") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("From ${share.senderName} · ${share.contentType}", style = MaterialTheme.typography.labelMedium)
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(share.preview, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cb.setPrimaryClip(ClipData.newPlainText("Relay Quick Share", share.fullContent))
                    viewModel.respondToQuickShare(true)
                    if (share.contentType == "LINK" && (share.fullContent.startsWith("http://") || share.fullContent.startsWith("https://"))) {
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(share.fullContent))) }
                    }
                    viewModel.showMessage("Copied received content to clipboard")
                }) {
                    Text("Accept & Copy")
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.respondToQuickShare(false) }) { Text("Reject") }
            },
        )
    }

    // Emergency Broadcast Alert Modal
    latestEmergency?.let { alert ->
        AlertDialog(
            onDismissRequest = { latestEmergency = null },
            containerColor = MaterialTheme.colorScheme.errorContainer,
            icon = { Icon(Icons.Filled.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer) },
            title = { Text("Emergency Broadcast", color = MaterialTheme.colorScheme.onErrorContainer) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("From: ${alert.senderName}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onErrorContainer)
                    Text(alert.message, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onErrorContainer)
                }
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = { latestEmergency = null },
                ) { Text("Acknowledge") }
            },
        )
    }

    // Active Local LAN Call Overlay
    activeCall?.let { call ->
        var elapsed by remember(call.callId, call.state) { mutableIntStateOf(0) }
        LaunchedEffect(call.callId, call.state) {
            while (call.state == "CONNECTED") {
                delay(1000L)
                elapsed++
            }
        }
        AlertDialog(
            onDismissRequest = {},
            title = { Text(if (call.isVideo) "Local Video Call" else "Local Voice Call") },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    AvatarMonogram(title = call.peerName, seed = call.peerId.hashCode(), size = 72.dp, isConnectedDot = true)
                    Text(call.peerName, style = MaterialTheme.typography.titleLarge)
                    Text(
                        when (call.state) {
                            "CONNECTED" -> "Connected · ${formatDuration(elapsed)}"
                            "INCOMING" -> "Incoming local call…"
                            else -> "Calling over LAN…"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            },
            confirmButton = {
                if (call.state == "INCOMING") {
                    Button(onClick = { viewModel.answerCall() }) {
                        Icon(Icons.Filled.Call, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Answer")
                    }
                }
            },
            dismissButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = { viewModel.endCall() },
                ) {
                    Icon(Icons.Filled.CallEnd, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("End")
                }
            },
        )
    }
}
