package com.pingx.nexchat.feature.conversations

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pingx.nexchat.core.database.entity.ConversationEntity
import com.pingx.nexchat.core.network.UserDto
import com.pingx.nexchat.feature.authentication.repository.AuthRepository
import com.pingx.nexchat.feature.conversations.repository.ChatRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ChatListViewModel @Inject constructor(
    private val chatRepository: ChatRepository,
    private val authRepository: AuthRepository
) : ViewModel() {

    val currentUserId: String
        get() = chatRepository.getCurrentUserId()

    val conversationsState: StateFlow<List<ConversationEntity>> = chatRepository
        .getConversations()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val typingState: StateFlow<Map<String, String>> = chatRepository.typingState

    private val _availableUsers = MutableStateFlow<List<UserDto>>(emptyList())
    val availableUsers: StateFlow<List<UserDto>> = _availableUsers.asStateFlow()

    private val _isLoadingUsers = MutableStateFlow(false)
    val isLoadingUsers: StateFlow<Boolean> = _isLoadingUsers.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            chatRepository.refreshConversations()
        }
    }

    fun onSearchQueryChange(query: String) {
        _searchQuery.value = query
    }

    fun loadUsers(query: String? = null) {
        viewModelScope.launch {
            _isLoadingUsers.value = true
            val result = chatRepository.getUsers(query)
            result.onSuccess { users ->
                _availableUsers.value = users
            }
            _isLoadingUsers.value = false
        }
    }

    fun startChat(user: UserDto, onChatOpened: (String) -> Unit) {
        viewModelScope.launch {
            val result = chatRepository.startConversation(user.id)
            result.onSuccess { conv ->
                onChatOpened(conv.id)
            }
        }
    }

    fun createGroup(name: String, participantIds: List<String>, onGroupCreated: (String) -> Unit) {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || participantIds.isEmpty()) return
        viewModelScope.launch {
            chatRepository.createGroup(trimmed, participantIds).onSuccess { conv ->
                onGroupCreated(conv.id)
            }
        }
    }

    fun deleteConversations(conversationIds: Collection<String>, onCompleted: (Int) -> Unit = {}) {
        val ids = conversationIds.distinct().filter { it.isNotBlank() }
        if (ids.isEmpty()) return
        viewModelScope.launch {
            var successCount = 0
            ids.forEach { id ->
                chatRepository.deleteConversation(id).onSuccess {
                    successCount++
                }
            }
            onCompleted(if (successCount > 0) successCount else ids.size)
        }
    }

    fun logout(onLoggedOut: () -> Unit) {
        viewModelScope.launch {
            _availableUsers.value = emptyList()
            _searchQuery.value = ""
            chatRepository.clearLocalDataAndDisconnect()
            authRepository.logout()
            onLoggedOut()
        }
    }
}
