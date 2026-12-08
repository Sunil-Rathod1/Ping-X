package com.pingx.nexchat.feature.conversations

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pingx.nexchat.core.database.entity.ConversationEntity
import com.pingx.nexchat.core.designsystem.components.PingXLogoMark
import com.pingx.nexchat.core.network.UserDto
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatListScreen(
    onChatClick: (String) -> Unit,
    onLogoutClick: () -> Unit = {},
    viewModel: ChatListViewModel = hiltViewModel()
) {
    val conversations by viewModel.conversationsState.collectAsState()
    val typingState by viewModel.typingState.collectAsState()
    val availableUsers by viewModel.availableUsers.collectAsState()
    val isLoadingUsers by viewModel.isLoadingUsers.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()

    var isSearchActive by remember { mutableStateOf(false) }
    var showNewChatDialog by remember { mutableStateOf(false) }
    var showLogoutConfirm by remember { mutableStateOf(false) }
    var selectedConversationIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var deleteConfirmIds by remember { mutableStateOf<List<String>?>(null) }
    var deleteConfirmTitle by remember { mutableStateOf("") }

    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    // Keep Back priority: clear selection first, otherwise close search bar before exiting app
    BackHandler(enabled = isSearchActive) {
        viewModel.onSearchQueryChange("")
        isSearchActive = false
    }
    BackHandler(enabled = selectedConversationIds.isNotEmpty()) {
        selectedConversationIds = emptySet()
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(Unit) {
        viewModel.refresh()
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refresh()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val filteredConversations = remember(conversations, searchQuery) {
        if (searchQuery.isBlank()) {
            conversations
        } else {
            conversations.filter {
                (it.otherUserName.contains(searchQuery, ignoreCase = true)) ||
                (it.lastMessageText.contains(searchQuery, ignoreCase = true)) ||
                (it.otherUserPhone.contains(searchQuery, ignoreCase = true))
            }
        }
    }

    val existingConversationsByUserId = remember(conversations) {
        conversations
            .filter { !it.isGroup && it.otherUserId.isNotBlank() }
            .associateBy { it.otherUserId }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            if (selectedConversationIds.isNotEmpty()) {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = { selectedConversationIds = emptySet() }) {
                            Icon(Icons.Default.Close, contentDescription = "Cancel selection")
                        }
                    },
                    title = {
                        Text(
                            text = "${selectedConversationIds.size} selected",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                        )
                    },
                    actions = {
                        IconButton(
                            onClick = {
                                val ids = selectedConversationIds.toList()
                                deleteConfirmIds = ids
                                deleteConfirmTitle = if (ids.size == 1) {
                                    val conv = conversations.firstOrNull { it.id == ids.first() }
                                    val name = conv?.otherUserName?.takeIf { it.isNotBlank() } ?: (conv?.name ?: "this user")
                                    "Delete chat with $name?"
                                } else {
                                    "Delete ${ids.size} conversations?"
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Delete conversation",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                )
            } else {
                TopAppBar(
                    title = {
                        if (isSearchActive) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { viewModel.onSearchQueryChange(it) },
                                placeholder = { Text("Search chats...", style = MaterialTheme.typography.bodyMedium) },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(end = 8.dp),
                                trailingIcon = {
                                    IconButton(onClick = {
                                        viewModel.onSearchQueryChange("")
                                        isSearchActive = false
                                    }) {
                                        Icon(Icons.Default.Close, contentDescription = "Close search")
                                    }
                                }
                            )
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                PingXLogoMark(modifier = Modifier.size(34.dp))
                                Column {
                                    Text(
                                        text = "Ping-X",
                                        style = MaterialTheme.typography.titleLarge.copy(
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    )
                                    Text(
                                        text = "Ultra-Fast Messaging",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    },
                    actions = {
                        if (!isSearchActive) {
                            IconButton(onClick = { isSearchActive = true }) {
                                Icon(Icons.Default.Search, contentDescription = "Search")
                            }
                        }
                        IconButton(onClick = { showLogoutConfirm = true }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ExitToApp,
                                contentDescription = "Logout",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                )
            }
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    viewModel.loadUsers()
                    showNewChatDialog = true
                },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = CircleShape
            ) {
                Icon(Icons.Default.Add, contentDescription = "New Chat")
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (filteredConversations.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(32.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(80.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Person,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(40.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = "No conversations yet",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Tap the + button below to start a chat with registered users.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Button(
                            onClick = {
                                viewModel.loadUsers()
                                showNewChatDialog = true
                            }
                        ) {
                            Text("Find Contacts")
                        }
                    }
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(filteredConversations, key = { it.id }) { conversation ->
                        val isSelected = selectedConversationIds.contains(conversation.id)
                        ModernChatListItem(
                            conversation = conversation,
                            currentUserId = viewModel.currentUserId,
                            typingUserName = typingState[conversation.id],
                            isSelected = isSelected,
                            onClick = {
                                if (selectedConversationIds.isNotEmpty()) {
                                    selectedConversationIds = if (isSelected) {
                                        selectedConversationIds - conversation.id
                                    } else {
                                        selectedConversationIds + conversation.id
                                    }
                                } else {
                                    onChatClick(conversation.id)
                                }
                            },
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                selectedConversationIds = if (isSelected) {
                                    selectedConversationIds - conversation.id
                                } else {
                                    selectedConversationIds + conversation.id
                                }
                            }
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(start = 76.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                        )
                    }
                }
            }
        }

        if (showLogoutConfirm) {
            AlertDialog(
                onDismissRequest = { showLogoutConfirm = false },
                title = { Text("Log out?") },
                text = { Text("You will need to verify your mobile number again to log back in.") },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showLogoutConfirm = false
                            viewModel.logout(onLogoutClick)
                        }
                    ) {
                        Text("Log out", color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showLogoutConfirm = false }) {
                        Text("Cancel")
                    }
                }
            )
        }

        // New Chat & New Group Dialog
        if (showNewChatDialog) {
            NewChatBottomSheet(
                users = availableUsers,
                isLoading = isLoadingUsers,
                existingConversationsByUserId = existingConversationsByUserId,
                onDismiss = { showNewChatDialog = false },
                onSelectUser = { user ->
                    showNewChatDialog = false
                    viewModel.startChat(user) { convId ->
                        onChatClick(convId)
                    }
                },
                onCreateGroup = { groupName, memberIds ->
                    showNewChatDialog = false
                    viewModel.createGroup(groupName, memberIds) { convId ->
                        onChatClick(convId)
                    }
                },
                onDeleteUserConversation = { user, conv ->
                    deleteConfirmIds = listOf(conv.id)
                    deleteConfirmTitle = "Delete chat with ${user.name}?"
                },
                onSearch = { query ->
                    viewModel.loadUsers(query)
                }
            )
        }

        // Delete Conversation & History Confirmation Dialog
        deleteConfirmIds?.let { targetIds ->
            AlertDialog(
                onDismissRequest = { deleteConfirmIds = null },
                title = { Text(deleteConfirmTitle) },
                text = {
                    Text("This will delete the selected conversation and remove all of its message history from your account.")
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            deleteConfirmIds = null
                            selectedConversationIds = emptySet()
                            viewModel.deleteConversations(targetIds) { count ->
                                coroutineScope.launch {
                                    snackbarHostState.showSnackbar(
                                        if (count == 1) "Conversation deleted" else "$count conversations deleted"
                                    )
                                }
                            }
                        }
                    ) {
                        Text("Delete", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { deleteConfirmIds = null }) {
                        Text("Cancel")
                    }
                }
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ModernChatListItem(
    conversation: ConversationEntity,
    currentUserId: String,
    typingUserName: String? = null,
    isSelected: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {}
) {
    val displayName = if (conversation.isGroup) {
        conversation.name?.takeIf { it.isNotBlank() } ?: "Group Chat"
    } else if (conversation.otherUserName.isNotBlank()) {
        conversation.otherUserName
    } else {
        conversation.name ?: "Ping-X User"
    }
    val initial = displayName.firstOrNull()?.uppercaseChar()?.toString() ?: "P"
    val isLastMsgMine = conversation.lastMessageSenderId != null &&
        conversation.lastMessageSenderId == currentUserId &&
        conversation.lastMessageText.isNotBlank()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                else Color.Transparent
            )
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Avatar with Group / Online / Selection Badge
        Box(contentAlignment = Alignment.BottomEnd) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                if (conversation.isGroup) {
                    Icon(
                        imageVector = GroupUsersIcon,
                        contentDescription = "Group",
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(26.dp)
                    )
                } else {
                    Text(
                        text = initial,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    )
                }
            }
            if (isSelected) {
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = "Selected",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(13.dp)
                    )
                }
            } else if (!conversation.isGroup && conversation.isOnline) {
                Box(
                    modifier = Modifier
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF4CAF50))
                )
            }
        }

        Spacer(modifier = Modifier.width(16.dp))

        // Name and Last Message
        Column(modifier = Modifier.weight(1f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = displayName,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (conversation.lastMessageTime > 0) {
                    Text(
                        text = formatTime(conversation.lastMessageTime),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!typingUserName.isNullOrBlank()) {
                    Text(
                        text = "$typingUserName is typing...",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    if (isLastMsgMine) {
                        MessageStatusIndicator(
                            status = conversation.lastMessageStatus ?: "SENT",
                            isPending = conversation.lastMessageStatus == "PENDING",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            readColor = Color(0xFF0288D1)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                    }
                    val lastSenderName = conversation.lastMessageSenderName
                    val previewText = when {
                        conversation.lastMessageText.isBlank() -> "Tap to start chatting"
                        conversation.isGroup -> {
                            val senderPrefix = when {
                                isLastMsgMine -> "You: "
                                !lastSenderName.isNullOrBlank() ->
                                    "${lastSenderName.substringBefore(" ")}: "
                                else -> ""
                            }
                            "$senderPrefix${conversation.lastMessageText}"
                        }
                        else -> conversation.lastMessageText
                    }
                    Text(
                        text = previewText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (conversation.unreadCount > 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = if (conversation.unreadCount > 0) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (conversation.unreadCount > 0) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .sizeIn(minWidth = 22.dp, minHeight = 22.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = conversation.unreadCount.toString(),
                            color = MaterialTheme.colorScheme.onPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun NewChatBottomSheet(
    users: List<UserDto>,
    isLoading: Boolean,
    existingConversationsByUserId: Map<String, ConversationEntity> = emptyMap(),
    onDismiss: () -> Unit,
    onSelectUser: (UserDto) -> Unit,
    onCreateGroup: (String, List<String>) -> Unit = { _, _ -> },
    onDeleteUserConversation: (UserDto, ConversationEntity) -> Unit = { _, _ -> },
    onSearch: (String) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var selectedUserForAction by remember { mutableStateOf<UserDto?>(null) }
    var isGroupCreationMode by remember { mutableStateOf(false) }
    var groupName by remember { mutableStateOf("") }
    var selectedGroupUserIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 28.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                if (isGroupCreationMode) {
                    IconButton(onClick = {
                        isGroupCreationMode = false
                        selectedGroupUserIds = emptySet()
                    }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to contacts")
                    }
                }
                Text(
                    text = if (isGroupCreationMode) "New Group" else "New Conversation",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }

            if (isGroupCreationMode) {
                OutlinedTextField(
                    value = groupName,
                    onValueChange = { groupName = it },
                    label = { Text("Group Name") },
                    placeholder = { Text("e.g. Weekend Plans") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(12.dp)
                )
            }

            OutlinedTextField(
                value = query,
                onValueChange = {
                    query = it
                    onSearch(it)
                },
                placeholder = { Text("Search by name or phone...") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                shape = RoundedCornerShape(12.dp)
            )

            if (!isGroupCreationMode) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { isGroupCreationMode = true }
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = GroupUsersIcon,
                            contentDescription = "New Group",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(16.dp))
                    Column {
                        Text(
                            text = "New Group",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Create a group chat with multiple users",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                HorizontalDivider(modifier = Modifier.padding(horizontal = 20.dp))
            }

            Spacer(modifier = Modifier.height(6.dp))

            if (isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            } else if (users.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(150.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No other users found.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                ) {
                    items(users, key = { it.id }) { user ->
                        val existingConv = existingConversationsByUserId[user.id]
                        val isGroupPicked = selectedGroupUserIds.contains(user.id)
                        val isUserSelected = if (isGroupCreationMode) isGroupPicked else (selectedUserForAction?.id == user.id)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (isUserSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                                    else Color.Transparent
                                )
                                .combinedClickable(
                                    onClick = {
                                        if (isGroupCreationMode) {
                                            selectedGroupUserIds = if (isGroupPicked) {
                                                selectedGroupUserIds - user.id
                                            } else {
                                                selectedGroupUserIds + user.id
                                            }
                                        } else if (selectedUserForAction != null) {
                                            selectedUserForAction = null
                                        } else {
                                            onSelectUser(user)
                                        }
                                    },
                                    onLongClick = {
                                        if (!isGroupCreationMode && existingConv != null) {
                                            selectedUserForAction = if (isUserSelected) null else user
                                        }
                                    }
                                )
                                .padding(horizontal = 20.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(contentAlignment = Alignment.BottomEnd) {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.secondaryContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = user.name.firstOrNull()?.uppercaseChar()?.toString() ?: "U",
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                                if (isGroupCreationMode && isGroupPicked) {
                                    Box(
                                        modifier = Modifier
                                            .size(18.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primary),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = "Selected",
                                            tint = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.size(12.dp)
                                        )
                                    }
                                } else if (user.isOnline) {
                                    Box(
                                        modifier = Modifier
                                            .size(12.dp)
                                            .clip(CircleShape)
                                            .background(Color(0xFF4CAF50))
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(16.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = user.name,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "📱 ${user.phoneNumber}",
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            if (isGroupCreationMode) {
                                Checkbox(
                                    checked = isGroupPicked,
                                    onCheckedChange = { checked ->
                                        selectedGroupUserIds = if (checked) {
                                            selectedGroupUserIds + user.id
                                        } else {
                                            selectedGroupUserIds - user.id
                                        }
                                    }
                                )
                            } else if (existingConv != null) {
                                IconButton(
                                    onClick = {
                                        selectedUserForAction = null
                                        onDeleteUserConversation(user, existingConv)
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Delete,
                                        contentDescription = "Delete chat history with ${user.name}",
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                        HorizontalDivider(modifier = Modifier.padding(start = 80.dp))
                    }
                }
            }

            if (isGroupCreationMode) {
                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = {
                        if (groupName.isNotBlank() && selectedGroupUserIds.isNotEmpty()) {
                            onCreateGroup(groupName.trim(), selectedGroupUserIds.toList())
                        }
                    },
                    enabled = groupName.isNotBlank() && selectedGroupUserIds.isNotEmpty(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        text = "Create Group (${selectedGroupUserIds.size})",
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

fun formatTime(timestamp: Long): String {
    if (timestamp <= 0) return ""
    val now = Calendar.getInstance()
    val msgTime = Calendar.getInstance().apply { timeInMillis = timestamp }

    return if (now.get(Calendar.DATE) == msgTime.get(Calendar.DATE) &&
        now.get(Calendar.YEAR) == msgTime.get(Calendar.YEAR)) {
        SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(timestamp))
    } else {
        SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(timestamp))
    }
}
