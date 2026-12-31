package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class TransportType {
    ONLINE,
    WIFI_DIRECT,
    LOCAL_LAN,
    LOCAL_ROOM,
}

enum class MessageType {
    TEXT,
    VOICE,
    IMAGE,
    FILE,
    CLIPBOARD,
    ANNOUNCEMENT,
    EMERGENCY,
}

enum class MessageStatus {
    QUEUED,
    SENDING,
    SENT,
    DELIVERED,
    READ,
    FAILED,
}

@Entity(
    tableName = "conversations",
    indices = [
        Index(value = ["lastMessageTimestamp"]),
        Index(value = ["remotePeerId"]),
        Index(value = ["roomCode"]),
    ]
)
data class ConversationEntity(
    @PrimaryKey val id: String,
    val title: String,
    val isGroup: Boolean = false,
    val transportType: String = TransportType.LOCAL_LAN.name,
    val remotePeerId: String? = null,
    val remoteHost: String? = null,
    val remotePort: Int = 45679,
    val lastMessagePreview: String = "",
    val lastMessageTimestamp: Long = System.currentTimeMillis(),
    val unreadCount: Int = 0,
    val isPinned: Boolean = false,
    val isMuted: Boolean = false,
    val disappearingAfterSec: Int = 0,
    val draftText: String = "",
    val roomCode: String? = null,
    val groupDescription: String = "",
    val memberCount: Int = 2,
    val isPeerConnected: Boolean = false,
    val peerFingerprint: String? = null,
    val avatarSeed: Int = 0,
)

@Entity(
    tableName = "messages",
    indices = [
        Index(value = ["conversationId", "timestamp"]),
        Index(value = ["status"]),
    ]
)
data class MessageEntity(
    @PrimaryKey val id: String,
    val conversationId: String,
    val senderId: String,
    val senderName: String,
    val isOutgoing: Boolean,
    val content: String,
    val type: String = MessageType.TEXT.name,
    val status: String = MessageStatus.SENT.name,
    val transport: String = TransportType.LOCAL_LAN.name,
    val timestamp: Long = System.currentTimeMillis(),
    val replyToMessageId: String? = null,
    val replyPreview: String? = null,
    val reactionsCsv: String = "",
    val isPinned: Boolean = false,
    val isStarred: Boolean = false,
    val isEdited: Boolean = false,
    val isDeleted: Boolean = false,
    val attachmentUri: String? = null,
    val attachmentName: String? = null,
    val attachmentSizeBytes: Long = 0L,
    val attachmentMimeType: String? = null,
    val voiceDurationMs: Long = 0L,
    val isEncrypted: Boolean = true,
)

@Entity(
    tableName = "call_history",
    indices = [Index(value = ["startedAt"])]
)
data class CallHistoryEntity(
    @PrimaryKey val id: String,
    val peerId: String,
    val peerName: String,
    val isVideo: Boolean = false,
    val isOutgoing: Boolean = true,
    val isMissed: Boolean = false,
    val transport: String = TransportType.LOCAL_LAN.name,
    val startedAt: Long = System.currentTimeMillis(),
    val durationSec: Int = 0,
)

@Entity(tableName = "trusted_devices")
data class TrustedDeviceEntity(
    @PrimaryKey val deviceId: String,
    val displayName: String,
    val deviceType: String = "ANDROID",
    val publicKeyBase64: String = "",
    val fingerprint: String = "",
    val lastKnownIp: String? = null,
    val lastKnownPort: Int = 45679,
    val lastSeenAt: Long = System.currentTimeMillis(),
    val isAutoReconnect: Boolean = true,
    val isBlocked: Boolean = false,
    val isTrusted: Boolean = true,
)

@Entity(
    tableName = "quick_share_history",
    indices = [Index(value = ["timestamp"])]
)
data class QuickShareHistoryEntity(
    @PrimaryKey val id: String,
    val peerId: String,
    val peerName: String,
    val direction: String, // SENT or RECEIVED
    val contentType: String, // TEXT, LINK, CODE, FILE
    val preview: String,
    val fullContent: String,
    val fileSizeBytes: Long = 0L,
    val timestamp: Long = System.currentTimeMillis(),
    val status: String = "COMPLETED", // PENDING, ACCEPTED, REJECTED, COMPLETED, FAILED
)
