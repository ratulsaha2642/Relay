package com.example.ui.screens

import android.Manifest
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.AudioQuality
import com.example.transport.WalkieState
import com.example.ui.components.AudioWaveformBars
import com.example.ui.components.formatDuration
import com.example.ui.viewmodel.RelayViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WalkieTalkieScreen(
    viewModel: RelayViewModel,
    onBack: () -> Unit,
) {
    BackHandler { onBack() }

    val walkie by viewModel.walkieState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val connectivity by viewModel.connectivityState.collectAsStateWithLifecycle()
    val peers by viewModel.discoveredPeers.collectAsStateWithLifecycle()
    val view = LocalView.current

    var isLiveMode by remember { mutableStateOf(false) }

    val micPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) viewModel.showMessage("Microphone enabled for Walkie-Talkie")
        else viewModel.showMessage("Microphone permission is required to transmit")
    }

    val isActive = walkie.state == WalkieState.RECORDING_PTT ||
        walkie.state == WalkieState.TRANSMITTING_LIVE ||
        walkie.state == WalkieState.RECEIVING_LIVE

    val ringColor by animateColorAsState(
        targetValue = when (walkie.state) {
            WalkieState.TRANSMITTING_LIVE, WalkieState.RECORDING_PTT -> MaterialTheme.colorScheme.secondary
            WalkieState.RECEIVING_LIVE -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.primaryContainer
        },
        label = "pttRing",
    )

    val outerSize by animateDpAsState(
        targetValue = if (isActive) 212.dp + (walkie.amplitude * 28f).dp else 196.dp,
        animationSpec = spring(dampingRatio = 0.55f),
        label = "pttPulse",
    )

    val connectedPeers = peers.filter { it.isConnected }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("walkie_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    Column {
                        Text("Walkie-Talkie", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "${connectedPeers.size} peer(s) linked · UDP 45680",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Mode Switch: Push-to-Talk vs Live Walkie-Talkie
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = !isLiveMode,
                    onClick = { isLiveMode = false; viewModel.stopLiveWalkie() },
                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                    modifier = Modifier.testTag("walkie_mode_ptt"),
                ) { Text("Push-to-Talk") }
                SegmentedButton(
                    selected = isLiveMode,
                    onClick = { isLiveMode = true },
                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                    modifier = Modifier.testTag("walkie_mode_live"),
                ) { Text("Live Stream") }
            }

            // Status Readout & Waveform
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Surface(
                        color = when (walkie.state) {
                            WalkieState.RECORDING_PTT, WalkieState.TRANSMITTING_LIVE -> MaterialTheme.colorScheme.secondaryContainer
                            WalkieState.RECEIVING_LIVE -> MaterialTheme.colorScheme.primaryContainer
                            else -> MaterialTheme.colorScheme.surfaceVariant
                        },
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(Icons.Filled.Radio, contentDescription = null, modifier = Modifier.size(14.dp))
                            Text(
                                text = when (walkie.state) {
                                    WalkieState.RECORDING_PTT -> "RECORDING · ${formatDuration((walkie.durationMs / 1000).toInt())}"
                                    WalkieState.TRANSMITTING_LIVE -> "TRANSMITTING LIVE · ${formatDuration((walkie.durationMs / 1000).toInt())}"
                                    WalkieState.RECEIVING_LIVE -> "RECEIVING FROM ${walkie.activeSpeaker ?: "PEER"}"
                                    WalkieState.PLAYING_CLIP -> "PLAYING CLIP"
                                    WalkieState.IDLE -> if (connectedPeers.isEmpty()) "LOCAL STANDBY" else "READY"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }

                    AudioWaveformBars(
                        amplitude = walkie.amplitude,
                        barCount = 28,
                        activeColor = if (walkie.state == WalkieState.RECEIVING_LIVE) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.secondary,
                    )

                    Text(
                        text = if (isLiveMode) {
                            if (connectedPeers.isEmpty()) "Connect a peer on Wi-Fi LAN to stream live audio."
                            else "Half-duplex UDP audio stream to ${connectedPeers.size} peer(s)."
                        } else {
                            "Hold button to record & send encrypted voice notes."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Big Expressive Hold-to-Talk Button
            Box(
                modifier = Modifier.size(240.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(outerSize)
                        .clip(CircleShape)
                        .background(ringColor.copy(alpha = 0.25f)),
                )
                Box(
                    modifier = Modifier
                        .size(156.dp)
                        .clip(CircleShape)
                        .background(
                            when (walkie.state) {
                                WalkieState.TRANSMITTING_LIVE, WalkieState.RECORDING_PTT -> MaterialTheme.colorScheme.secondary
                                WalkieState.RECEIVING_LIVE -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.primary
                            }
                        )
                        .pointerInput(isLiveMode, settings.handsFreeWalkie) {
                            detectTapGestures(
                                onTap = {
                                    if (settings.handsFreeWalkie || isLiveMode) {
                                        if (!viewModel.container.transport.walkieEngine.hasRecordPermission()) {
                                            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                            return@detectTapGestures
                                        }
                                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                        if (walkie.state == WalkieState.TRANSMITTING_LIVE) {
                                            viewModel.stopLiveWalkie()
                                        } else {
                                            viewModel.startLiveWalkie()
                                        }
                                    }
                                },
                                onPress = {
                                    if (!settings.handsFreeWalkie && !isLiveMode) {
                                        if (!viewModel.container.transport.walkieEngine.hasRecordPermission()) {
                                            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                            return@detectTapGestures
                                        }
                                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                        viewModel.startPttRecording()
                                        tryAwaitRelease()
                                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                        viewModel.stopPttAndSend()
                                    }
                                },
                            )
                        }
                        .testTag("walkie_ptt_button"),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = if (isLiveMode) Icons.Filled.GraphicEq else Icons.Filled.Mic,
                            contentDescription = "Push to Talk",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(44.dp),
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = when {
                                walkie.state == WalkieState.TRANSMITTING_LIVE -> "TAP STOP"
                                walkie.state == WalkieState.RECORDING_PTT -> "RELEASE"
                                isLiveMode || settings.handsFreeWalkie -> "TAP TALK"
                                else -> "HOLD TALK"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    }
                }
            }

            // Bottom Hardware & Quality Controls
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    FilledTonalIconToggleButton(
                        checked = walkie.isMuted,
                        onCheckedChange = { viewModel.toggleWalkieMute() },
                        modifier = Modifier
                            .size(56.dp)
                            .testTag("walkie_mute_button"),
                    ) {
                        Icon(
                            if (walkie.isMuted) Icons.Filled.MicOff else Icons.Filled.Mic,
                            contentDescription = "Toggle microphone mute",
                        )
                    }
                    FilledTonalIconToggleButton(
                        checked = walkie.isSpeakerOn,
                        onCheckedChange = { viewModel.toggleWalkieSpeaker() },
                        modifier = Modifier
                            .size(56.dp)
                            .testTag("walkie_speaker_button"),
                    ) {
                        Icon(
                            if (walkie.isSpeakerOn) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                            contentDescription = "Toggle speaker",
                        )
                    }
                }

                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Hands-free toggle mode", style = MaterialTheme.typography.bodyMedium)
                            Switch(
                                checked = settings.handsFreeWalkie,
                                onCheckedChange = { viewModel.updateHandsFreeWalkie(it) },
                            )
                        }
                        Text("Audio Quality", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AudioQuality.entries.forEach { q ->
                                FilterChip(
                                    selected = settings.audioQuality == q,
                                    onClick = { viewModel.updateAudioQuality(q) },
                                    label = { Text("${q.sampleRate / 1000} kHz") },
                                )
                            }
                        }
                        Text(
                            text = "IP: ${connectivity.localIpAddress ?: "No Wi-Fi"} · Encryption: AES-256-GCM",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
