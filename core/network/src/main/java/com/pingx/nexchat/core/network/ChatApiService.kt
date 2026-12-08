package com.pingx.nexchat.core.network

import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

data class UserDto(
    val id: String,
    val name: String,
    val phoneNumber: String,
    val profileImage: String? = null,
    val about: String? = null,
    val isOnline: Boolean = false,
    val lastSeen: Long = 0L
)

data class CreateConversationRequest(
    val receiverId: String
)

data class CreateGroupRequest(
    val name: String,
    val participantIds: List<String>
)

data class UpdateGroupRequest(
    val name: String? = null,
    val addParticipantIds: List<String>? = null,
    val removeParticipantId: String? = null,
    val leaveGroup: Boolean? = null
)

data class ConversationResponse(
    val id: String,
    val isGroup: Boolean,
    val name: String?,
    val otherUserId: String? = null,
    val otherUserName: String? = null,
    val otherUserPhone: String? = null,
    val otherUserAvatar: String? = null,
    val isOnline: Boolean = false,
    val lastMessageText: String? = null,
    val lastMessageTime: Long = 0L,
    val lastMessageSenderId: String? = null,
    val lastMessageSenderName: String? = null,
    val lastMessageStatus: String? = null,
    val participantIds: List<String> = emptyList(),
    val participants: List<UserDto> = emptyList(),
    val adminIds: List<String> = emptyList(),
    val lastMessageId: String? = null,
    val updatedAt: Long = 0L
)

data class ReactionDto(
    val userId: String,
    val emoji: String
)

data class MessageResponse(
    val id: String,
    val conversationId: String,
    val senderId: String,
    val senderName: String? = null,
    val content: String,
    val messageType: String = "TEXT",
    val mediaUrl: String? = null,
    val status: String = "SENT",
    val createdAt: Long = 0L,
    val tempId: String? = null,
    val replyToId: String? = null,
    val replyToContent: String? = null,
    val replyToSenderName: String? = null,
    val replyToSenderId: String? = null,
    val isEdited: Boolean = false,
    val isDeleted: Boolean = false,
    val isForwarded: Boolean = false,
    val reactions: List<ReactionDto> = emptyList()
)

data class SendMessageRequest(
    val conversationId: String,
    val content: String,
    val messageType: String = "TEXT",
    val tempId: String? = null,
    val replyToId: String? = null,
    val replyToContent: String? = null,
    val replyToSenderName: String? = null,
    val replyToSenderId: String? = null,
    val isForwarded: Boolean = false
)

interface ChatApiService {

    @GET("users")
    suspend fun getUsers(
        @Query("q") query: String? = null
    ): Response<List<UserDto>>

    @GET("conversations")
    suspend fun getConversations(): Response<List<ConversationResponse>>

    @POST("conversations")
    suspend fun createConversation(
        @Body request: CreateConversationRequest
    ): Response<ConversationResponse>

    @POST("conversations/group")
    suspend fun createGroup(
        @Body request: CreateGroupRequest
    ): Response<ConversationResponse>

    @PATCH("conversations/{id}/group")
    suspend fun updateGroup(
        @Path("id") conversationId: String,
        @Body request: UpdateGroupRequest
    ): Response<ConversationResponse>

    @DELETE("conversations/{id}")
    suspend fun deleteConversation(
        @Path("id") conversationId: String
    ): Response<Unit>

    @GET("conversations/{id}/messages")
    suspend fun getMessages(
        @Path("id") conversationId: String
    ): Response<List<MessageResponse>>

    @POST("messages")
    suspend fun sendMessage(
        @Body request: SendMessageRequest
    ): Response<MessageResponse>
}
