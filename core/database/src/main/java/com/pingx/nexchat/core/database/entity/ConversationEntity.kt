package com.pingx.nexchat.core.database.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "conversations")
data class ConversationEntity(
    @PrimaryKey
    val id: String,
    val isGroup: Boolean = false,
    val name: String? = null,
    val otherUserId: String = "",
    val otherUserName: String = "",
    val otherUserPhone: String = "",
    val otherUserAvatar: String = "",
    val isOnline: Boolean = false,
    val lastMessageText: String = "",
    val lastMessageTime: Long = 0L,
    val lastMessageSenderId: String? = null,
    val lastMessageStatus: String? = null,
    val unreadCount: Int = 0,
    val participantIds: String = "",
    val participantsJson: String = "[]",
    val adminIds: String = "",
    val lastMessageSenderName: String? = null,
    val lastMessageId: String? = null,
    val updatedAt: Long = 0L
)
