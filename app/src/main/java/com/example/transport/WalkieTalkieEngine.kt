package com.example.transport

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.util.UUID
import kotlin.math.sqrt

enum class WalkieState {
    IDLE,
    RECORDING_PTT,
    TRANSMITTING_LIVE,
    RECEIVING_LIVE,
    PLAYING_CLIP,
}

data class WalkieUiSnapshot(
    val state: WalkieState = WalkieState.IDLE,
    val amplitude: Float = 0f, // 0..1 normalized RMS level
    val activeSpeaker: String? = null,
    val isMuted: Boolean = false,
    val isSpeakerOn: Boolean = true,
    val sampleRate: Int = 16000,
    val durationMs: Long = 0L,
    val statusMessage: String = "Standby",
)

/**
 * Real PCM audio engine using Android AudioRecord and AudioTrack.
 * Supports both Push-to-Talk voice notes (saved locally as WAV) and
 * live half-duplex UDP streaming over port 45680.
 */
class WalkieTalkieEngine(context: Context) {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private val _state = MutableStateFlow(WalkieUiSnapshot())
    val state: StateFlow<WalkieUiSnapshot> = _state.asStateFlow()

    private var recordJob: Job? = null
    private var receiveJob: Job? = null
    private var playJob: Job? = null
    private var udpRxSocket: DatagramSocket? = null
    private var sequenceNumber = 0

    private var pttBuffer: ByteArrayOutputStream? = null
    private var pttStartedAt = 0L

    fun hasRecordPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            appContext,
            android.Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED

    fun setSampleRate(rate: Int) {
        _state.update { it.copy(sampleRate = rate.coerceIn(8000, 24000)) }
    }

    fun toggleMute() {
        _state.update { it.copy(isMuted = !it.isMuted) }
    }

    @Suppress("DEPRECATION")
    fun toggleSpeaker() {
        val next = !_state.value.isSpeakerOn
        runCatching { audioManager?.isSpeakerphoneOn = next }
        _state.update { it.copy(isSpeakerOn = next) }
    }

    /**
     * Starts listening for live Walkie-Talkie PCM packets on UDP port 45680.
     */
    fun startLiveReceiver(scope: CoroutineScope) {
        if (receiveJob?.isActive == true) return
        receiveJob = scope.launch(Dispatchers.IO) {
            var track: AudioTrack? = null
            var activeRate = 0
            try {
                val socket = DatagramSocket(null).apply {
                    reuseAddress = true
                    bind(InetSocketAddress(RELAY_AUDIO_UDP_PORT))
                    soTimeout = 1200
                }
                udpRxSocket = socket
                val packetBuf = ByteArray(4096)
                while (isActive) {
                    val packet = DatagramPacket(packetBuf, packetBuf.size)
                    try {
                        socket.receive(packet)
                    } catch (_: java.net.SocketTimeoutException) {
                        if (_state.value.state == WalkieState.RECEIVING_LIVE) {
                            _state.update {
                                it.copy(
                                    state = WalkieState.IDLE,
                                    amplitude = 0f,
                                    activeSpeaker = null,
                                    statusMessage = "Standby",
                                )
                            }
                        }
                        continue
                    }
                    if (packet.length <= HEADER_BYTES) continue
                    val magic = String(packet.data, 0, 4, Charsets.US_ASCII)
                    if (magic != MAGIC_HEADER) continue
                    val bb = ByteBuffer.wrap(packet.data, 4, 8)
                    bb.int // sequence
                    val rate = bb.int.takeIf { it in 8000..48000 } ?: 16000
                    val pcmLen = packet.length - HEADER_BYTES
                    if (pcmLen <= 0) continue

                    if (track == null || activeRate != rate) {
                        track?.release()
                        val minBuf = AudioTrack.getMinBufferSize(
                            rate,
                            AudioFormat.CHANNEL_OUT_MONO,
                            AudioFormat.ENCODING_PCM_16BIT,
                        ).coerceAtLeast(2048)
                        track = AudioTrack.Builder()
                            .setAudioAttributes(
                                AudioAttributes.Builder()
                                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                    .build()
                            )
                            .setAudioFormat(
                                AudioFormat.Builder()
                                    .setSampleRate(rate)
                                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                                    .build()
                            )
                            .setBufferSizeInBytes(minBuf * 2)
                            .build()
                        track.play()
                        activeRate = rate
                    }

                    val amp = computeRmsNormalized(packet.data, HEADER_BYTES, pcmLen)
                    _state.update {
                        it.copy(
                            state = WalkieState.RECEIVING_LIVE,
                            amplitude = amp,
                            activeSpeaker = packet.address?.hostAddress ?: "Nearby Peer",
                            statusMessage = "Receiving live audio",
                        )
                    }
                    track.write(packet.data, HEADER_BYTES, pcmLen)
                }
            } catch (e: Exception) {
                Log.d(TAG, "Live receiver ended: ${e.message}")
            } finally {
                runCatching { track?.stop(); track?.release() }
                runCatching { udpRxSocket?.close() }
                udpRxSocket = null
            }
        }
    }

