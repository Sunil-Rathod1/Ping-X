package com.pingx.nexchat.core.database.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "messages")
data class MessageEntity(
    @PrimaryKey
    val id: String,
    val conversationId: String,
    val senderId: String,
    val senderName: String? = null,
    val content: String,
    val messageType: String,
    val mediaUrl: String?,
    val status: String,
    val createdAt: Long,
    val isPendingSync: Boolean = false,
    val tempId: String? = null,
    val replyToId: String? = null,
    val replyToContent: String? = null,
    val replyToSenderName: String? = null,
    val replyToSenderId: String? = null,
    val isEdited: Boolean = false,
    val isDeleted: Boolean = false,
    val isForwarded: Boolean = false,
    val reactionsJson: String = "[]"
)
