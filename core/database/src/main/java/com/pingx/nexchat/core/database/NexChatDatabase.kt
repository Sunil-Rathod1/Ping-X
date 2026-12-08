package com.pingx.nexchat.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import com.pingx.nexchat.core.database.dao.ConversationDao
import com.pingx.nexchat.core.database.dao.MessageDao
import com.pingx.nexchat.core.database.entity.ConversationEntity
import com.pingx.nexchat.core.database.entity.MessageEntity

@Database(
    entities = [ConversationEntity::class, MessageEntity::class],
    version = 6,
    exportSchema = false
)
abstract class NexChatDatabase : RoomDatabase() {
    abstract fun conversationDao(): ConversationDao
    abstract fun messageDao(): MessageDao
}