    fun stopLiveReceiver() {
        receiveJob?.cancel()
        receiveJob = null
        runCatching { udpRxSocket?.close() }
        udpRxSocket = null
    }

    /**
     * Push-to-Talk: starts recording microphone PCM into memory buffer.
     */
    @SuppressLint("MissingPermission")
    fun startPttRecording(scope: CoroutineScope) {
        if (!hasRecordPermission()) {
            _state.update { it.copy(statusMessage = "Microphone permission required") }
            return
        }
        if (recordJob?.isActive == true) return
        val rate = _state.value.sampleRate
        val buffer = ByteArrayOutputStream()
        pttBuffer = buffer
        pttStartedAt = System.currentTimeMillis()
        _state.update {
            it.copy(state = WalkieState.RECORDING_PTT, durationMs = 0L, statusMessage = "Recording voice note…")
        }

        recordJob = scope.launch(Dispatchers.IO) {
            var recorder: AudioRecord? = null
            try {
                val minBuf = AudioRecord.getMinBufferSize(
                    rate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                ).coerceAtLeast(2048)
                recorder = AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    rate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2,
                )
                if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                    _state.update { it.copy(state = WalkieState.IDLE, statusMessage = "Microphone unavailable") }
                    return@launch
                }
                recorder.startRecording()
                val chunk = ByteArray(minBuf)
                while (isActive) {
                    val read = recorder.read(chunk, 0, chunk.size)
                    if (read > 0 && !_state.value.isMuted) {
                        buffer.write(chunk, 0, read)
                        val amp = computeRmsNormalized(chunk, 0, read)
                        _state.update {
                            it.copy(
                                amplitude = amp,
                                durationMs = System.currentTimeMillis() - pttStartedAt,
                            )
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "PTT recording error: ${e.message}")
                _state.update { it.copy(state = WalkieState.IDLE, statusMessage = "Mic error: ${e.message}") }
            } finally {
                runCatching { recorder?.stop(); recorder?.release() }
            }
        }
    }

    /**
     * Stops Push-to-Talk recording and writes a standard WAV file to cache/voice.
     * Returns Pair(file, durationMs) or null if empty/too short.
     */
    fun stopPttRecordingAndSave(): Pair<File, Long>? {
        recordJob?.cancel()
        recordJob = null
        val duration = System.currentTimeMillis() - pttStartedAt
        val pcmBytes = pttBuffer?.toByteArray() ?: return null
        pttBuffer = null
        _state.update {
            it.copy(state = WalkieState.IDLE, amplitude = 0f, statusMessage = "Standby")
        }
        if (pcmBytes.size < 1600 || duration < 250L) return null
        val dir = File(appContext.filesDir, "voice").apply { mkdirs() }
        val file = File(dir, "ptt_${UUID.randomUUID().toString().take(8)}.wav")
        return runCatching {
            writeWavFile(file, pcmBytes, _state.value.sampleRate)
            file to duration
        }.getOrNull()
    }

