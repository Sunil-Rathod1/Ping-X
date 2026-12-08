package com.pingx.nexchat.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.pingx.nexchat.core.database.entity.ConversationEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ConversationDao {
    @Query("SELECT * FROM conversations ORDER BY updatedAt DESC")
    fun getAllConversations(): Flow<List<ConversationEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertConversations(conversations: List<ConversationEntity>)

    @Query("SELECT * FROM conversations WHERE id = :id")
    suspend fun getConversationById(id: String): ConversationEntity?

    @Query("SELECT * FROM conversations WHERE id = :id")
    fun observeConversationById(id: String): Flow<ConversationEntity?>

    @Query("UPDATE conversations SET unreadCount = 0 WHERE id = :id")
    suspend fun clearUnreadCount(id: String)

    @Query("UPDATE conversations SET lastMessageStatus = :status WHERE id = :conversationId AND (lastMessageStatus IS NULL OR lastMessageStatus != 'READ')")
    suspend fun updateLastMessageStatus(conversationId: String, status: String)

    @Query("UPDATE conversations SET lastMessageStatus = 'READ' WHERE id = :conversationId AND lastMessageSenderId = :currentUserId")
    suspend fun markLastMessageAsRead(conversationId: String, currentUserId: String)

    @Query("UPDATE conversations SET isOnline = :isOnline WHERE otherUserId = :userId")
    suspend fun updateUserOnlineStatus(userId: String, isOnline: Boolean)

    @Query("DELETE FROM conversations WHERE id = :id")
    suspend fun deleteConversationById(id: String)

    @Query("DELETE FROM conversations WHERE id NOT IN (:ids)")
    suspend fun deleteConversationsNotIn(ids: List<String>)

    @Query("DELETE FROM conversations")
    suspend fun clearAll()
}
