package com.example

import com.example.data.repository.RelayRepository
import com.example.security.DeviceIdentityManager
import com.example.transport.RelayQrCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class RelayCoreUnitTest {

    @Test
    fun ecdhSessionKeyMatchesAndEncryptsRoundTrip() {
        val context = RuntimeEnvironment.getApplication()
        val alice = DeviceIdentityManager(context = null)
        val bob = DeviceIdentityManager(context = context)

        val aliceKey = alice.deriveSessionKey(bob.publicKeyBase64)
        val bobKey = bob.deriveSessionKey(alice.publicKeyBase64)
        assertTrue(aliceKey.contentEquals(bobKey))
        assertNotEquals(alice.deviceId, bob.deviceId)

        val secretMessage = "Meet at Hall B — Wi-Fi Direct active!"
        val encrypted = alice.encryptAesGcm(aliceKey, secretMessage)
        val decrypted = bob.decryptAesGcm(bobKey, encrypted.nonceBase64, encrypted.ciphertextBase64)
        assertEquals(secretMessage, decrypted)
    }

    @Test
    fun replayWindowRejectsDuplicateNonceAndStaleTimestamp() {
        val id = DeviceIdentityManager(context = null)
        val now = 1_735_689_600_000L
        assertTrue(id.validateFreshnessAndRecord("nonce_abc", now, now))
        // Duplicate nonce rejected
        assertFalse(id.validateFreshnessAndRecord("nonce_abc", now, now + 1000))
        // Stale frame (>5 min old) rejected
        assertFalse(id.validateFreshnessAndRecord("nonce_old", now - 6 * 60 * 1000L, now))
    }

    @Test
    fun roomCodesAreSixUppercaseAlphanumericChars() {
        val code = RelayRepository.generateRoomCode()
        assertEquals(6, code.length)
        assertTrue(code.matches(Regex("^[A-Z0-9]{6}$")))
    }

    @Test
    fun qrCodecRoundTripsPairAndRoomUris() {
        val pairUri = RelayQrCodec.encodePairingUri(
            deviceId = "dev_123",
            displayName = "Pixel 9 Lab",
            host = "192.168.43.1",
            port = 45679,
            fingerprint = "AA:BB:CC:DD",
            pubKeyBase64 = "BASE64KEY==",
        )
        val parsedPair = RelayQrCodec.parse(pairUri)
        assertNotNull(parsedPair)
        assertEquals("PAIR", parsedPair!!.kind)
        assertEquals("dev_123", parsedPair.id)
        assertEquals("Pixel 9 Lab", parsedPair.name)
        assertEquals("192.168.43.1", parsedPair.host)
        assertEquals(45679, parsedPair.port)
        assertEquals("AA:BB:CC:DD", parsedPair.fingerprint)
        assertEquals("BASE64KEY==", parsedPair.pubKey)

        val roomUri = RelayQrCodec.encodeRoomUri(
            roomCode = "ab12cd",
            roomTitle = "Study Room",
            host = "10.0.0.5",
            port = 45681,
        )
        val parsedRoom = RelayQrCodec.parse(roomUri)
        assertNotNull(parsedRoom)
        assertEquals("ROOM", parsedRoom!!.kind)
        assertEquals("AB12CD", parsedRoom.roomCode)
        assertEquals("Study Room", parsedRoom.name)
        assertEquals("10.0.0.5", parsedRoom.host)
        assertEquals(45681, parsedRoom.port)
    }

    @Test
    fun qrCodecRejectsInvalidSchemesAndHosts() {
        assertNull(RelayQrCodec.parse("https://example.com/pair?id=1"))
        assertNull(RelayQrCodec.parse("relay://unknown?foo=bar"))
        assertNull(RelayQrCodec.parse("not a uri at all"))
    }
}
