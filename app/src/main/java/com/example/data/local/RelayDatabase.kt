package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ConversationEntity::class,
        MessageEntity::class,
        CallHistoryEntity::class,
        TrustedDeviceEntity::class,
        QuickShareHistoryEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class RelayDatabase : RoomDatabase() {
    abstract fun conversationDao(): ConversationDao
    abstract fun messageDao(): MessageDao
    abstract fun callHistoryDao(): CallHistoryDao
    abstract fun trustedDeviceDao(): TrustedDeviceDao
    abstract fun quickShareDao(): QuickShareDao

    companion object {
        @Volatile
        private var instance: RelayDatabase? = null

        fun getInstance(context: Context): RelayDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    RelayDatabase::class.java,
                    "relay_local.db",
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
