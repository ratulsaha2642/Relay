package com.example.security

import android.content.Context
import android.os.Build
import android.util.Base64
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Collections
import java.util.LinkedHashMap
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Manages the device's persistent EC P-256 identity keypair, SHA-256 fingerprint,
 * ECDH session key derivation, AES-256-GCM authenticated encryption, and replay protection.
 * Uses only standard Java Cryptography Architecture (JCA) primitives.
 */
class DeviceIdentityManager(context: Context? = null) {

    private val prefs = context?.applicationContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val secureRandom = SecureRandom()
    private val keyPair: KeyPair
    private val replayWindow: MutableMap<String, Long> = Collections.synchronizedMap(
        object : LinkedHashMap<String, Long>(256, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean {
                return size > MAX_REPLAY_CACHE_SIZE
            }
        }
    )

    val deviceId: String
    val publicKeyBase64: String
    val fingerprint: String
    val defaultDeviceName: String

    init {
        keyPair = loadOrGenerateKeyPair()
        val encodedPub = keyPair.public.encoded
        publicKeyBase64 = Base64.encodeToString(encodedPub, Base64.NO_WRAP)
        val shaHex = sha256Hex(encodedPub)
        deviceId = shaHex.take(16)
        fingerprint = shaHex.take(32).uppercase().chunked(4).joinToString(" ")
        defaultDeviceName = buildDefaultDeviceName()
    }

    private fun buildDefaultDeviceName(): String {
        val model = Build.MODEL?.trim().orEmpty()
        return if (model.isNotBlank() && !model.equals("unknown", ignoreCase = true)) {
            model
        } else {
            "Relay-${deviceId.take(4).uppercase()}"
        }
    }

    private fun loadOrGenerateKeyPair(): KeyPair {
        val storedPub = prefs?.getString(KEY_PUB, null)
        val storedPriv = prefs?.getString(KEY_PRIV, null)
        if (!storedPub.isNullOrBlank() && !storedPriv.isNullOrBlank()) {
            runCatching {
                val kf = KeyFactory.getInstance("EC")
                val pub = kf.generatePublic(X509EncodedKeySpec(Base64.decode(storedPub, Base64.NO_WRAP)))
                val priv = kf.generatePrivate(PKCS8EncodedKeySpec(Base64.decode(storedPriv, Base64.NO_WRAP)))
                return KeyPair(pub, priv)
            }
        }
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"), secureRandom)
        val generated = kpg.generateKeyPair()
        prefs?.edit()
            ?.putString(KEY_PUB, Base64.encodeToString(generated.public.encoded, Base64.NO_WRAP))
            ?.putString(KEY_PRIV, Base64.encodeToString(generated.private.encoded, Base64.NO_WRAP))
            ?.apply()
        return generated
    }

    /**
     * Derives a 256-bit AES session key from a peer's Base64 X.509 EC public key using ECDH + SHA-256.
     */
    fun deriveSessionKey(peerPublicKeyBase64: String): ByteArray {
        val peerBytes = Base64.decode(peerPublicKeyBase64, Base64.NO_WRAP)
        val peerKey: PublicKey = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(peerBytes))
        val ka = KeyAgreement.getInstance("ECDH")
        ka.init(keyPair.private)
        ka.doPhase(peerKey, true)
        val sharedSecret = ka.generateSecret()
        return MessageDigest.getInstance("SHA-256").digest(sharedSecret)
    }

    /**
     * Computes a human-readable verification fingerprint from a peer's Base64 public key.
     */
    fun fingerprintFor(peerPublicKeyBase64: String): String {
        return runCatching {
            val bytes = Base64.decode(peerPublicKeyBase64, Base64.NO_WRAP)
            sha256Hex(bytes).take(16).uppercase().chunked(4).joinToString(" ")
        }.getOrDefault("UNVERIFIED")
    }

    fun deviceIdFor(peerPublicKeyBase64: String): String {
        return runCatching {
            val bytes = Base64.decode(peerPublicKeyBase64, Base64.NO_WRAP)
            sha256Hex(bytes).take(16)
        }.getOrDefault("")
    }

    data class EncryptedPayload(val nonceBase64: String, val ciphertextBase64: String)

    fun encryptAesGcm(sessionKey: ByteArray, plaintext: String): EncryptedPayload {
        val iv = ByteArray(GCM_IV_LENGTH)
        secureRandom.nextBytes(iv)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(sessionKey, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        val ct = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        return EncryptedPayload(
            nonceBase64 = Base64.encodeToString(iv, Base64.NO_WRAP),
            ciphertextBase64 = Base64.encodeToString(ct, Base64.NO_WRAP),
        )
    }

    fun decryptAesGcm(sessionKey: ByteArray, nonceBase64: String, ciphertextBase64: String): String {
        val iv = Base64.decode(nonceBase64, Base64.NO_WRAP)
        val ct = Base64.decode(ciphertextBase64, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(sessionKey, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        return String(cipher.doFinal(ct), Charsets.UTF_8)
    }

    /**
     * Rejects stale frames (>5 min) and replayed nonces within the sliding window.
     */
    fun validateFreshnessAndRecord(nonce: String, timestampMs: Long, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (nonce.isBlank()) return false
        if (kotlin.math.abs(nowMs - timestampMs) > MAX_CLOCK_SKEW_MS) return false
        synchronized(replayWindow) {
            if (replayWindow.containsKey(nonce)) return false
            replayWindow[nonce] = nowMs
            return true
        }
    }

    fun randomNonceBase64(length: Int = 12): String {
        val bytes = ByteArray(length)
        secureRandom.nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    companion object {
        private const val PREFS_NAME = "relay_device_identity"
        private const val KEY_PUB = "ec_pub_key"
        private const val KEY_PRIV = "ec_priv_key"
        private const val GCM_IV_LENGTH = 12
        private const val GCM_TAG_BITS = 128
        private const val MAX_CLOCK_SKEW_MS = 5 * 60 * 1000L
        private const val MAX_REPLAY_CACHE_SIZE = 1024

        fun sha256Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            val sb = StringBuilder(digest.size * 2)
            for (b in digest) {
                sb.append(String.format("%02x", b))
            }
            return sb.toString()
        }
    }
}
