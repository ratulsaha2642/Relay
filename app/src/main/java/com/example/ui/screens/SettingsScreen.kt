package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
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
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.ThemeMode
import com.example.data.online.launchGoogleSignIn
import com.example.data.online.signOutGoogle
import com.example.ui.components.SectionHeader
import com.example.ui.viewmodel.RelayViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: RelayViewModel,
    modifier: Modifier = Modifier,
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val currentUser by viewModel.currentUser.collectAsStateWithLifecycle()
    val trusted by viewModel.trustedDevices.collectAsStateWithLifecycle()
    val totalMsgs by viewModel.totalMessageCount.collectAsStateWithLifecycle()
    val connectivity by viewModel.connectivityState.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    var showProfileEdit by remember { mutableStateOf(false) }
    var showWipeConfirm by remember { mutableStateOf(false) }

    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.updateNotifications(granted)
        if (!granted) {
            viewModel.showMessage("Notification permission denied")
        }
    }

    val deviceDisplayName = settings.displayName.ifBlank { viewModel.container.identity.defaultDeviceName }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = { Text("Settings", style = MaterialTheme.typography.headlineMedium) },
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
            // Optional Cloud Account
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(20.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Filled.Cloud, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                            Text("Online Messaging Account", style = MaterialTheme.typography.titleMedium)
                        }
                        if (currentUser != null) {
                            Text(
                                text = currentUser?.displayName ?: currentUser?.email ?: "Signed in",
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                text = currentUser?.email.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedButton(
                                onClick = {
                                    signOutGoogle(credentialManager, scope) {
                                        viewModel.showMessage("Signed out — offline Nearby mode stays active")
                                    }
                                },
                                modifier = Modifier.testTag("settings_signout_button"),
                            ) {
                                Icon(Icons.Filled.Logout, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Sign Out")
                            }
                        } else {
                            Text(
                                "Optional. Offline Wi-Fi Direct, Local LAN, Walkie-Talkie, and Quick Share require no account.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Button(
                                onClick = {
                                    launchGoogleSignIn(
                                        context = context,
                                        credentialManager = credentialManager,
                                        scope = scope,
                                        onAuthSuccess = { viewModel.onGoogleSignedIn() },
                                        onAuthError = { viewModel.showMessage(it) },
                                    )
                                },
                                modifier = Modifier.testTag("settings_google_signin_button"),
                            ) {
                                Text("Sign in with Google")
                            }
                        }
                    }
                }
            }

            // Local Device Profile & Key Fingerprint
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(20.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Local Device Identity", style = MaterialTheme.typography.titleMedium)
                                Text(deviceDisplayName, style = MaterialTheme.typography.bodyMedium)
                                Text(settings.statusText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            TextButton(onClick = { showProfileEdit = true }) { Text("Edit") }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Filled.Key, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                            Text(
                                text = "ECDH Fingerprint: ${viewModel.container.identity.fingerprint.take(19)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // Appearance
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(20.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("Appearance", style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ThemeMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = settings.themeMode == mode,
                                    onClick = { viewModel.updateThemeMode(mode) },
                                    label = { Text(mode.name.lowercase().replaceFirstChar { it.uppercase() }) },
                                )
                            }
                        }
                        ToggleRow("Dynamic Color (Android 12+)", settings.dynamicColor) {
                            viewModel.updateDynamicColor(it)
                        }
                    }
                }
            }

            // Offline Communication & Privacy
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(20.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Filled.Security, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("Offline & Security", style = MaterialTheme.typography.titleMedium)
                        }
                        ToggleRow("Discoverable on local Wi-Fi / LAN", settings.discoverableNearby) {
                            viewModel.updateDiscoverable(it)
                        }
                        ToggleRow("Enable Wi-Fi Direct", settings.wifiDirectEnabled) {
                            viewModel.updateWifiDirect(it)
                        }
                        ToggleRow("Allow Quick Share receive", settings.allowClipboardReceive) {
                            viewModel.updateClipboardReceive(it)
                        }
                        ToggleRow("Auto-accept trusted devices", settings.autoAcceptTrusted) {
                            viewModel.updateAutoAcceptTrusted(it)
                        }
                        ToggleRow("Notifications", settings.notificationsEnabled) { enable ->
                            if (enable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.POST_NOTIFICATIONS,
                                ) != PackageManager.PERMISSION_GRANTED
                            ) {
                                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                viewModel.updateNotifications(enable)
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Protocol v1 · NSD _relaymesh._tcp. · TCP ${connectivity.transportPort} · UDP 45678 / 45680 (Windows companion compatible)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Trusted Devices
            item {
                SectionHeader(title = "Trusted & Paired Devices (${trusted.size})")
            }
            if (trusted.isEmpty()) {
                item {
                    Text(
                        "No paired devices yet. Devices you approve in Nearby Hub appear here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(trusted, key = { it.deviceId }) { dev ->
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
                            Column(modifier = Modifier.weight(1f)) {
                                Text(dev.displayName, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "${dev.deviceType} · ${if (dev.isBlocked) "Blocked" else "Trusted"} · ${dev.fingerprint.take(14)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (dev.isBlocked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = { viewModel.toggleBlockDevice(dev.deviceId, !dev.isBlocked) }) {
                                Icon(Icons.Filled.Block, contentDescription = "Toggle block")
                            }
                        }
                    }
                }
            }

            // Storage & Data
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(20.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("Storage & Data", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "$totalMsgs messages stored locally (SQLite / Room)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        ToggleRow("Compress media before transfer", settings.mediaCompression) {
                            viewModel.updateMediaCompression(it)
                        }
                        ToggleRow("Original-quality file sharing", settings.originalQualityFiles) {
                            viewModel.updateOriginalQualityFiles(it)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(onClick = { viewModel.cleanupOldMessages(30) }) {
                                Text("Prune >30d")
                            }
                            Button(
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                onClick = { showWipeConfirm = true },
                                modifier = Modifier.testTag("settings_wipe_data_button"),
                            ) {
                                Icon(Icons.Filled.DeleteForever, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Erase Local")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showProfileEdit) {
        var name by remember { mutableStateOf(deviceDisplayName) }
        var status by remember { mutableStateOf(settings.statusText) }
        AlertDialog(
            onDismissRequest = { showProfileEdit = false },
            title = { Text("Edit Local Profile") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Display Name") }, singleLine = true)
                    OutlinedTextField(value = status, onValueChange = { status = it }, label = { Text("Status") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.updateDisplayName(name)
                    viewModel.updateStatusText(status)
                    showProfileEdit = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showProfileEdit = false }) { Text("Cancel") } },
        )
    }

    if (showWipeConfirm) {
        AlertDialog(
            onDismissRequest = { showWipeConfirm = false },
            title = { Text("Erase all local data?") },
            text = { Text("Deletes all local conversations, queued messages, call history, Quick Share history, and trusted devices on this phone.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = { viewModel.wipeAllLocalData(); showWipeConfirm = false },
                ) { Text("Erase") }
            },
            dismissButton = { TextButton(onClick = { showWipeConfirm = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
