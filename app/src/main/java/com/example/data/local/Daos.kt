package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ConversationDao {
    @Query("SELECT * FROM conversations ORDER BY isPinned DESC, lastMessageTimestamp DESC")
    fun observeAll(): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM conversations WHERE id = :id LIMIT 1")
    fun observeById(id: String): Flow<ConversationEntity?>

    @Query("SELECT * FROM conversations WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ConversationEntity?

    @Query("SELECT * FROM conversations WHERE remotePeerId = :peerId LIMIT 1")
    suspend fun getByRemotePeerId(peerId: String): ConversationEntity?

    @Query("SELECT * FROM conversations WHERE roomCode = :code LIMIT 1")
    suspend fun getByRoomCode(code: String): ConversationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(conversation: ConversationEntity)

    @Query("UPDATE conversations SET unreadCount = 0 WHERE id = :id")
    suspend fun clearUnread(id: String)

    @Query("UPDATE conversations SET isPinned = :pinned WHERE id = :id")
    suspend fun setPinned(id: String, pinned: Boolean)

    @Query("UPDATE conversations SET isMuted = :muted WHERE id = :id")
    suspend fun setMuted(id: String, muted: Boolean)

    @Query("UPDATE conversations SET draftText = :draft WHERE id = :id")
    suspend fun updateDraft(id: String, draft: String)

    @Query("UPDATE conversations SET disappearingAfterSec = :seconds WHERE id = :id")
    suspend fun setDisappearing(id: String, seconds: Int)

    @Query("UPDATE conversations SET lastMessagePreview = :preview, lastMessageTimestamp = :ts WHERE id = :id")
    suspend fun updateLastMessage(id: String, preview: String, ts: Long)

    @Query("UPDATE conversations SET lastMessagePreview = :preview, lastMessageTimestamp = :ts, unreadCount = unreadCount + 1 WHERE id = :id")
    suspend fun updateLastMessageAndIncrementUnread(id: String, preview: String, ts: Long)

    @Query("UPDATE conversations SET isPeerConnected = :connected, remoteHost = COALESCE(:host, remoteHost), remotePort = :port WHERE remotePeerId = :peerId")
    suspend fun updatePeerConnection(peerId: String, connected: Boolean, host: String?, port: Int)

    @Query("UPDATE conversations SET memberCount = :count WHERE id = :id")
    suspend fun updateMemberCount(id: String, count: Int)

    @Query("DELETE FROM conversations WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM conversations")
    suspend fun deleteAll()
}

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY timestamp ASC")
    fun observeForConversation(conversationId: String): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId AND content LIKE '%' || :query || '%' ORDER BY timestamp DESC")
    suspend fun searchInConversation(conversationId: String, query: String): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE status = 'QUEUED' AND isOutgoing = 1 ORDER BY timestamp ASC")
    suspend fun getQueuedMessages(): List<MessageEntity>

    @Query("SELECT COUNT(*) FROM messages WHERE status = 'QUEUED' AND isOutgoing = 1")
    fun observeQueuedCount(): Flow<Int>

    @Query("SELECT * FROM messages WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): MessageEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(message: MessageEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(message: MessageEntity)

    @Query("UPDATE messages SET status = :status WHERE id = :id")
    suspend fun updateStatus(id: String, status: String)

    @Query("UPDATE messages SET content = :content, isEdited = 1 WHERE id = :id")
    suspend fun editMessage(id: String, content: String)

    @Query("UPDATE messages SET content = 'This message was deleted', isDeleted = 1, attachmentUri = NULL WHERE id = :id")
    suspend fun softDeleteMessage(id: String)

    @Query("UPDATE messages SET isPinned = :pinned WHERE id = :id")
    suspend fun setPinned(id: String, pinned: Boolean)

    @Query("UPDATE messages SET isStarred = :starred WHERE id = :id")
    suspend fun setStarred(id: String, starred: Boolean)

    @Query("UPDATE messages SET reactionsCsv = :reactionsCsv WHERE id = :id")
    suspend fun setReactions(id: String, reactionsCsv: String)

    @Query("DELETE FROM messages WHERE conversationId = :conversationId")
    suspend fun deleteForConversation(conversationId: String)

    @Query("DELETE FROM messages WHERE timestamp < :cutoffMs")
    suspend fun deleteOlderThan(cutoffMs: Long)

    @Query("DELETE FROM messages")
    suspend fun deleteAll()

    @Query("SELECT * FROM messages WHERE isStarred = 1 AND isDeleted = 0 ORDER BY timestamp DESC")
    fun observeStarred(): Flow<List<MessageEntity>>

    @Query("DELETE FROM messages WHERE conversationId = :conversationId AND timestamp < :cutoffMs AND isPinned = 0")
    suspend fun deleteExpiredForConversation(conversationId: String, cutoffMs: Long)

    @Query("SELECT COUNT(*) FROM messages")
    fun observeTotalCount(): Flow<Int>
}

@Dao
interface CallHistoryDao {
    @Query("SELECT * FROM call_history ORDER BY startedAt DESC LIMIT 100")
    fun observeAll(): Flow<List<CallHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(call: CallHistoryEntity)

    @Query("DELETE FROM call_history")
    suspend fun deleteAll()
}

@Dao
interface TrustedDeviceDao {
    @Query("SELECT * FROM trusted_devices ORDER BY lastSeenAt DESC")
    fun observeAll(): Flow<List<TrustedDeviceEntity>>

    @Query("SELECT * FROM trusted_devices WHERE isTrusted = 1 AND isBlocked = 0 AND isAutoReconnect = 1 AND lastKnownIp IS NOT NULL")
    suspend fun getAutoReconnectDevices(): List<TrustedDeviceEntity>

    @Query("SELECT * FROM trusted_devices WHERE deviceId = :deviceId LIMIT 1")
    suspend fun getById(deviceId: String): TrustedDeviceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(device: TrustedDeviceEntity)

    @Query("UPDATE trusted_devices SET isBlocked = :blocked WHERE deviceId = :deviceId")
    suspend fun setBlocked(deviceId: String, blocked: Boolean)

    @Query("UPDATE trusted_devices SET isAutoReconnect = :enabled WHERE deviceId = :deviceId")
    suspend fun setAutoReconnect(deviceId: String, enabled: Boolean)

    @Query("DELETE FROM trusted_devices WHERE deviceId = :deviceId")
    suspend fun deleteById(deviceId: String)

    @Query("DELETE FROM trusted_devices")
    suspend fun deleteAll()
}

@Dao
interface QuickShareDao {
    @Query("SELECT * FROM quick_share_history ORDER BY timestamp DESC LIMIT 100")
    fun observeAll(): Flow<List<QuickShareHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: QuickShareHistoryEntity)

    @Query("UPDATE quick_share_history SET status = :status WHERE id = :id")
    suspend fun updateStatus(id: String, status: String)

    @Query("DELETE FROM quick_share_history")
    suspend fun deleteAll()
}
