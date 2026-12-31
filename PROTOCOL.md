# Relay Local Interoperable Protocol (v1)

Relay's offline communication engine uses a documented, platform-independent protocol so Android and future Windows desktop companions can discover peers, exchange encrypted messages, share clipboard snippets, stream voice audio, and join local network rooms without internet access or cloud accounts.

## 1. Service Discovery
- **mDNS / DNS-SD (Android NSD / Windows Bonjour/mDNS)**:
  - Service Type: `_relaymesh._tcp.`
  - TXT Records:
    - `ver=1`
    - `id=<deviceId>` (16-hex SHA-256 prefix)
    - `name=<displayName>`
    - `type=ANDROID|WINDOWS|OTHER`
    - `fp=<publicKeyFingerprint>` (first 16 chars of SHA-256 of X.509 EC public key)
    - `port=<tcpPort>` (default `45679`)
- **UDP LAN Beacon (Fallback for hotspots / routers blocking mDNS)**:
  - Port: `45678`
  - Payload: UTF-8 JSON line (`{"type":"BEACON","ver":1,"deviceId":"...","name":"...","deviceType":"...","port":45679,"fp":"..."}`)

## 2. Control & Data Framing (TCP Port `45679`)
Each message is a single UTF-8 JSON object terminated by `\n` (`LF`).

### Handshake (`HELLO` / `HELLO_ACK`)
1. Client connects via TCP and sends `HELLO` containing `deviceId`, `name`, `deviceType`, `pubKey` (Base64 X.509 EC P-256 SPKI), `nonce`, and `ts`.
2. Server checks trusted/blocked list and prompts the user if unknown.
3. Upon approval, server replies `HELLO_ACK` with its `pubKey`, `deviceId`, and `accepted: true`.
4. Both peers derive a 256-bit AES session key via `ECDH (secp256r1)` + `SHA-256` key derivation and verify fingerprints out-of-band via QR code.

### Encrypted Envelope (`SECURE_FRAME`)
```json
{
  "ver": 1,
  "type": "SECURE_FRAME",
  "senderId": "<deviceId>",
  "ts": 1735689600000,
  "nonce": "<base64 12-byte IV>",
  "ct": "<base64 AES-256-GCM ciphertext + 128-bit tag>"
}
```
Replay protection rejects frames older than 5 minutes or with previously seen nonces inside the sliding window.

### Inner Payload Types
- `CHAT_MSG`: private or room text message (`msgId`, `convId`, `content`, `replyPreview`, `roomCode`, `msgType`).
- `MSG_ACK`: delivery/read receipt (`msgId`, `status`: `DELIVERED` | `READ`).
- `QUICK_SHARE`: AirDrop-style explicit transfer (`shareId`, `contentType`: `TEXT`|`LINK`|`CODE`, `preview`, `body`).
- `QUICK_SHARE_ACK`: receiver `ACCEPTED` | `REJECTED` response.
- `EMERGENCY_BROADCAST`: high-priority local alert sent to all connected peers/room members.
- `ROOM_JOIN` / `ROOM_ANNOUNCE`: temporary local room join & announcement using 6-character room code.
- `FILE_META` / `FILE_CHUNK` / `FILE_DONE`: Base64 chunked transfer with SHA-256 digest verification.
- `VOICE_NOTE`: short Push-to-Talk PCM/WAV message (`durationMs`, `sampleRate`, `audioB64`).
- `CALL_SIGNAL`: `RING` | `ACCEPT` | `REJECT` | `END` local LAN call signaling.

## 3. Live Walkie-Talkie & Local Call Audio (UDP Port `45680`)
- Raw signed 16-bit little-endian PCM, mono.
- Default sample rate: `16000 Hz` (configurable `8000` / `16000` / `24000`).
- Header: 4-byte magic `"RLYA"`, 4-byte big-endian sequence number, 4-byte sample rate, followed by 20ms audio frame.
