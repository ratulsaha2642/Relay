package com.example

import androidx.room.Room
import com.example.data.local.ConversationEntity
import com.example.data.local.MessageEntity
import com.example.data.local.MessageStatus
import com.example.data.local.RelayDatabase
import com.example.data.local.TrustedDeviceEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class RelayDatabaseRobolectricTest {

    private lateinit var db: RelayDatabase

    @Before
    fun setUp() {
        val context = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(context, RelayDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun conversationPinUnreadAndMemberCountWork() = runBlocking {
        val conv1 = ConversationEntity(id = "c1", title = "Alpha", lastMessageTimestamp = 100L)
        val conv2 = ConversationEntity(id = "c2", title = "Beta", lastMessageTimestamp = 200L)
        db.conversationDao().upsert(conv1)
        db.conversationDao().upsert(conv2)

        db.conversationDao().setPinned("c1", true)
        db.conversationDao().updateLastMessageAndIncrementUnread("c1", "Hi!", 150L)
        db.conversationDao().updateMemberCount("c2", 5)

        val list = db.conversationDao().observeAll().first()
        assertEquals("c1", list.first().id)
        assertEquals(1, list.first().unreadCount)
        assertEquals(5, list.last().memberCount)

        db.conversationDao().clearUnread("c1")
        assertEquals(0, db.conversationDao().getById("c1")?.unreadCount)
    }

    @Test
    fun messageInsertIgnoreDeduplicatesAndTracksQueueAndStars() = runBlocking {
        val m1 = MessageEntity(
            id = "m1",
            conversationId = "c1",
            senderId = "me",
            senderName = "Me",
            isOutgoing = true,
            content = "Queued offline ping",
            status = MessageStatus.QUEUED.name,
            timestamp = 1000L,
        )
        val firstInsert = db.messageDao().insertIgnore(m1)
        val dupInsert = db.messageDao().insertIgnore(m1)
        assertTrue(firstInsert > 0L)
        assertEquals(-1L, dupInsert)

        assertEquals(1, db.messageDao().getQueuedMessages().size)
        assertEquals(1, db.messageDao().observeQueuedCount().first())

        db.messageDao().setStarred("m1", true)
        val starred = db.messageDao().observeStarred().first()
        assertEquals(1, starred.size)
        assertEquals("m1", starred.first().id)

        db.messageDao().softDeleteMessage("m1")
        assertTrue(db.messageDao().observeStarred().first().isEmpty())
    }

    @Test
    fun disappearingMessagesKeepPinnedAndDeleteExpired() = runBlocking {
        val oldUnpinned = MessageEntity(
            id = "old_1",
            conversationId = "room_1",
            senderId = "p1",
            senderName = "Peer",
            isOutgoing = false,
            content = "Old message",
            timestamp = 100L,
            isPinned = false,
        )
        val oldPinned = MessageEntity(
            id = "old_pin",
            conversationId = "room_1",
            senderId = "p1",
            senderName = "Peer",
            isOutgoing = false,
            content = "Important pinned note",
            timestamp = 100L,
            isPinned = true,
        )
        val fresh = MessageEntity(
            id = "fresh_1",
            conversationId = "room_1",
            senderId = "p1",
            senderName = "Peer",
            isOutgoing = false,
            content = "New message",
            timestamp = 10_000L,
        )
        db.messageDao().upsert(oldUnpinned)
        db.messageDao().upsert(oldPinned)
        db.messageDao().upsert(fresh)

        db.messageDao().deleteExpiredForConversation("room_1", cutoffMs = 5_000L)

        assertNull(db.messageDao().getById("old_1"))
        assertNotNull(db.messageDao().getById("old_pin"))
        assertNotNull(db.messageDao().getById("fresh_1"))
    }

    @Test
    fun trustedDevicesAutoReconnectFiltersBlockedAndNoIp() = runBlocking {
        db.trustedDeviceDao().upsert(
            TrustedDeviceEntity(deviceId = "d_ok", displayName = "OK Peer", lastKnownIp = "192.168.1.5", isTrusted = true, isBlocked = false, isAutoReconnect = true)
        )
        db.trustedDeviceDao().upsert(
            TrustedDeviceEntity(deviceId = "d_blocked", displayName = "Blocked", lastKnownIp = "192.168.1.6", isTrusted = true, isBlocked = true, isAutoReconnect = true)
        )
        db.trustedDeviceDao().upsert(
            TrustedDeviceEntity(deviceId = "d_noip", displayName = "No IP", lastKnownIp = null, isTrusted = true, isBlocked = false, isAutoReconnect = true)
        )
        db.trustedDeviceDao().upsert(
            TrustedDeviceEntity(deviceId = "d_manual", displayName = "Manual", lastKnownIp = "192.168.1.8", isTrusted = true, isBlocked = false, isAutoReconnect = false)
        )

        val autoList = db.trustedDeviceDao().getAutoReconnectDevices()
        assertEquals(1, autoList.size)
        assertEquals("d_ok", autoList.first().deviceId)
    }
}
