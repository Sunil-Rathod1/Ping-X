package com.pingx.nexchat.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.pingx.nexchat.core.database.entity.MessageEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY createdAt ASC")
    fun getMessagesForConversation(conversationId: String): Flow<List<MessageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: MessageEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessages(messages: List<MessageEntity>)

    @Query("SELECT * FROM messages WHERE id = :id LIMIT 1")
    suspend fun getMessageById(id: String): MessageEntity?

    @Query("SELECT * FROM messages WHERE isPendingSync = 1 ORDER BY createdAt ASC")
    suspend fun getPendingMessages(): List<MessageEntity>

    @Query("DELETE FROM messages WHERE id = :id")
    suspend fun deleteMessageById(id: String)

    @Query("DELETE FROM messages WHERE conversationId = :conversationId AND content = :content AND isPendingSync = 1")
    suspend fun deletePendingMessage(conversationId: String, content: String)

    @Query("UPDATE messages SET status = :status WHERE id = :messageId AND status != 'READ'")
    suspend fun updateMessageStatus(messageId: String, status: String)

    @Query("UPDATE messages SET status = 'READ' WHERE conversationId = :conversationId AND senderId != :currentUserId")
    suspend fun markIncomingMessagesAsRead(conversationId: String, currentUserId: String)

    @Query("UPDATE messages SET status = 'READ' WHERE conversationId = :conversationId AND senderId = :currentUserId")
    suspend fun markOutgoingMessagesAsRead(conversationId: String, currentUserId: String)

    @Query("UPDATE messages SET content = :newContent, isEdited = 1 WHERE id = :messageId AND isDeleted = 0")
    suspend fun updateMessageEdited(messageId: String, newContent: String)

    @Query("UPDATE messages SET isDeleted = 1, content = 'This message was deleted', mediaUrl = NULL, reactionsJson = '[]' WHERE id = :messageId")
    suspend fun markMessageDeletedForEveryone(messageId: String)

    @Query("UPDATE messages SET reactionsJson = :reactionsJson WHERE id = :messageId AND isDeleted = 0")
    suspend fun updateMessageReactions(messageId: String, reactionsJson: String)

    @Query("DELETE FROM messages WHERE conversationId = :conversationId")
    suspend fun deleteMessagesByConversationId(conversationId: String)

    @Query("DELETE FROM messages")
    suspend fun clearAll()
}
