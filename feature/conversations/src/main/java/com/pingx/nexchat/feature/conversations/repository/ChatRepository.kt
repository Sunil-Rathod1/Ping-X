package com.pingx.nexchat.feature.conversations.repository

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.pingx.nexchat.core.database.dao.ConversationDao
import com.pingx.nexchat.core.database.dao.MessageDao
import com.pingx.nexchat.core.database.entity.ConversationEntity
import com.pingx.nexchat.core.database.entity.MessageEntity
import com.pingx.nexchat.core.network.ChatApiService
import com.pingx.nexchat.core.network.ConversationResponse
import com.pingx.nexchat.core.network.CreateConversationRequest
import com.pingx.nexchat.core.network.CreateGroupRequest
import com.pingx.nexchat.core.network.MessageResponse
import com.pingx.nexchat.core.network.ReactionDto
import com.pingx.nexchat.core.network.SendMessageRequest
import com.pingx.nexchat.core.network.SocketManager
import com.pingx.nexchat.core.network.UpdateGroupRequest
import com.pingx.nexchat.core.network.UserDto
import com.pingx.nexchat.feature.authentication.data.TokenManager
import com.pingx.nexchat.feature.conversations.NotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Collections
import javax.inject.Inject
import javax.inject.Singleton

data class InAppNotification(
    val conversationId: String,
    val senderName: String,
    val messageText: String,
    val timestamp: Long = System.currentTimeMillis()
)

interface ChatRepository {
    fun getConversations(): Flow<List<ConversationEntity>>
    fun observeConversation(conversationId: String): Flow<ConversationEntity?>
    fun getMessages(conversationId: String): Flow<List<MessageEntity>>
    suspend fun refreshConversations()
    suspend fun refreshMessages(conversationId: String)
    suspend fun sendMessage(
        conversationId: String,
        content: String,
        replyToId: String? = null,
        replyToContent: String? = null,
        replyToSenderName: String? = null,
        replyToSenderId: String? = null,
        isForwarded: Boolean = false
    )
    suspend fun reactToMessage(messageId: String, conversationId: String, emoji: String)
    suspend fun editMessage(messageId: String, conversationId: String, newContent: String)
    suspend fun deleteMessage(messageId: String, conversationId: String, deleteForEveryone: Boolean)
    suspend fun getUsers(query: String? = null): Result<List<UserDto>>
    suspend fun startConversation(receiverId: String): Result<ConversationEntity>
    suspend fun createGroup(name: String, participantIds: List<String>): Result<ConversationEntity>
    suspend fun renameGroup(conversationId: String, newName: String): Result<ConversationEntity>
    suspend fun addGroupMembers(conversationId: String, participantIds: List<String>): Result<ConversationEntity>
    suspend fun removeGroupMember(conversationId: String, participantId: String): Result<ConversationEntity>
    suspend fun leaveGroup(conversationId: String): Result<Unit>
    suspend fun deleteConversation(conversationId: String): Result<Unit>
    fun joinConversation(conversationId: String)
    fun leaveConversation(conversationId: String)
    fun sendTyping(conversationId: String, isTyping: Boolean)
    val typingState: StateFlow<Map<String, String>>
    val inAppNotifications: SharedFlow<InAppNotification>
    fun getCurrentUserId(): String
    fun connectSocket()
    suspend fun clearLocalDataAndDisconnect()
}