    /**
     * Starts live half-duplex UDP streaming to one or more peer IP addresses.
     */
    @SuppressLint("MissingPermission")
    fun startLiveTransmit(scope: CoroutineScope, targetHosts: List<String>) {
        if (!hasRecordPermission()) {
            _state.update { it.copy(statusMessage = "Microphone permission required") }
            return
        }
        if (targetHosts.isEmpty()) {
            _state.update { it.copy(statusMessage = "Connect a nearby peer first") }
            return
        }
        if (recordJob?.isActive == true) return
        val rate = _state.value.sampleRate
        val started = System.currentTimeMillis()
        _state.update {
            it.copy(state = WalkieState.TRANSMITTING_LIVE, durationMs = 0L, statusMessage = "Live TX to ${targetHosts.size} peer(s)")
        }

        recordJob = scope.launch(Dispatchers.IO) {
            var recorder: AudioRecord? = null
            var txSocket: DatagramSocket? = null
            try {
                txSocket = DatagramSocket()
                val targets = targetHosts.mapNotNull { runCatching { InetAddress.getByName(it) }.getOrNull() }
                val minBuf = AudioRecord.getMinBufferSize(
                    rate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                ).coerceAtLeast(1280)
                recorder = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    rate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2,
                )
                if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                    _state.update { it.copy(state = WalkieState.IDLE, statusMessage = "Microphone unavailable") }
                    return@launch
                }
                recorder.startRecording()
                val frameSize = 640 // ~20ms at 16kHz 16-bit mono
                val readBuf = ByteArray(frameSize)
                while (isActive) {
                    val read = recorder.read(readBuf, 0, readBuf.size)
                    if (read > 0 && !_state.value.isMuted) {
                        val packetData = ByteArray(HEADER_BYTES + read)
                        System.arraycopy(MAGIC_HEADER.toByteArray(Charsets.US_ASCII), 0, packetData, 0, 4)
                        val bb = ByteBuffer.wrap(packetData, 4, 8)
                        bb.putInt(++sequenceNumber)
                        bb.putInt(rate)
                        System.arraycopy(readBuf, 0, packetData, HEADER_BYTES, read)
                        for (addr in targets) {
                            runCatching {
                                txSocket.send(DatagramPacket(packetData, packetData.size, addr, RELAY_AUDIO_UDP_PORT))
                            }
                        }
                        val amp = computeRmsNormalized(readBuf, 0, read)
                        _state.update {
                            it.copy(amplitude = amp, durationMs = System.currentTimeMillis() - started)
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Live TX error: ${e.message}")
            } finally {
                runCatching { recorder?.stop(); recorder?.release() }
                runCatching { txSocket?.close() }
                _state.update { it.copy(state = WalkieState.IDLE, amplitude = 0f, statusMessage = "Standby") }
            }
        }
    }

    fun stopLiveTransmit() {
        recordJob?.cancel()
        recordJob = null
        _state.update { it.copy(state = WalkieState.IDLE, amplitude = 0f, statusMessage = "Standby") }
    }

    /**
     * Plays a saved WAV voice clip using AudioTrack.
     */
    fun playWavFile(scope: CoroutineScope, path: String) {
        playJob?.cancel()
        val file = File(path)
        if (!file.exists()) return
        playJob = scope.launch(Dispatchers.IO) {
            var track: AudioTrack? = null
            try {
                val bytes = file.readBytes()
                if (bytes.size <= 44) return@launch
                val sampleRate = ByteBuffer.wrap(bytes, 24, 4).order(java.nio.ByteOrder.LITTLE_ENDIAN).int
                    .takeIf { it in 8000..48000 } ?: 16000
                val minBuf = AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                ).coerceAtLeast(2048)
                track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setSampleRate(sampleRate)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(minBuf)
                    .build()
                _state.update { it.copy(state = WalkieState.PLAYING_CLIP, statusMessage = "Playing voice message") }
                track.play()
                track.write(bytes, 44, bytes.size - 44)
                val durationMs = ((bytes.size - 44).toLong() * 1000L) / (sampleRate * 2L)
                kotlinx.coroutines.delay(durationMs.coerceIn(100L, 60_000L))
            } catch (e: Exception) {
                Log.w(TAG, "Playback error: ${e.message}")
            } finally {
                runCatching { track?.stop(); track?.release() }
                _state.update { it.copy(state = WalkieState.IDLE, amplitude = 0f, statusMessage = "Standby") }
            }
        }
    }

    fun release() {
        stopLiveTransmit()
        stopLiveReceiver()
        playJob?.cancel()
    }

    private fun computeRmsNormalized(buffer: ByteArray, offset: Int, length: Int): Float {
        var sum = 0.0
        val sampleCount = length / 2
        if (sampleCount == 0) return 0f
        var i = offset
        while (i + 1 < offset + length) {
            val lo = buffer[i].toInt() and 0xFF
            val hi = buffer[i + 1].toInt()
            val sample = (hi shl 8) or lo
            sum += sample * sample
            i += 2
        }
        val rms = sqrt(sum / sampleCount)
        return (rms / 8500.0).toFloat().coerceIn(0f, 1f)
    }

    private fun writeWavFile(file: File, pcm: ByteArray, sampleRate: Int) {
        val totalDataLen = pcm.size + 36
        val byteRate = sampleRate * 2
        val header = ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(totalDataLen)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1) // PCM
            putShort(1) // mono
            putInt(sampleRate)
            putInt(byteRate)
            putShort(2) // block align
            putShort(16) // bits per sample
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(pcm.size)
        }
        FileOutputStream(file).use { out ->
            out.write(header.array())
            out.write(pcm)
        }
    }

    companion object {
        private const val TAG = "WalkieTalkie"
        private const val MAGIC_HEADER = "RLYA"
        private const val HEADER_BYTES = 12
    }
}
