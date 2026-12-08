package com.pingx.nexchat.feature.conversations

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.pingx.nexchat.core.database.entity.ConversationEntity
import com.pingx.nexchat.core.database.entity.MessageEntity
import com.pingx.nexchat.core.network.ReactionDto
import com.pingx.nexchat.core.network.UserDto
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.roundToInt

private val QUICK_REACTIONS = listOf("❤️", "👍", "😂", "😮", "😢", "🙏")
private val reactionsGson = Gson()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    conversationId: String,
    onBackClick: () -> Unit,
    viewModel: ChatViewModel = hiltViewModel()
) {
    var messageText by remember { mutableStateOf("") }
    val messages by viewModel.messages.collectAsState()
    val conversation by viewModel.conversation.collectAsState()
    val typingUserName by viewModel.typingUserName.collectAsState()
    val groupMembers by viewModel.groupMembers.collectAsState()
    val allUsers by viewModel.allUsers.collectAsState()
    val selectedMessage by viewModel.selectedMessage.collectAsState()
    val replyingToMessage by viewModel.replyingToMessage.collectAsState()
    val editingMessage by viewModel.editingMessage.collectAsState()
    val forwardingMessage by viewModel.forwardingMessage.collectAsState()
    val allConversations by viewModel.allConversations.collectAsState()
    val forwardUsers by viewModel.forwardUsers.collectAsState()
    val currentUserId = viewModel.currentUserId

    var deleteTargetMessage by remember { mutableStateOf<MessageEntity?>(null) }
    var showEmojiPicker by remember { mutableStateOf(false) }
    var expandedReactionTargetMessage by remember { mutableStateOf<MessageEntity?>(null) }
    var showGroupInfoSheet by remember { mutableStateOf(false) }

    val isGroup = conversation?.isGroup == true
    val partnerName = if (isGroup) {
        conversation?.name?.takeIf { it.isNotBlank() } ?: "Group Chat"
    } else {
        conversation?.otherUserName?.takeIf { it.isNotBlank() } ?: (conversation?.name ?: "Conversation")
    }
    val partnerInitial = partnerName.firstOrNull()?.uppercaseChar()?.toString() ?: "P"
    val isPartnerOnline = !isGroup && conversation?.isOnline == true

    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val clipboardManager = LocalClipboardManager.current
    val haptic = LocalHapticFeedback.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    val composerInteractionSource = remember { MutableInteractionSource() }
    val imeBottomPx = WindowInsets.ime.getBottom(LocalDensity.current)
    var hasDoneInitialScroll by remember(conversationId) { mutableStateOf(false) }

    // Switch back from custom emoji panel to system keyboard when the user taps inside the text field
    LaunchedEffect(composerInteractionSource) {
        composerInteractionSource.interactions.collect { interaction ->
            if (interaction is PressInteraction.Release) {
                showEmojiPicker = false
            }
        }
    }

    // WhatsApp-style Back priority: dismiss emoji picker or active selection before popping the screen
    BackHandler(enabled = showEmojiPicker) {
        showEmojiPicker = false
    }
    BackHandler(enabled = selectedMessage != null) {
        viewModel.clearSelection()
    }

    // Pre-fill composer when entering Edit mode
    LaunchedEffect(editingMessage?.id) {
        editingMessage?.let {
            messageText = it.content
        }
    }

    DisposableEffect(conversationId, lifecycleOwner) {
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            viewModel.onChatVisible(conversationId)
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> viewModel.onChatVisible(conversationId)
                Lifecycle.Event.ON_PAUSE -> viewModel.onChatHidden(conversationId)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.onChatHidden(conversationId)
        }
    }

    // Instant scroll on initial load, smooth scroll on new messages
    LaunchedEffect(messages.size, messages.lastOrNull()?.id) {
        if (messages.isNotEmpty()) {
            if (!hasDoneInitialScroll) {
                listState.scrollToItem(messages.size - 1)
                hasDoneInitialScroll = true
            } else {
                listState.animateScrollToItem(messages.size - 1)
            }
        }
    }

    // Keep latest message visible when the soft keyboard opens
    LaunchedEffect(imeBottomPx) {
        if (imeBottomPx > 0 && messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            if (selectedMessage != null) {
                val sel = selectedMessage!!
                val isMine = sel.senderId == currentUserId || sel.senderId == "current_user"
                TopAppBar(
                    title = {
                        Text(
                            text = "1 selected",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = { viewModel.clearSelection() }) {
                            Icon(Icons.Default.Close, contentDescription = "Clear selection")
                        }
                    },
                    actions = {
                        // Reply (WhatsApp-style curved reply arrow)
                        IconButton(onClick = { viewModel.startReply(sel) }) {
                            Icon(WhatsAppReplyIcon, contentDescription = "Reply")
                        }
                        // Copy
                        TextButton(
                            onClick = {
                                clipboardManager.setText(AnnotatedString(sel.content))
                                viewModel.clearSelection()
                                coroutineScope.launch {
                                    snackbarHostState.showSnackbar("Message copied")
                                }
                            }
                        ) {
                            Text("Copy", fontWeight = FontWeight.SemiBold)
                        }
                        // Edit (sender only)
                        if (isMine) {
                            IconButton(onClick = { viewModel.startEdit(sel) }) {
                                Icon(Icons.Default.Edit, contentDescription = "Edit")
                            }
                        }
                        // Forward (WhatsApp-style curved forward arrow)
                        IconButton(onClick = { viewModel.startForward(sel) }) {
                            Icon(WhatsAppForwardIcon, contentDescription = "Forward")
                        }
                        // Delete
                        IconButton(
                            onClick = {
                                deleteTargetMessage = sel
                                viewModel.clearSelection()
                            }
                        ) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = "Delete",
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
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = isGroup) {
                                    viewModel.loadAllUsers()
                                    showGroupInfoSheet = true
                                }
                        ) {
                            Box(contentAlignment = Alignment.BottomEnd) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primaryContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isGroup) {
                                        Icon(
                                            imageVector = GroupUsersIcon,
                                            contentDescription = "Group",
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    } else {
                                        Text(
                                            text = partnerInitial,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                }
                                if (isPartnerOnline) {
                                    Box(
                                        modifier = Modifier
                                            .size(11.dp)
                                            .clip(CircleShape)
                                            .background(Color(0xFF4CAF50))
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = partnerName,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (!typingUserName.isNullOrBlank()) {
                                    Text(
                                        text = "$typingUserName is typing...",
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.Medium
                                        ),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                } else if (isGroup) {
                                    val membersSummary = groupMembers
                                        .take(4)
                                        .joinToString(", ") {
                                            if (it.id == currentUserId) "You" else it.name.substringBefore(" ")
                                        }
                                        .ifBlank { "Tap for group info" }
                                    Text(
                                        text = membersSummary,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                } else if (isPartnerOnline) {
                                    Text(
                                        text = "Online",
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            color = Color(0xFF4CAF50),
                                            fontWeight = FontWeight.Medium
                                        )
                                    )
                                } else {
                                    Text(
                                        text = "Offline",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onBackClick) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                )
            }
        },
        bottomBar = {
            Surface(
                tonalElevation = 3.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.navigationBarsPadding().imePadding()) {
                    // Partner / Group typing banner
                    AnimatedVisibility(
                        visible = !typingUserName.isNullOrBlank(),
                        enter = fadeIn(),
                        exit = fadeOut()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${typingUserName ?: "Someone"} is typing...",
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    // Reply Quote Bar above composer
                    AnimatedVisibility(visible = replyingToMessage != null) {
                        replyingToMessage?.let { replyMsg ->
                            val replyOwner = if (replyMsg.senderId == currentUserId) {
                                "You"
                            } else {
                                replyMsg.senderName?.takeIf { it.isNotBlank() } ?: partnerName
                            }
                            ComposerContextBar(
                                title = "Replying to $replyOwner",
                                preview = replyMsg.content,
                                accentColor = MaterialTheme.colorScheme.primary,
                                onCancel = { viewModel.cancelReply() }
                            )
                        }
                    }

                    // Edit Banner above composer
                    AnimatedVisibility(visible = editingMessage != null) {
                        editingMessage?.let { editMsg ->
                            ComposerContextBar(
                                title = "Editing message",
                                preview = editMsg.content,
                                accentColor = MaterialTheme.colorScheme.tertiary,
                                onCancel = {
                                    viewModel.cancelEdit()
                                    messageText = ""
                                }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = messageText,
                            onValueChange = {
                                messageText = it
                                viewModel.onUserTyping(it)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(focusRequester),
                            interactionSource = composerInteractionSource,
                            placeholder = {
                                Text(if (editingMessage != null) "Edit message..." else "Message...")
                            },
                            leadingIcon = {
                                IconButton(
                                    onClick = {
                                        if (showEmojiPicker) {
                                            showEmojiPicker = false
                                            focusRequester.requestFocus()
                                            keyboardController?.show()
                                        } else {
                                            keyboardController?.hide()
                                            showEmojiPicker = true
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = if (showEmojiPicker) SoftKeyboardIcon else EmojiSmileyIcon,
                                        contentDescription = if (showEmojiPicker) "Switch to keyboard" else "Select emoji",
                                        tint = if (showEmojiPicker) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            },
                            shape = RoundedCornerShape(24.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                            ),
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Sentences,
                                imeAction = ImeAction.Send
                            ),
                            keyboardActions = KeyboardActions(
                                onSend = {
                                    if (messageText.isNotBlank()) {
                                        viewModel.sendMessage(messageText)
                                        messageText = ""
                                    }
                                }
                            ),
                            maxLines = 4
                        )

                        Spacer(modifier = Modifier.width(8.dp))

                        FilledIconButton(
                            onClick = {
                                if (messageText.isNotBlank()) {
                                    viewModel.sendMessage(messageText)
                                    messageText = ""
                                }
                            },
                            shape = CircleShape,
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.primary
                            ),
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = if (editingMessage != null) Icons.Default.Check else Icons.AutoMirrored.Filled.Send,
                                contentDescription = if (editingMessage != null) "Save edit" else "Send",
                                tint = MaterialTheme.colorScheme.onPrimary
                            )
                        }
                    }

                    AnimatedVisibility(visible = showEmojiPicker) {
                        EmojiPickerPanel(
                            onEmojiSelected = { emoji ->
                                val updated = messageText + emoji
                                messageText = updated
                                viewModel.onUserTyping(updated)
                            },
                            onBackspace = {
                                if (messageText.isNotEmpty()) {
                                    val updated = deleteLastGrapheme(messageText)
                                    messageText = updated
                                    viewModel.onUserTyping(updated)
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(260.dp)
                        )
                    }
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (messages.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No messages yet.\nSay hello to start the conversation! 👋",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    reverseLayout = false
                ) {
                    items(messages.size, key = { idx -> messages[idx].id }) { index ->
                        val message = messages[index]
                        val prevMessage = if (index > 0) messages[index - 1] else null
                        val showDateHeader = prevMessage == null || !isSameDay(prevMessage.createdAt, message.createdAt)

                        if (showDateHeader) {
                            DateSeparatorPill(formatDateHeader(message.createdAt))
                        }

                        val isSender = message.senderId == currentUserId || message.senderId == "current_user"
                        val isSelected = selectedMessage?.id == message.id

                        InteractiveMessageRow(
                            message = message,
                            isSender = isSender,
                            isGroup = isGroup,
                            isSelected = isSelected,
                            currentUserId = currentUserId,
                            onLongPress = {
                                if (!message.isDeleted) {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    viewModel.selectMessage(message)
                                }
                            },
                            onTap = {
                                if (selectedMessage != null && !message.isDeleted) {
                                    viewModel.selectMessage(message)
                                }
                            },
                            onSwipeReply = {
                                if (!message.isDeleted) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    viewModel.startReply(message)
                                }
                            },
                            onQuoteClick = { replyId ->
                                val targetIdx = messages.indexOfFirst { it.id == replyId }
                                if (targetIdx >= 0) {
                                    coroutineScope.launch {
                                        listState.animateScrollToItem(targetIdx)
                                    }
                                }
                            },
                            onReactionClick = { emoji ->
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                viewModel.reactToMessage(message, emoji)
                            },
                            onOpenMoreReactions = {
                                expandedReactionTargetMessage = message
                            }
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                }
            }
        }
    }

    // Delete Confirmation Dialog (Delete for everyone / Delete for me)
    deleteTargetMessage?.let { msg ->
        val isMine = msg.senderId == currentUserId || msg.senderId == "current_user"
        AlertDialog(
            onDismissRequest = { deleteTargetMessage = null },
            title = { Text("Delete message?") },
            text = {
                Text(
                    if (isMine && !msg.isDeleted) {
                        "Choose whether to delete this message just for yourself or for everyone in the chat."
                    } else {
                        "This message will be removed from your device."
                    }
                )
            },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    if (isMine && !msg.isDeleted) {
                        TextButton(
                            onClick = {
                                viewModel.deleteMessage(msg, deleteForEveryone = true)
                                deleteTargetMessage = null
                            }
                        ) {
                            Text("Delete for everyone", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    TextButton(
                        onClick = {
                            viewModel.deleteMessage(msg, deleteForEveryone = false)
                            deleteTargetMessage = null
                        }
                    ) {
                        Text("Delete for me", color = MaterialTheme.colorScheme.error)
                    }
                    TextButton(onClick = { deleteTargetMessage = null }) {
                        Text("Cancel")
                    }
                }
            }
        )
    }

    // Forward Message Bottom Sheet
    forwardingMessage?.let {
        ForwardMessageBottomSheet(
            conversations = allConversations.filter { it.id != conversationId },
            users = forwardUsers,
            onDismiss = { viewModel.cancelForward() },
            onSelectConversation = { conv ->
                viewModel.forwardToConversation(conv.id) {
                    coroutineScope.launch {
                        snackbarHostState.showSnackbar("Forwarded to ${conv.otherUserName.ifBlank { conv.name ?: "chat" }}")
                    }
                }
            },
            onSelectUser = { user ->
                viewModel.forwardToUser(user) {
                    coroutineScope.launch {
                        snackbarHostState.showSnackbar("Forwarded to ${user.name}")
                    }
                }
            }
        )
    }

    // Expanded Full Emoji Reaction Picker Sheet (opened via '+' on a selected message's reaction bar)
    expandedReactionTargetMessage?.let { targetMsg ->
        ModalBottomSheet(
            onDismissRequest = { expandedReactionTargetMessage = null },
            dragHandle = { BottomSheetDefaults.DragHandle() }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp)
            ) {
                Text(
                    text = "React with emoji",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
                EmojiPickerPanel(
                    onEmojiSelected = { emoji ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        viewModel.reactToMessage(targetMsg, emoji)
                        expandedReactionTargetMessage = null
                    },
                    onBackspace = null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(300.dp)
                )
            }
        }
    }

    // Group Info Sheet (members, rename, add/remove participants, leave group)
    val currentConv = conversation
    if (showGroupInfoSheet && currentConv != null && currentConv.isGroup) {
        GroupInfoBottomSheet(
            conversation = currentConv,
            members = groupMembers,
            allUsers = allUsers,
            currentUserId = currentUserId,
            onDismiss = { showGroupInfoSheet = false },
            onRenameGroup = { newName -> viewModel.renameGroup(newName) },
            onAddMembers = { ids -> viewModel.addGroupMembers(ids) },
            onRemoveMember = { memberId -> viewModel.removeGroupMember(memberId) },
            onLeaveGroup = {
                showGroupInfoSheet = false
                viewModel.leaveGroup {
                    onBackClick()
                }
            }
        )
    }
}

@Composable
fun ComposerContextBar(
    title: String,
    preview: String,
    accentColor: Color,
    onCancel: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(36.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(accentColor)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = accentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = preview,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(onClick = onCancel, modifier = Modifier.size(28.dp)) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "Cancel",
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun InteractiveMessageRow(
    message: MessageEntity,
    isSender: Boolean,
    isGroup: Boolean = false,
    isSelected: Boolean,
    currentUserId: String,
    onLongPress: () -> Unit,
    onTap: () -> Unit,
    onSwipeReply: () -> Unit,
    onQuoteClick: (String) -> Unit,
    onReactionClick: (String) -> Unit,
    onOpenMoreReactions: () -> Unit = {}
) {
    var dragOffsetX by remember(message.id) { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    val swipeThresholdPx = with(density) { 56.dp.toPx() }

    val rowBg = if (isSelected) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
    } else {
        Color.Transparent
    }

    val existingMyReactions = remember(message.reactionsJson, currentUserId) {
        try {
            val type = object : TypeToken<List<ReactionDto>>() {}.type
            val list: List<ReactionDto> = reactionsGson.fromJson(message.reactionsJson, type) ?: emptyList()
            list.filter { it.userId == currentUserId }.map { it.emoji }.toSet()
        } catch (e: Exception) {
            emptySet()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(rowBg)
            .combinedClickable(
                onClick = onTap,
                onLongClick = onLongPress
            )
            .draggable(
                orientation = Orientation.Horizontal,
                enabled = !message.isDeleted,
                state = rememberDraggableState { delta ->
                    val next = dragOffsetX + delta
                    dragOffsetX = next.coerceIn(0f, swipeThresholdPx * 1.25f)
                },
                onDragStopped = {
                    if (dragOffsetX >= swipeThresholdPx) {
                        onSwipeReply()
                    }
                    dragOffsetX = 0f
                }
            )
    ) {
        // Floating WhatsApp-style quick emoji reaction pill right on top of this selected message bubble
        AnimatedVisibility(
            visible = isSelected && !message.isDeleted,
            enter = slideInVertically(initialOffsetY = { it / 2 }) + fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(if (isSender) Alignment.End else Alignment.Start)
                .padding(horizontal = 4.dp, vertical = 4.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                tonalElevation = 8.dp,
                shadowElevation = 6.dp,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    QUICK_REACTIONS.forEach { emoji ->
                        val reacted = existingMyReactions.contains(emoji)
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(
                                    if (reacted) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                                    else Color.Transparent
                                )
                                .clickable { onReactionClick(emoji) }
                                .padding(4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(text = emoji, fontSize = 22.sp)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .clickable { onOpenMoreReactions() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "More reactions",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        Box(modifier = Modifier.fillMaxWidth()) {
            if (dragOffsetX > 12f) {
                Icon(
                    imageVector = WhatsAppReplyIcon,
                    contentDescription = "Reply",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 8.dp)
                        .size(20.dp)
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .offset { IntOffset(dragOffsetX.roundToInt(), 0) }
            ) {
                ModernMessageBubble(
                    message = message,
                    isSender = isSender,
                    isGroup = isGroup,
                    currentUserId = currentUserId,
                    onQuoteClick = onQuoteClick,
                    onReactionClick = onReactionClick
                )
            }
        }
    }
}

private val GROUP_SENDER_COLORS = listOf(
    Color(0xFF0288D1),
    Color(0xFF2E7D32),
    Color(0xFFD81B60),
    Color(0xFFE65100),
    Color(0xFF6A1B9A),
    Color(0xFF00897B)
)

@Composable
fun ModernMessageBubble(
    message: MessageEntity,
    isSender: Boolean,
    isGroup: Boolean = false,
    currentUserId: String,
    onQuoteClick: (String) -> Unit = {},
    onReactionClick: (String) -> Unit = {}
) {
    val bubbleShape = if (isSender) {
        RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomStart = 16.dp, bottomEnd = 4.dp)
    } else {
        RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomStart = 4.dp, bottomEnd = 16.dp)
    }

    val bubbleColor = when {
        message.isDeleted -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        isSender -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.surfaceVariant
    }

    val textColor = when {
        message.isDeleted -> MaterialTheme.colorScheme.onSurfaceVariant
        isSender -> MaterialTheme.colorScheme.onPrimary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    val timeColor = when {
        message.isDeleted -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
        isSender -> MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.75f)
        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
    }

    val parsedReactions: List<ReactionDto> = remember(message.reactionsJson) {
        try {
            val type = object : TypeToken<List<ReactionDto>>() {}.type
            reactionsGson.fromJson(message.reactionsJson, type) ?: emptyList()
        } catch (e: Exception) {
            emptyList()
        }
    }

    val groupedReactions = remember(parsedReactions) {
        parsedReactions.groupBy { it.emoji }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isSender) Alignment.End else Alignment.Start
    ) {
        Surface(
            color = bubbleColor,
            shape = bubbleShape,
            shadowElevation = if (message.isDeleted) 0.dp else 1.dp,
            modifier = Modifier.widthIn(min = 84.dp, max = 285.dp)
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                if (isGroup && !isSender && !message.isDeleted) {
                    val senderDisplay = message.senderName?.takeIf { it.isNotBlank() } ?: "Member"
                    val senderColor = remember(message.senderId) {
                        GROUP_SENDER_COLORS[(message.senderId.hashCode() and 0x7FFFFFFF) % GROUP_SENDER_COLORS.size]
                    }
                    Text(
                        text = senderDisplay,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = senderColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                }

                if (message.isForwarded && !message.isDeleted) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = WhatsAppForwardIcon,
                            contentDescription = "Forwarded",
                            tint = timeColor,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = "Forwarded",
                            fontSize = 11.sp,
                            fontStyle = FontStyle.Italic,
                            color = timeColor
                        )
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                }

                // Quoted Reply Block
                if (!message.isDeleted && !message.replyToId.isNullOrBlank() && !message.replyToContent.isNullOrBlank()) {
                    val quoteBg = if (isSender) Color.Black.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surface.copy(alpha = 0.75f)
                    val quoteAccent = if (isSender) Color(0xFF40FFCC) else MaterialTheme.colorScheme.primary
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(quoteBg)
                            .clickable { onQuoteClick(message.replyToId!!) }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height(30.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(quoteAccent)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = message.replyToSenderName ?: "Reply",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = quoteAccent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = message.replyToContent ?: "",
                                fontSize = 12.sp,
                                color = textColor.copy(alpha = 0.85f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                }

                Text(
                    text = if (message.isDeleted) "🚫 This message was deleted" else message.content,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontStyle = if (message.isDeleted) FontStyle.Italic else FontStyle.Normal
                    ),
                    color = textColor
                )

                Spacer(modifier = Modifier.height(3.dp))

                Row(
                    modifier = Modifier.align(Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (message.isEdited && !message.isDeleted) {
                        Text(
                            text = "Edited  ",
                            fontSize = 10.sp,
                            fontStyle = FontStyle.Italic,
                            color = timeColor
                        )
                    }
                    Text(
                        text = formatMessageTime(message.createdAt),
                        fontSize = 11.sp,
                        color = timeColor
                    )
                    if (isSender && !message.isDeleted) {
                        Spacer(modifier = Modifier.width(4.dp))
                        MessageStatusIndicator(
                            status = message.status,
                            isPending = message.isPendingSync,
                            tint = timeColor
                        )
                    }
                }
            }
        }

        // Reaction Pills below the bubble
        if (groupedReactions.isNotEmpty() && !message.isDeleted) {
            Row(
                modifier = Modifier.padding(top = 2.dp, start = 4.dp, end = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                groupedReactions.forEach { (emoji, list) ->
                    val reactedByMe = list.any { it.userId == currentUserId }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (reactedByMe) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                        border = BorderStroke(
                            1.dp,
                            if (reactedByMe) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                        ),
                        shadowElevation = 1.dp,
                        modifier = Modifier.clickable { onReactionClick(emoji) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(text = emoji, fontSize = 13.sp)
                            if (list.size > 1) {
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = list.size.toString(),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ForwardMessageBottomSheet(
    conversations: List<ConversationEntity>,
    users: List<UserDto>,
    onDismiss: () -> Unit,
    onSelectConversation: (ConversationEntity) -> Unit,
    onSelectUser: (UserDto) -> Unit
) {
    val existingUserIds = remember(conversations) {
        conversations.filter { !it.isGroup && it.otherUserId.isNotBlank() }.map { it.otherUserId }.toSet()
    }
    val additionalUsers = remember(users, existingUserIds) {
        users.filter { !existingUserIds.contains(it.id) }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 28.dp)
        ) {
            Text(
                text = "Forward to...",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
            )

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
            ) {
                items(conversations.size, key = { idx -> "conv_${conversations[idx].id}" }) { idx ->
                    val conv = conversations[idx]
                    val name = if (conv.isGroup) (conv.name?.ifBlank { "Group Chat" } ?: "Group Chat") else conv.otherUserName.ifBlank { conv.name ?: "Chat" }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectConversation(conv) }
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            if (conv.isGroup) {
                                Icon(
                                    imageVector = GroupUsersIcon,
                                    contentDescription = "Group",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(22.dp)
                                )
                            } else {
                                Text(
                                    text = name.firstOrNull()?.uppercaseChar()?.toString() ?: "P",
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(14.dp))
                        Column {
                            Text(name, fontWeight = FontWeight.SemiBold)
                            if (conv.isGroup) {
                                val count = conv.participantIds.split(",").count { it.isNotBlank() }
                                Text(
                                    text = "Group · $count members",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else if (conv.otherUserPhone.isNotBlank()) {
                                Text(
                                    text = conv.otherUserPhone,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    HorizontalDivider(modifier = Modifier.padding(start = 76.dp))
                }

                items(additionalUsers.size, key = { idx -> "user_${additionalUsers[idx].id}" }) { idx ->
                    val user = additionalUsers[idx]
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectUser(user) }
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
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
                        Spacer(modifier = Modifier.width(14.dp))
                        Column {
                            Text(user.name, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = "📱 ${user.phoneNumber}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    HorizontalDivider(modifier = Modifier.padding(start = 76.dp))
                }
            }
        }
    }
}

@Composable
fun MessageStatusIndicator(
    status: String,
    isPending: Boolean,
    tint: Color,
    readColor: Color = Color(0xFF40FFCC)
) {
    if (isPending || status == "PENDING") {
        Text("🕒", fontSize = 10.sp)
    } else if (status == "READ") {
        Box(modifier = Modifier.width(22.dp), contentAlignment = Alignment.CenterStart) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = "Seen",
                tint = readColor,
                modifier = Modifier.size(14.dp)
            )
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = null,
                tint = readColor,
                modifier = Modifier
                    .size(14.dp)
                    .offset(x = 6.dp)
            )
        }
    } else if (status == "DELIVERED") {
        Box(modifier = Modifier.width(22.dp), contentAlignment = Alignment.CenterStart) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = "Delivered",
                tint = tint,
                modifier = Modifier.size(14.dp)
            )
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = null,
                tint = tint,
                modifier = Modifier
                    .size(14.dp)
                    .offset(x = 6.dp)
            )
        }
    } else {
        Icon(
            imageVector = Icons.Default.Check,
            contentDescription = "Sent",
            tint = tint,
            modifier = Modifier.size(14.dp)
        )
    }
}

@Composable
fun DateSeparatorPill(label: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
            shape = RoundedCornerShape(12.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
            )
        }
    }
}

fun isSameDay(ts1: Long, ts2: Long): Boolean {
    if (ts1 <= 0 || ts2 <= 0) return false
    val c1 = Calendar.getInstance().apply { timeInMillis = ts1 }
    val c2 = Calendar.getInstance().apply { timeInMillis = ts2 }
    return c1.get(Calendar.YEAR) == c2.get(Calendar.YEAR) &&
        c1.get(Calendar.DAY_OF_YEAR) == c2.get(Calendar.DAY_OF_YEAR)
}

fun formatDateHeader(timestamp: Long): String {
    if (timestamp <= 0) return ""
    val now = Calendar.getInstance()
    val target = Calendar.getInstance().apply { timeInMillis = timestamp }
    val yesterday = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
    return when {
        now.get(Calendar.YEAR) == target.get(Calendar.YEAR) &&
            now.get(Calendar.DAY_OF_YEAR) == target.get(Calendar.DAY_OF_YEAR) -> "Today"
        yesterday.get(Calendar.YEAR) == target.get(Calendar.YEAR) &&
            yesterday.get(Calendar.DAY_OF_YEAR) == target.get(Calendar.DAY_OF_YEAR) -> "Yesterday"
        else -> SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(timestamp))
    }
}

fun formatMessageTime(timestamp: Long): String {
    if (timestamp <= 0) return ""
    return SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(timestamp))
}