@Singleton
class ChatRepositoryImpl @Inject constructor(
    private val conversationDao: ConversationDao,
    private val messageDao: MessageDao,
    private val chatApiService: ChatApiService,
    private val socketManager: SocketManager,
    private val tokenManager: TokenManager,
    private val notificationHelper: NotificationHelper
) : ChatRepository {

    private val gson = Gson()
    private val repositoryScope = CoroutineScope(Dispatchers.IO)
    private val dbMutex = Mutex()
    private val refreshMutex = Mutex()

    @Volatile
    private var lastConversationsRefreshAt: Long = 0L

    @Volatile
    private var activeConversationId: String? = null

    private val processedMessageIds = Collections.synchronizedSet(LinkedHashSet<String>())
    private val pendingMessageStatus = Collections.synchronizedMap(HashMap<String, String>())
    private val deletingConversationIds = Collections.synchronizedSet(HashSet<String>())

    private val _typingState = MutableStateFlow<Map<String, String>>(emptyMap())
    override val typingState: StateFlow<Map<String, String>> = _typingState.asStateFlow()

    private val _inAppNotifications = MutableSharedFlow<InAppNotification>(extraBufferCapacity = 16)
    override val inAppNotifications: SharedFlow<InAppNotification> = _inAppNotifications.asSharedFlow()

    init {
        socketManager.onConnected {
            repositoryScope.launch {
                flushPendingMessages()
                refreshConversations()
                activeConversationId?.let { convId ->
                    socketManager.sendMarkRead(convId)
                    refreshMessages(convId)
                }
            }
        }

        socketManager.onNewMessage { jsonString ->
            try {
                val messageResponse = gson.fromJson(jsonString, MessageResponse::class.java)
                if (messageResponse != null && messageResponse.id.isNotBlank()) {
                    repositoryScope.launch {
                        handleConfirmedMessage(messageResponse, fromSocketBroadcast = true)
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }

        socketManager.onMessageStatusUpdate { messageId, convId, status ->
            repositoryScope.launch {
                dbMutex.withLock {
                    val existing = messageDao.getMessageById(messageId)
                    if (existing == null) {
                        if (pendingMessageStatus[messageId] != "READ") {
                            pendingMessageStatus[messageId] = status
                        }
                    } else if (existing.status != "READ") {
                        messageDao.updateMessageStatus(messageId, status)
                    }
                    conversationDao.updateLastMessageStatus(convId, status)
                }
            }
        }

        socketManager.onMessagesRead { convId, readBy ->
            val currentId = getCurrentUserId()
            if (readBy != currentId) {
                repositoryScope.launch {
                    dbMutex.withLock {
                        messageDao.markOutgoingMessagesAsRead(convId, currentId)
                        conversationDao.markLastMessageAsRead(convId, currentId)
                    }
                }
            }
        }

        socketManager.onMessageReactionUpdate { messageId, _, reactionsJson ->
            repositoryScope.launch {
                dbMutex.withLock {
                    messageDao.updateMessageReactions(messageId, reactionsJson)
                }
            }
        }

        socketManager.onMessageEdited { messageId, convId, newContent ->
            repositoryScope.launch {
                dbMutex.withLock {
                    messageDao.updateMessageEdited(messageId, newContent)
                    val conv = conversationDao.getConversationById(convId)
                    if (conv != null && conv.lastMessageId == messageId) {
                        conversationDao.insertConversations(listOf(conv.copy(lastMessageText = newContent)))
                    }
                }
            }
        }

        socketManager.onMessageDeleted { messageId, convId ->
            repositoryScope.launch {
                dbMutex.withLock {
                    messageDao.markMessageDeletedForEveryone(messageId)
                    val conv = conversationDao.getConversationById(convId)
                    if (conv != null && conv.lastMessageId == messageId) {
                        conversationDao.insertConversations(listOf(conv.copy(lastMessageText = "This message was deleted")))
                    }
                }
            }
        }

        socketManager.onConversationDeleted { convId ->
            repositoryScope.launch {
                clearLocalConversation(convId)
            }
        }

        socketManager.onGroupUpdated { convJson ->
            try {
                val dto = gson.fromJson(convJson, ConversationResponse::class.java)
                if (dto != null && dto.id.isNotBlank()) {
                    repositoryScope.launch {
                        dbMutex.withLock {
                            val existing = conversationDao.getConversationById(dto.id)
                            conversationDao.insertConversations(listOf(dto.toEntity(existing)))
                        }
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }

        socketManager.onTyping { convId, userId, userName, isTyping ->
            val currentUserId = getCurrentUserId()
            if (userId != currentUserId) {
                val updated = _typingState.value.toMutableMap()
                if (isTyping) {
                    updated[convId] = userName?.takeIf { it.isNotBlank() } ?: "Someone"
                } else {
                    updated.remove(convId)
                }
                _typingState.value = updated
            }
        }

        socketManager.onUserStatusChange { userId, isOnline ->
            repositoryScope.launch {
                dbMutex.withLock {
                    conversationDao.updateUserOnlineStatus(userId, isOnline)
                }
            }
        }

        connectSocket()
    }

    private suspend fun handleConfirmedMessage(
        messageResponse: MessageResponse,
        fromSocketBroadcast: Boolean
    ) {
        if (messageResponse.id.isBlank()) return

        var shouldEmitDeliveryOrRead = false
        var isIncoming = false
        var isChatOpen = false

        dbMutex.withLock {
            if (processedMessageIds.contains(messageResponse.id)) {
                return
            }
            val existingMessage = messageDao.getMessageById(messageResponse.id)
            if (existingMessage != null) {
                processedMessageIds.add(messageResponse.id)
                return
            }

            val currentUserId = getCurrentUserId()

            val confirmedTempId = messageResponse.tempId
            if (confirmedTempId != null && confirmedTempId.isNotBlank()) {
                messageDao.deleteMessageById(confirmedTempId)
            } else if (messageResponse.senderId == currentUserId) {
                messageDao.deletePendingMessage(
                    conversationId = messageResponse.conversationId,
                    content = messageResponse.content
                )
            }

            isIncoming = messageResponse.senderId != currentUserId
            isChatOpen = activeConversationId == messageResponse.conversationId

            val cachedStatus = pendingMessageStatus.remove(messageResponse.id)
            val finalStatus = when {
                isIncoming && isChatOpen -> "READ"
                cachedStatus == "READ" || messageResponse.status == "READ" -> "READ"
                cachedStatus == "DELIVERED" || messageResponse.status == "DELIVERED" -> "DELIVERED"
                else -> messageResponse.status.ifBlank { "SENT" }
            }

            val reactionsJson = gson.toJson(messageResponse.reactions)

            val entity = MessageEntity(
                id = messageResponse.id,
                conversationId = messageResponse.conversationId,
                senderId = messageResponse.senderId,
                senderName = messageResponse.senderName,
                content = messageResponse.content,
                messageType = messageResponse.messageType,
                mediaUrl = messageResponse.mediaUrl,
                status = finalStatus,
                createdAt = messageResponse.createdAt,
                isPendingSync = false,
                tempId = messageResponse.tempId,
                replyToId = messageResponse.replyToId,
                replyToContent = messageResponse.replyToContent,
                replyToSenderName = messageResponse.replyToSenderName,
                replyToSenderId = messageResponse.replyToSenderId,
                isEdited = messageResponse.isEdited,
                isDeleted = messageResponse.isDeleted,
                isForwarded = messageResponse.isForwarded,
                reactionsJson = reactionsJson
            )
            messageDao.insertMessage(entity)
            processedMessageIds.add(messageResponse.id)

            if (isIncoming && _typingState.value.containsKey(messageResponse.conversationId)) {
                val updatedTyping = _typingState.value.toMutableMap()
                updatedTyping.remove(messageResponse.conversationId)
                _typingState.value = updatedTyping
            }

            if (processedMessageIds.size > 500) {
                val it = processedMessageIds.iterator()
                if (it.hasNext()) {
                    it.next()
                    it.remove()
                }
            }

            val conv = conversationDao.getConversationById(messageResponse.conversationId)
            if (conv != null) {
                val newUnreadCount = if (isIncoming && !isChatOpen) conv.unreadCount + 1 else 0
                conversationDao.insertConversations(
                    listOf(
                        conv.copy(
                            lastMessageText = if (messageResponse.isDeleted) "This message was deleted" else messageResponse.content,
                            lastMessageTime = messageResponse.createdAt,
                            lastMessageSenderId = messageResponse.senderId,
                            lastMessageSenderName = messageResponse.senderName ?: conv.lastMessageSenderName,
                            lastMessageStatus = finalStatus,
                            lastMessageId = messageResponse.id,
                            unreadCount = newUnreadCount,
                            updatedAt = messageResponse.createdAt
                        )
                    )
                )
            }

            shouldEmitDeliveryOrRead = isIncoming && fromSocketBroadcast
        }

        var conv = conversationDao.getConversationById(messageResponse.conversationId)
        if (conv == null) {
            refreshConversations()
            conv = conversationDao.getConversationById(messageResponse.conversationId)
        }

        if (shouldEmitDeliveryOrRead) {
            if (isChatOpen) {
                socketManager.sendMarkRead(messageResponse.conversationId)
            } else {
                socketManager.sendDeliveredReceipt(
                    messageId = messageResponse.id,
                    conversationId = messageResponse.conversationId,
                    senderId = messageResponse.senderId
                )
                val senderDisplay = messageResponse.senderName?.takeIf { it.isNotBlank() }
                    ?: conv?.otherUserName?.takeIf { it.isNotBlank() }
                    ?: "Ping-X Message"
                val notificationTitle = if (conv?.isGroup == true) {
                    val groupTitle = conv.name?.takeIf { it.isNotBlank() } ?: "Group Chat"
                    "$senderDisplay in $groupTitle"
                } else {
                    senderDisplay
                }
                _inAppNotifications.tryEmit(
                    InAppNotification(
                        conversationId = messageResponse.conversationId,
                        senderName = notificationTitle,
                        messageText = messageResponse.content
                    )
                )
                notificationHelper.showMessageNotification(
                    conversationId = messageResponse.conversationId,
                    senderName = notificationTitle,
                    messageText = messageResponse.content
                )
            }
        }
    }

    private suspend fun flushPendingMessages() {
        val pendingList = dbMutex.withLock { messageDao.getPendingMessages() }
        for (pending in pendingList) {
            sendViaRestFallback(
                conversationId = pending.conversationId,
                content = pending.content,
                tempId = pending.id,
                replyToId = pending.replyToId,
                replyToContent = pending.replyToContent,
                replyToSenderName = pending.replyToSenderName,
                replyToSenderId = pending.replyToSenderId,
                isForwarded = pending.isForwarded
            )
        }
    }

    private suspend fun sendViaRestFallback(
        conversationId: String,
        content: String,
        tempId: String,
        replyToId: String? = null,
        replyToContent: String? = null,
        replyToSenderName: String? = null,
        replyToSenderId: String? = null,
        isForwarded: Boolean = false
    ) {
        try {
            val response = chatApiService.sendMessage(
                SendMessageRequest(
                    conversationId = conversationId,
                    content = content,
                    tempId = tempId,
                    replyToId = replyToId,
                    replyToContent = replyToContent,
                    replyToSenderName = replyToSenderName,
                    replyToSenderId = replyToSenderId,
                    isForwarded = isForwarded
                )
            )
            if (response.isSuccessful) {
                val body = response.body()
                if (body != null) {
                    handleConfirmedMessage(body.copy(tempId = body.tempId ?: tempId), fromSocketBroadcast = false)
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    override fun connectSocket() {
        val token = tokenManager.getToken()
        if (!token.isNullOrBlank()) {
            socketManager.connect(token)
        }
    }

    override suspend fun clearLocalDataAndDisconnect() {
        activeConversationId = null
        processedMessageIds.clear()
        pendingMessageStatus.clear()
        lastConversationsRefreshAt = 0L
        _typingState.value = emptyMap()
        socketManager.disconnect()
        dbMutex.withLock {
            messageDao.clearAll()
            conversationDao.clearAll()
        }
    }

    override fun getCurrentUserId(): String {
        return tokenManager.getUserId() ?: ""
    }

    override fun getConversations(): Flow<List<ConversationEntity>> {
        connectSocket()
        return conversationDao.getAllConversations()
    }

    override fun observeConversation(conversationId: String): Flow<ConversationEntity?> {
        return conversationDao.observeConversationById(conversationId)
    }

    override fun getMessages(conversationId: String): Flow<List<MessageEntity>> {
        connectSocket()
        return messageDao.getMessagesForConversation(conversationId)
    }

    override suspend fun refreshConversations() {
        connectSocket()
        if (!refreshMutex.tryLock()) return
        try {
            val now = System.currentTimeMillis()
            if (now - lastConversationsRefreshAt < 800L) return
            lastConversationsRefreshAt = now

            val response = chatApiService.getConversations()
            if (response.isSuccessful) {
                val body = (response.body() ?: emptyList()).filterNot { deletingConversationIds.contains(it.id) }
                dbMutex.withLock {
                    val entities = body.map { dto ->
                        val existing = conversationDao.getConversationById(dto.id)
                        dto.toEntity(existing)
                    }
                    val serverIds = entities.map { it.id }
                    if (serverIds.isEmpty()) {
                        conversationDao.clearAll()
                    } else {
                        conversationDao.deleteConversationsNotIn(serverIds)
                        conversationDao.insertConversations(entities)
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        } finally {
            refreshMutex.unlock()
        }
    }

    override suspend fun refreshMessages(conversationId: String) {
        connectSocket()
        try {
            val response = chatApiService.getMessages(conversationId)
            if (response.isSuccessful) {
                val body = response.body() ?: emptyList()
                val currentUserId = getCurrentUserId()
                dbMutex.withLock {
                    val entities = body.map { dto ->
                        processedMessageIds.add(dto.id)
                        val existing = messageDao.getMessageById(dto.id)
                        val mergedStatus = when {
                            existing?.status == "READ" || dto.status == "READ" -> "READ"
                            existing?.status == "DELIVERED" && dto.status == "SENT" -> "DELIVERED"
                            dto.senderId != currentUserId && activeConversationId == conversationId -> "READ"
                            else -> dto.status
                        }
                        MessageEntity(
                            id = dto.id,
                            conversationId = dto.conversationId,
                            senderId = dto.senderId,
                            senderName = dto.senderName ?: existing?.senderName,
                            content = dto.content,
                            messageType = dto.messageType,
                            mediaUrl = dto.mediaUrl,
                            status = mergedStatus,
                            createdAt = dto.createdAt,
                            isPendingSync = false,
                            tempId = dto.tempId,
                            replyToId = dto.replyToId,
                            replyToContent = dto.replyToContent,
                            replyToSenderName = dto.replyToSenderName,
                            replyToSenderId = dto.replyToSenderId,
                            isEdited = dto.isEdited,
                            isDeleted = dto.isDeleted,
                            isForwarded = dto.isForwarded,
                            reactionsJson = gson.toJson(dto.reactions)
                        )
                    }
                    messageDao.insertMessages(entities)
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    override suspend fun sendMessage(
        conversationId: String,
        content: String,
        replyToId: String?,
        replyToContent: String?,
        replyToSenderName: String?,
        replyToSenderId: String?,
        isForwarded: Boolean
    ) {
        connectSocket()
        val currentUserId = getCurrentUserId()
        val tempId = "temp_${System.currentTimeMillis()}_${(1000..9999).random()}"
        val now = System.currentTimeMillis()

        val localMessage = MessageEntity(
            id = tempId,
            conversationId = conversationId,
            senderId = currentUserId,
            content = content,
            messageType = "TEXT",
            mediaUrl = null,
            status = "PENDING",
            createdAt = now,
            isPendingSync = true,
            tempId = tempId,
            replyToId = replyToId,
            replyToContent = replyToContent,
            replyToSenderName = replyToSenderName,
            replyToSenderId = replyToSenderId,
            isForwarded = isForwarded
        )

        dbMutex.withLock {
            messageDao.insertMessage(localMessage)
            val conv = conversationDao.getConversationById(conversationId)
            if (conv != null) {
                conversationDao.insertConversations(
                    listOf(
                        conv.copy(
                            lastMessageText = content,
                            lastMessageTime = now,
                            lastMessageSenderId = currentUserId,
                            lastMessageStatus = "PENDING",
                            updatedAt = now
                        )
                    )
                )
            }
        }

        if (socketManager.isConnected.value) {
            socketManager.sendMessageEvent(
                conversationId = conversationId,
                content = content,
                tempId = tempId,
                replyToId = replyToId,
                replyToContent = replyToContent,
                replyToSenderName = replyToSenderName,
                replyToSenderId = replyToSenderId,
                isForwarded = isForwarded
            ) { ackJson ->
                try {
                    val ackResponse = gson.fromJson(ackJson, MessageResponse::class.java)
                    if (ackResponse != null && ackResponse.id.isNotBlank()) {
                        repositoryScope.launch {
                            handleConfirmedMessage(ackResponse, fromSocketBroadcast = false)
                        }
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }

            repositoryScope.launch {
                delay(3000)
                val stillPending = messageDao.getMessageById(tempId)
                if (stillPending != null && stillPending.isPendingSync) {
                    sendViaRestFallback(
                        conversationId = conversationId,
                        content = content,
                        tempId = tempId,
                        replyToId = replyToId,
                        replyToContent = replyToContent,
                        replyToSenderName = replyToSenderName,
                        replyToSenderId = replyToSenderId,
                        isForwarded = isForwarded
                    )
                }
            }
        } else {
            sendViaRestFallback(
                conversationId = conversationId,
                content = content,
                tempId = tempId,
                replyToId = replyToId,
                replyToContent = replyToContent,
                replyToSenderName = replyToSenderName,
                replyToSenderId = replyToSenderId,
                isForwarded = isForwarded
            )
        }
    }

    override suspend fun reactToMessage(messageId: String, conversationId: String, emoji: String) {
        val currentUserId = getCurrentUserId()
        // Optimistic local toggle for zero-latency reaction feedback
        dbMutex.withLock {
            val existing = messageDao.getMessageById(messageId)
            if (existing != null && !existing.isDeleted) {
                val listType = object : TypeToken<MutableList<ReactionDto>>() {}.type
                val reactions: MutableList<ReactionDto> = try {
                    gson.fromJson(existing.reactionsJson, listType) ?: mutableListOf()
                } catch (e: Exception) {
                    mutableListOf()
                }
                val idx = reactions.indexOfFirst { it.userId == currentUserId }
                if (idx >= 0) {
                    if (reactions[idx].emoji == emoji) {
                        reactions.removeAt(idx)
                    } else {
                        reactions[idx] = ReactionDto(currentUserId, emoji)
                    }
                } else {
                    reactions.add(ReactionDto(currentUserId, emoji))
                }
                messageDao.updateMessageReactions(messageId, gson.toJson(reactions))
            }
        }
        connectSocket()
        socketManager.sendReaction(messageId, conversationId, emoji)
    }

    override suspend fun editMessage(messageId: String, conversationId: String, newContent: String) {
        val trimmed = newContent.trim()
        if (trimmed.isEmpty()) return
        dbMutex.withLock {
            messageDao.updateMessageEdited(messageId, trimmed)
            val conv = conversationDao.getConversationById(conversationId)
            if (conv != null && conv.lastMessageId == messageId) {
                conversationDao.insertConversations(listOf(conv.copy(lastMessageText = trimmed)))
            }
        }
        connectSocket()
        socketManager.sendEditMessage(messageId, conversationId, trimmed)
    }

    override suspend fun deleteMessage(messageId: String, conversationId: String, deleteForEveryone: Boolean) {
        dbMutex.withLock {
            if (deleteForEveryone) {
                messageDao.markMessageDeletedForEveryone(messageId)
                val conv = conversationDao.getConversationById(conversationId)
                if (conv != null && conv.lastMessageId == messageId) {
                    conversationDao.insertConversations(listOf(conv.copy(lastMessageText = "This message was deleted")))
                }
            } else {
                messageDao.deleteMessageById(messageId)
            }
        }
        connectSocket()
        socketManager.sendDeleteMessage(messageId, conversationId, deleteForEveryone)
    }

    override suspend fun getUsers(query: String?): Result<List<UserDto>> {
        return try {
            val response = chatApiService.getUsers(query)
            if (response.isSuccessful && response.body() != null) {
                Result.success(response.body()!!)
            } else {
                Result.failure(Exception(response.message()))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun ConversationResponse.toEntity(existing: ConversationEntity? = null): ConversationEntity {
        val mergedLastStatus = when {
            existing?.lastMessageId == lastMessageId && existing?.lastMessageStatus == "READ" -> "READ"
            else -> lastMessageStatus ?: existing?.lastMessageStatus
        }
        return ConversationEntity(
            id = id,
            isGroup = isGroup,
            name = name,
            otherUserId = otherUserId ?: "",
            otherUserName = otherUserName ?: (name ?: "Ping-X User"),
            otherUserPhone = otherUserPhone ?: "",
            otherUserAvatar = otherUserAvatar ?: "",
            isOnline = isOnline,
            lastMessageText = lastMessageText ?: "",
            lastMessageTime = lastMessageTime,
            lastMessageSenderId = lastMessageSenderId ?: existing?.lastMessageSenderId,
            lastMessageSenderName = lastMessageSenderName ?: existing?.lastMessageSenderName,
            lastMessageStatus = mergedLastStatus,
            unreadCount = existing?.unreadCount ?: 0,
            participantIds = participantIds.joinToString(","),
            participantsJson = gson.toJson(participants),
            adminIds = adminIds.joinToString(","),
            lastMessageId = lastMessageId,
            updatedAt = updatedAt
        )
    }

    override suspend fun startConversation(receiverId: String): Result<ConversationEntity> {
        return try {
            val response = chatApiService.createConversation(CreateConversationRequest(receiverId))
            if (response.isSuccessful && response.body() != null) {
                val entity = response.body()!!.toEntity()
                deletingConversationIds.remove(entity.id)
                dbMutex.withLock {
                    conversationDao.insertConversations(listOf(entity))
                }
                Result.success(entity)
            } else {
                Result.failure(Exception(response.message()))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun createGroup(name: String, participantIds: List<String>): Result<ConversationEntity> {
        return try {
            val response = chatApiService.createGroup(CreateGroupRequest(name = name, participantIds = participantIds))
            if (response.isSuccessful && response.body() != null) {
                val entity = response.body()!!.toEntity()
                dbMutex.withLock {
                    conversationDao.insertConversations(listOf(entity))
                }
                Result.success(entity)
            } else {
                Result.failure(Exception(response.message()))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun performGroupUpdate(
        conversationId: String,
        request: UpdateGroupRequest
    ): Result<ConversationEntity> {
        return try {
            val response = chatApiService.updateGroup(conversationId, request)
            if (response.isSuccessful && response.body() != null) {
                val dto = response.body()!!
                var saved: ConversationEntity? = null
                dbMutex.withLock {
                    val existing = conversationDao.getConversationById(dto.id)
                    val entity = dto.toEntity(existing)
                    conversationDao.insertConversations(listOf(entity))
                    saved = entity
                }
                Result.success(saved!!)
            } else {
                Result.failure(Exception(response.message()))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun renameGroup(conversationId: String, newName: String): Result<ConversationEntity> =
        performGroupUpdate(conversationId, UpdateGroupRequest(name = newName))

    override suspend fun addGroupMembers(conversationId: String, participantIds: List<String>): Result<ConversationEntity> =
        performGroupUpdate(conversationId, UpdateGroupRequest(addParticipantIds = participantIds))

    override suspend fun removeGroupMember(conversationId: String, participantId: String): Result<ConversationEntity> =
        performGroupUpdate(conversationId, UpdateGroupRequest(removeParticipantId = participantId))

    override suspend fun leaveGroup(conversationId: String): Result<Unit> {
        return try {
            clearLocalConversation(conversationId)
            val response = chatApiService.updateGroup(conversationId, UpdateGroupRequest(leaveGroup = true))
            if (response.isSuccessful) Result.success(Unit) else Result.failure(Exception(response.message()))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun clearLocalConversation(conversationId: String) {
        if (activeConversationId == conversationId) {
            activeConversationId = null
        }
        socketManager.leaveConversation(conversationId)
        val typingMap = _typingState.value.toMutableMap()
        if (typingMap.remove(conversationId) != null) {
            _typingState.value = typingMap
        }
        dbMutex.withLock {
            messageDao.deleteMessagesByConversationId(conversationId)
            conversationDao.deleteConversationById(conversationId)
        }
    }

    override suspend fun deleteConversation(conversationId: String): Result<Unit> {
        if (conversationId.isBlank()) return Result.failure(IllegalArgumentException("Blank conversationId"))
        deletingConversationIds.add(conversationId)
        return try {
            clearLocalConversation(conversationId)
            val response = chatApiService.deleteConversation(conversationId)
            if (response.isSuccessful) {
                Result.success(Unit)
            } else {
                Result.failure(Exception(response.message()))
            }
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            deletingConversationIds.remove(conversationId)
        }
    }

    override fun joinConversation(conversationId: String) {
        activeConversationId = conversationId
        connectSocket()
        socketManager.joinConversation(conversationId)
        socketManager.sendMarkRead(conversationId)
        repositoryScope.launch {
            dbMutex.withLock {
                conversationDao.clearUnreadCount(conversationId)
                messageDao.markIncomingMessagesAsRead(conversationId, getCurrentUserId())
            }
        }
    }

    override fun leaveConversation(conversationId: String) {
        if (activeConversationId == conversationId) {
            activeConversationId = null
        }
        socketManager.leaveConversation(conversationId)
    }

    override fun sendTyping(conversationId: String, isTyping: Boolean) {
        connectSocket()
        socketManager.sendTyping(conversationId, isTyping)
    }
}
