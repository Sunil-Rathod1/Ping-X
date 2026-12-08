---
name: chat-app-development
description: Comprehensive expert guidelines, architectural patterns, and step-by-step procedures for building, scaling, and debugging real-time Android chat applications (Jetpack Compose, Room, Socket.IO, Retrofit, Notifications).
---

# Real-Time Chat App Development Skill

This skill documents the exact architecture, Socket.IO contracts, offline-first Room patterns, and debugging rules used in **NexChat (PingX)**.

---

## 1. Core Architecture Principles

### 1.1 Single Source of Truth (SSOT) & Sequenced Writes
- The local Room database (`NexChatDatabase`) is the single source of truth for the UI layer.
- ViewModels expose `StateFlow` backed by Room DAOs (`ConversationDao`, `MessageDao`).
- All Room message/conversation writes and status updates inside `ChatRepositoryImpl` **must run under a `Mutex` (`dbMutex`)** so concurrent Socket.IO events (`receive_message`, `message_status_update`, `messages_read`) never race ahead of message insertion.
- Never downgrade a message's status once it reaches `READ` (`WHERE id = :messageId AND status != 'READ'`).

### 1.2 Optimistic Outbox Pattern & Deduplication
When a user sends a message:
1. **Generate Local ID**: Create a unique `tempId` (`temp_<timestamp>_<rand>`).
2. **Instant Local Insert**: Insert `MessageEntity` into Room with `status = "PENDING"` and `isPendingSync = true`, and immediately update `ConversationEntity` preview.
3. **Emit via Socket.IO with ACK**: Transmit `{ conversationId, content, messageType, tempId }` with an `Ack` callback.
4. **Reconciliation & Fallback**:
   - On Socket `Ack` or `receive_message`: delete any local row matching `tempId` (or matching pending content for `currentUserId`), insert the confirmed server `MessageEntity` (`isPendingSync = false`), and add `id` to `processedMessageIds`.
   - Safety fallback: if the `tempId` row is still `isPendingSync = true` after 3 seconds (or on socket reconnect via `flushPendingMessages()`), send via `POST /api/messages`.

### 1.3 Persistent Socket Listeners (`SocketManager`)
- Store event callbacks as fields inside `SocketManager` and re-attach them via `attachListeners()` whenever a `Socket` instance is created.
- In `connect(token)`, if a `Socket` already exists for the same token, **do not** disconnect and recreate it while it is connecting or connected—otherwise listeners and in-flight handshakes are dropped.
- On `Socket.EVENT_CONNECT`, automatically re-emit `join_conversation` and `mark_read` for `activeConversationId`, and flush any pending outbox messages.

---

## 2. Message State Machine

Every outgoing message transitions deterministically:
```
[PENDING (🕒 Clock)]
         │ (Socket Ack / POST /messages)
         ▼
  [SENT (✓ Single Check)]
         │ (message_delivered -> message_status_update)
         ▼
[DELIVERED (✓✓ Double Check)]
         │ (mark_read -> messages_read)
         ▼
   [READ (✓✓ Bright Aqua/Blue Check)]
```

---

## 3. Real-Time Socket.IO Protocol

Canonical Socket.IO events implemented between `SocketManager.kt` and `backend/src/sockets/chat.socket.ts`:

| Event | Direction | Payload | Responsibility |
|---|---|---|---|
| `join_conversation` | Client ➔ Server | `conversationId: string` | Join room for active chat |
| `leave_conversation` | Client ➔ Server | `conversationId: string` | Leave room when chat closes/pauses |
| `send_message` | Client ➔ Server (+ Ack) | `{ conversationId, content, messageType, tempId, replyToId?, replyToContent?, replyToSenderName?, isForwarded? }` | Send message (supports quote reply & forwarding); server invokes `Ack(formatted)` immediately |
| `receive_message` | Server ➔ Client | `{ id, tempId, conversationId, senderId, content, ..., replyToId, isEdited, isDeleted, isForwarded, reactions }` | Broadcast to conversation room and all participants' personal rooms |
| `react_message` | Client ➔ Server | `{ messageId, conversationId, emoji }` | Toggle/update emoji reaction for `userId` |
| `message_reaction_update` | Server ➔ Client | `{ messageId, conversationId, reactions }` | Broadcast updated reaction list to room and participants |
| `edit_message` / `message_edited` | Bidirectional | `{ messageId, conversationId, newContent }` | Edit sender's message in real time (`isEdited = true`) |
| `delete_message` / `message_deleted` | Bidirectional | `{ messageId, conversationId, deleteForEveryone }` | Soft-delete for everyone (`isDeleted = true`) or hide per user (`deletedFor`) |
| `message_delivered` | Client ➔ Server | `{ messageId, conversationId, senderId }` | Sent when recipient receives message while chat is not open |
| `message_status_update` | Server ➔ Client | `{ messageId, conversationId, status }` | Updates sender's tick from `SENT` to `DELIVERED` |
| `mark_read` | Client ➔ Server | `{ conversationId }` | Sent when recipient views the chat (`ON_RESUME` / `joinConversation`) |
| `messages_read` | Server ➔ Client | `{ conversationId, readBy }` | Emitted to room and participants' personal rooms to turn ticks to `READ` |
| `typing_start` / `typing_stop` | Bidirectional | `{ conversationId, userId? }` | Broadcast to room and participants' personal rooms |
| `user_online` / `user_offline` | Server ➔ Client | `{ userId, lastSeen? }` | Instant online/offline presence updates in Room |

---

## 4. Jetpack Compose & Lifecycle Best Practices

1. **Visibility Lifecycle for Read Receipts & Notifications**:
   - When `MainActivity` switches screens without a `NavHost`, ViewModels remain scoped to the `Activity`. Always use a `DisposableEffect` + `LifecycleEventObserver` in `ChatScreen` (`ON_RESUME` ➔ `onChatVisible`, `ON_PAUSE` / `onDispose` ➔ `onChatHidden`) so `activeConversationId` is cleared whenever navigating back or backgrounding the app.
2. **Notifications**:
   - Suppress notifications only when `isChatOpen` (`activeConversationId == conversationId`) is true.
   - Otherwise emit both an `InAppNotification` (floating top banner) and an Android `NotificationCompat` heads-up notification (`singleTop` + `onNewIntent` deep linking).
3. **Scroll & Keyboard UX**:
   - Jump instantly (`scrollToItem`) on initial load, `animateScrollToItem` on new messages, and scroll to the latest message when `WindowInsets.ime` opens.
   - Use `Modifier.imePadding()` and `ImeAction.Send` on the chat input bar.
4. **Build Cache Note (Windows / Multi-Module Hilt)**:
   - If a Gradle build is interrupted and a library module's incremental `.transforms` cache drops Hilt-generated `*ViewModel_HiltModules*` DEX files (causing `NoClassDefFoundError` at launch), run `./gradlew clean :app:assembleDebug`.
