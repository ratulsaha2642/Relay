package com.example.data.repository

import android.content.Context
import android.net.Uri
import com.example.data.local.CallHistoryEntity
import com.example.data.local.ConversationEntity
import com.example.data.local.MessageEntity
import com.example.data.local.MessageStatus
import com.example.data.local.MessageType
import com.example.data.local.QuickShareHistoryEntity
import com.example.data.local.RelayDatabase
import com.example.data.local.TransportType
import com.example.data.local.TrustedDeviceEntity
import com.example.transport.OfflineTransportCoordinator
import kotlinx.coroutines.flow.Flow
import java.io.File
import java.util.UUID

/**
 * Local-first repository backed by Room and OfflineTransportCoordinator.
 * All offline chat, rooms, queue, Quick Share, and walkie-talkie operations work
 * with zero internet connection and zero account requirements.
 */
class RelayRepository(
    val database: RelayDatabase,
    val transport: OfflineTransportCoordinator,
    private val getDisplayName: () -> String,
) {
    val conversations: Flow<List<ConversationEntity>> = database.conversationDao().observeAll()
    val callHistory: Flow<List<CallHistoryEntity>> = database.callHistoryDao().observeAll()
    val trustedDevices: Flow<List<TrustedDeviceEntity>> = database.trustedDeviceDao().observeAll()
    val quickShareHistory: Flow<List<QuickShareHistoryEntity>> = database.quickShareDao().observeAll()
    val queuedMessageCount: Flow<Int> = database.messageDao().observeQueuedCount()
    val totalMessageCount: Flow<Int> = database.messageDao().observeTotalCount()
    val starredMessages: Flow<List<MessageEntity>> = database.messageDao().observeStarred()

    fun observeConversation(id: String): Flow<ConversationEntity?> =
        database.conversationDao().observeById(id)

    fun observeMessages(conversationId: String): Flow<List<MessageEntity>> =
        database.messageDao().observeForConversation(conversationId)

    suspend fun searchMessages(conversationId: String, query: String): List<MessageEntity> =
        if (query.isBlank()) emptyList()
        else database.messageDao().searchInConversation(conversationId, query.trim())

    suspend fun createLocalConversation(
        title: String,
        isGroup: Boolean,
        transportType: TransportType,
        description: String = "",
        remotePeerId: String? = null,
        remoteHost: String? = null,
    ): ConversationEntity {
        val id = when {
            remotePeerId != null -> "local_$remotePeerId"
            else -> "chat_${UUID.randomUUID().toString().take(8)}"
        }
        val entity = ConversationEntity(
            id = id,
            title = title.trim().ifBlank { "New Conversation" },
            isGroup = isGroup,
            transportType = transportType.name,
            remotePeerId = remotePeerId,
            remoteHost = remoteHost,
            groupDescription = description.trim(),
            lastMessagePreview = if (isGroup) "Group created" else "Encrypted local chat ready",
            lastMessageTimestamp = System.currentTimeMillis(),
            memberCount = if (isGroup) 1 else 2,
            avatarSeed = id.hashCode(),
        )
        database.conversationDao().upsert(entity)
        return entity
    }

    suspend fun createLocalRoom(title: String, description: String): ConversationEntity {
        val code = generateRoomCode()
        val id = "room_$code"
        val entity = ConversationEntity(
            id = id,
            title = title.trim().ifBlank { "Local Room" },
            isGroup = true,
            transportType = TransportType.LOCAL_ROOM.name,
            roomCode = code,
            groupDescription = description.trim().ifBlank { "Temporary account-free local network room" },
            lastMessagePreview = "Room code $code ready — share QR to join",
            lastMessageTimestamp = System.currentTimeMillis(),
            memberCount = 1,
            isPeerConnected = true,
            avatarSeed = code.hashCode(),
        )
        database.conversationDao().upsert(entity)
        return entity
    }

    suspend fun joinLocalRoomByCode(code: String, title: String, host: String?, port: Int): ConversationEntity {
        val clean = code.trim().uppercase().take(6)
        val existing = database.conversationDao().getByRoomCode(clean)
        if (existing != null) {
            if (!host.isNullOrBlank()) {
                transport.connectToHost(host, port, TransportType.LOCAL_LAN)
            }
            return existing
        }
        val entity = ConversationEntity(
            id = "room_$clean",
            title = title.trim().ifBlank { "Room $clean" },
            isGroup = true,
            transportType = TransportType.LOCAL_ROOM.name,
            roomCode = clean,
            remoteHost = host,
            remotePort = port,
            lastMessagePreview = "Joined local room $clean",
            lastMessageTimestamp = System.currentTimeMillis(),
            isPeerConnected = !host.isNullOrBlank(),
            avatarSeed = clean.hashCode(),
        )
        database.conversationDao().upsert(entity)
        if (!host.isNullOrBlank()) {
            transport.connectToHost(host, port, TransportType.LOCAL_LAN)
        }
        transport.notifyRoomJoined(clean, entity.title)
        return entity
    }

    suspend fun sendMessage(
        conversation: ConversationEntity,
        text: String,
        replyToId: String? = null,
        replyPreview: String? = null,
        type: MessageType = MessageType.TEXT,
    ): MessageEntity {
        val trimmed = text.trim()
        val msg = MessageEntity(
            id = UUID.randomUUID().toString(),
            conversationId = conversation.id,
            senderId = transport.identity.deviceId,
            senderName = getDisplayName(),
            isOutgoing = true,
            content = trimmed,
            type = type.name,
            status = MessageStatus.SENDING.name,
            transport = conversation.transportType,
            timestamp = System.currentTimeMillis(),
            replyToMessageId = replyToId,
            replyPreview = replyPreview?.take(120),
            isEncrypted = true,
        )
        database.messageDao().upsert(msg)
        database.conversationDao().updateLastMessage(conversation.id, trimmed.take(120), msg.timestamp)
        database.conversationDao().updateDraft(conversation.id, "")

        val finalStatus = if (conversation.transportType == TransportType.ONLINE.name) {
            MessageStatus.SENT
        } else {
            transport.sendChatMessage(conversation, msg)
        }
        database.messageDao().updateStatus(msg.id, finalStatus.name)
        return msg.copy(status = finalStatus.name)
    }

    suspend fun toggleReaction(message: MessageEntity, emoji: String) {
        val list = message.reactionsCsv.split(",").filter { it.isNotBlank() }.toMutableList()
        if (list.contains(emoji)) list.remove(emoji) else list.add(emoji)
        database.messageDao().setReactions(message.id, list.joinToString(","))
    }

    suspend fun editMessage(id: String, newText: String) = database.messageDao().editMessage(id, newText.trim())
    suspend fun deleteMessage(id: String) = database.messageDao().softDeleteMessage(id)
    suspend fun togglePinMessage(msg: MessageEntity) = database.messageDao().setPinned(msg.id, !msg.isPinned)
    suspend fun toggleStarMessage(msg: MessageEntity) = database.messageDao().setStarred(msg.id, !msg.isStarred)
    suspend fun clearUnread(convId: String) = database.conversationDao().clearUnread(convId)
    suspend fun setPinned(convId: String, pinned: Boolean) = database.conversationDao().setPinned(convId, pinned)
    suspend fun setMuted(convId: String, muted: Boolean) = database.conversationDao().setMuted(convId, muted)
    suspend fun updateDraft(convId: String, draft: String) = database.conversationDao().updateDraft(convId, draft)
    suspend fun setDisappearing(convId: String, seconds: Int) = database.conversationDao().setDisappearing(convId, seconds)
    suspend fun deleteConversation(convId: String) {
        database.messageDao().deleteForConversation(convId)
        database.conversationDao().deleteById(convId)
    }

    suspend fun forwardMessage(targetConv: ConversationEntity, source: MessageEntity) {
        sendMessage(targetConv, source.content, type = MessageType.TEXT)
    }

    suspend fun retryMessage(conversation: ConversationEntity, message: MessageEntity): MessageStatus {
        val status = transport.sendChatMessage(conversation, message)
        database.messageDao().updateStatus(message.id, status.name)
        return status
    }

    suspend fun flushQueue(): Int = transport.flushAllQueuedMessages()

    suspend fun sendRoomAnnouncement(conversation: ConversationEntity, text: String): MessageStatus =
        transport.sendRoomAnnouncement(conversation, text)

    suspend fun enforceDisappearingMessages(conversation: ConversationEntity) {
        if (conversation.disappearingAfterSec <= 0) return
        val cutoff = System.currentTimeMillis() - conversation.disappearingAfterSec.toLong() * 1000L
        database.messageDao().deleteExpiredForConversation(conversation.id, cutoff)
    }

    suspend fun sendVoiceNote(conversation: ConversationEntity, file: File, durationMs: Long) {
        transport.sendVoiceNoteToPeerOrRoom(conversation, file, durationMs)
    }

    fun sendFile(conversation: ConversationEntity, uri: Uri, name: String, mime: String) {
        transport.sendFileFromUri(conversation, uri, name, mime)
    }

    suspend fun setDeviceBlocked(deviceId: String, blocked: Boolean) =
        database.trustedDeviceDao().setBlocked(deviceId, blocked)

    suspend fun setDeviceAutoReconnect(deviceId: String, enabled: Boolean) =
        database.trustedDeviceDao().setAutoReconnect(deviceId, enabled)

    suspend fun removeTrustedDevice(deviceId: String) =
        database.trustedDeviceDao().deleteById(deviceId)

    suspend fun clearOldMessages(days: Int) {
        val cutoff = System.currentTimeMillis() - days.toLong() * 24L * 60L * 60L * 1000L
        database.messageDao().deleteOlderThan(cutoff)
    }

    suspend fun wipeAllLocalData() {
        database.messageDao().deleteAll()
        database.conversationDao().deleteAll()
        database.callHistoryDao().deleteAll()
        database.quickShareDao().deleteAll()
        database.trustedDeviceDao().deleteAll()
    }

    suspend fun logCall(peerId: String, peerName: String, isVideo: Boolean, transportType: TransportType, durationSec: Int = 0) {
        database.callHistoryDao().insert(
            CallHistoryEntity(
                id = UUID.randomUUID().toString(),
                peerId = peerId,
                peerName = peerName,
                isVideo = isVideo,
                isOutgoing = true,
                transport = transportType.name,
                startedAt = System.currentTimeMillis(),
                durationSec = durationSec,
            )
        )
    }

    companion object {
        private val ROOM_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789".toCharArray()

        fun generateRoomCode(): String {
            val rnd = java.security.SecureRandom()
            return buildString(6) {
                repeat(6) { append(ROOM_ALPHABET[rnd.nextInt(ROOM_ALPHABET.size)]) }
            }
        }
    }
}
