package com.pingx.nexchat.feature.conversations

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.pingx.nexchat.core.database.entity.ConversationEntity
import com.pingx.nexchat.core.database.entity.MessageEntity
import com.pingx.nexchat.core.network.UserDto
import com.pingx.nexchat.feature.conversations.repository.ChatRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ChatViewModel @Inject constructor(
    private val chatRepository: ChatRepository,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val conversationIdArg: String = savedStateHandle.get<String>("conversationId") ?: ""
    private var observedConversationId: String = ""
    private var activeVisibleConversationId: String = ""

    private var observeMessagesJob: Job? = null
    private var observeConversationJob: Job? = null
    private var observeTypingJob: Job? = null

    private val _messages = MutableStateFlow<List<MessageEntity>>(emptyList())
    val messages: StateFlow<List<MessageEntity>> = _messages.asStateFlow()

    private val _conversation = MutableStateFlow<ConversationEntity?>(null)
    val conversation: StateFlow<ConversationEntity?> = _conversation.asStateFlow()

    private val gson = Gson()
    private val _typingUserName = MutableStateFlow<String?>(null)
    val typingUserName: StateFlow<String?> = _typingUserName.asStateFlow()

    private val _groupMembers = MutableStateFlow<List<UserDto>>(emptyList())
    val groupMembers: StateFlow<List<UserDto>> = _groupMembers.asStateFlow()

    private val _allUsers = MutableStateFlow<List<UserDto>>(emptyList())
    val allUsers: StateFlow<List<UserDto>> = _allUsers.asStateFlow()

    // WhatsApp-style interactive message states
    private val _selectedMessage = MutableStateFlow<MessageEntity?>(null)
    val selectedMessage: StateFlow<MessageEntity?> = _selectedMessage.asStateFlow()

    private val _replyingToMessage = MutableStateFlow<MessageEntity?>(null)
    val replyingToMessage: StateFlow<MessageEntity?> = _replyingToMessage.asStateFlow()

    private val _editingMessage = MutableStateFlow<MessageEntity?>(null)
    val editingMessage: StateFlow<MessageEntity?> = _editingMessage.asStateFlow()

    private val _forwardingMessage = MutableStateFlow<MessageEntity?>(null)
    val forwardingMessage: StateFlow<MessageEntity?> = _forwardingMessage.asStateFlow()

    private val _forwardUsers = MutableStateFlow<List<UserDto>>(emptyList())
    val forwardUsers: StateFlow<List<UserDto>> = _forwardUsers.asStateFlow()

    val allConversations: StateFlow<List<ConversationEntity>> = chatRepository
        .getConversations()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    private var typingJob: Job? = null

    val currentUserId: String
        get() = chatRepository.getCurrentUserId()

    fun onChatVisible(id: String) {
        val targetId = if (id.isNotEmpty()) id else conversationIdArg
        if (targetId.isEmpty()) return

        if (observedConversationId != targetId) {
            observedConversationId = targetId
            _messages.value = emptyList()
            _typingUserName.value = null
            _groupMembers.value = emptyList()
            _selectedMessage.value = null
            _replyingToMessage.value = null
            _editingMessage.value = null
            _forwardingMessage.value = null

            observeConversationJob?.cancel()
            observeConversationJob = viewModelScope.launch {
                chatRepository.observeConversation(targetId).collectLatest { conv ->
                    _conversation.value = conv
                    _groupMembers.value = parseGroupMembers(conv?.participantsJson)
                }
            }

            observeMessagesJob?.cancel()
            observeMessagesJob = viewModelScope.launch {
                chatRepository.getMessages(targetId).collectLatest { messageList ->
                    _messages.value = messageList
                }
            }

            observeTypingJob?.cancel()
            observeTypingJob = viewModelScope.launch {
                chatRepository.typingState.collectLatest { map ->
                    _typingUserName.value = map[targetId]
                }
            }
        }

        activeVisibleConversationId = targetId
        chatRepository.joinConversation(targetId)
        viewModelScope.launch {
            chatRepository.refreshMessages(targetId)
        }
    }

    fun onChatHidden(id: String) {
        val targetId = if (id.isNotEmpty()) id else activeVisibleConversationId
        if (targetId.isNotEmpty()) {
            chatRepository.sendTyping(targetId, false)
            chatRepository.leaveConversation(targetId)
        }
        if (activeVisibleConversationId == targetId) {
            activeVisibleConversationId = ""
        }
    }

    fun selectMessage(message: MessageEntity) {
        if (message.isDeleted) return
        _selectedMessage.value = if (_selectedMessage.value?.id == message.id) null else message
    }

    fun clearSelection() {
        _selectedMessage.value = null
    }

    fun startReply(message: MessageEntity) {
        if (message.isDeleted) return
        _editingMessage.value = null
        _replyingToMessage.value = message
        _selectedMessage.value = null
    }

    fun cancelReply() {
        _replyingToMessage.value = null
    }

    fun startEdit(message: MessageEntity) {
        if (message.isDeleted || message.senderId != currentUserId) return
        _replyingToMessage.value = null
        _editingMessage.value = message
        _selectedMessage.value = null
    }

    fun cancelEdit() {
        _editingMessage.value = null
    }

    fun startForward(message: MessageEntity) {
        if (message.isDeleted) return
        _forwardingMessage.value = message
        _selectedMessage.value = null
        viewModelScope.launch {
            chatRepository.getUsers().onSuccess { users ->
                _forwardUsers.value = users
            }
        }
    }

    fun cancelForward() {
        _forwardingMessage.value = null
    }

    fun reactToMessage(message: MessageEntity, emoji: String) {
        val convId = activeVisibleConversationId.ifEmpty { observedConversationId }
        if (convId.isEmpty() || message.isDeleted) return
        _selectedMessage.value = null
        viewModelScope.launch {
            chatRepository.reactToMessage(message.id, convId, emoji)
        }
    }

    fun deleteMessage(message: MessageEntity, deleteForEveryone: Boolean) {
        val convId = activeVisibleConversationId.ifEmpty { observedConversationId }
        if (convId.isEmpty()) return
        _selectedMessage.value = null
        if (_replyingToMessage.value?.id == message.id) _replyingToMessage.value = null
        if (_editingMessage.value?.id == message.id) _editingMessage.value = null
        viewModelScope.launch {
            chatRepository.deleteMessage(message.id, convId, deleteForEveryone)
        }
    }

    fun forwardToConversation(targetConversationId: String, onDone: () -> Unit) {
        val msg = _forwardingMessage.value ?: return
        _forwardingMessage.value = null
        viewModelScope.launch {
            chatRepository.sendMessage(
                conversationId = targetConversationId,
                content = msg.content,
                isForwarded = true
            )
            onDone()
        }
    }

    fun forwardToUser(user: UserDto, onDone: () -> Unit) {
        val msg = _forwardingMessage.value ?: return
        _forwardingMessage.value = null
        viewModelScope.launch {
            val result = chatRepository.startConversation(user.id)
            result.onSuccess { conv ->
                chatRepository.sendMessage(
                    conversationId = conv.id,
                    content = msg.content,
                    isForwarded = true
                )
                onDone()
            }
        }
    }

    fun onUserTyping(text: String) {
        val convId = activeVisibleConversationId.ifEmpty { observedConversationId }
        if (convId.isEmpty()) return
        if (text.isEmpty() || _editingMessage.value != null) {
            typingJob?.cancel()
            chatRepository.sendTyping(convId, false)
            return
        }
        chatRepository.sendTyping(convId, true)

        typingJob?.cancel()
        typingJob = viewModelScope.launch {
            delay(2000)
            chatRepository.sendTyping(convId, false)
        }
    }

    fun sendMessage(content: String) {
        val convId = activeVisibleConversationId.ifEmpty { observedConversationId }
        val trimmed = content.trim()
        if (trimmed.isEmpty() || convId.isEmpty()) return

        typingJob?.cancel()
        chatRepository.sendTyping(convId, false)

        val editing = _editingMessage.value
        if (editing != null) {
            _editingMessage.value = null
            viewModelScope.launch {
                chatRepository.editMessage(editing.id, convId, trimmed)
            }
            return
        }

        val replyingTo = _replyingToMessage.value
        _replyingToMessage.value = null
        val replySenderName = if (replyingTo != null) {
            if (replyingTo.senderId == currentUserId) "You"
            else (replyingTo.senderName?.takeIf { it.isNotBlank() }
                ?: _conversation.value?.otherUserName?.takeIf { it.isNotBlank() }
                ?: "Contact")
        } else null

        viewModelScope.launch {
            chatRepository.sendMessage(
                conversationId = convId,
                content = trimmed,
                replyToId = replyingTo?.id,
                replyToContent = replyingTo?.content,
                replyToSenderName = replySenderName,
                replyToSenderId = replyingTo?.senderId
            )
        }
    }

    fun loadAllUsers() {
        viewModelScope.launch {
            chatRepository.getUsers().onSuccess { users ->
                _allUsers.value = users
            }
        }
    }

    fun renameGroup(newName: String) {
        val convId = activeVisibleConversationId.ifEmpty { observedConversationId }
        if (convId.isEmpty() || newName.isBlank()) return
        viewModelScope.launch {
            chatRepository.renameGroup(convId, newName.trim())
        }
    }

    fun addGroupMembers(userIds: List<String>) {
        val convId = activeVisibleConversationId.ifEmpty { observedConversationId }
        if (convId.isEmpty() || userIds.isEmpty()) return
        viewModelScope.launch {
            chatRepository.addGroupMembers(convId, userIds)
        }
    }

    fun removeGroupMember(userId: String) {
        val convId = activeVisibleConversationId.ifEmpty { observedConversationId }
        if (convId.isEmpty()) return
        viewModelScope.launch {
            chatRepository.removeGroupMember(convId, userId)
        }
    }

    fun leaveGroup(onLeft: () -> Unit) {
        val convId = activeVisibleConversationId.ifEmpty { observedConversationId }
        if (convId.isEmpty()) return
        viewModelScope.launch {
            chatRepository.leaveGroup(convId)
            onLeft()
        }
    }

    private fun parseGroupMembers(json: String?): List<UserDto> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val type = object : TypeToken<List<UserDto>>() {}.type
            gson.fromJson<List<UserDto>>(json, type) ?: emptyList()
        } catch (e: Exception) {
            emptyList()
        }
    }

    override fun onCleared() {
        super.onCleared()
        if (activeVisibleConversationId.isNotEmpty()) {
            chatRepository.leaveConversation(activeVisibleConversationId)
        }
    }
}
