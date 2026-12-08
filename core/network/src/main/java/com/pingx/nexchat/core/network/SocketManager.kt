package com.pingx.nexchat.core.network

import android.util.Log
import io.socket.client.Ack
import io.socket.client.IO
import io.socket.client.Socket
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SocketManager @Inject constructor() {

    private var socket: Socket? = null
    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected

    private var currentToken: String? = null
    private var activeConversationId: String? = null

    // Persisted listener references so they survive socket creation/reconnection
    private var onNewMessageListener: ((String) -> Unit)? = null
    private var onMessageStatusUpdateListener: ((String, String, String) -> Unit)? = null
    private var onMessagesReadListener: ((String, String) -> Unit)? = null
    private var onMessageReactionUpdateListener: ((String, String, String) -> Unit)? = null
    private var onMessageEditedListener: ((String, String, String) -> Unit)? = null
    private var onMessageDeletedListener: ((String, String) -> Unit)? = null
    private var onConversationDeletedListener: ((String) -> Unit)? = null
    private var onGroupUpdatedListener: ((String) -> Unit)? = null
    private var onTypingListener: ((String, String, String?, Boolean) -> Unit)? = null
    private var onUserStatusChangeListener: ((String, Boolean) -> Unit)? = null
    private var onConnectedListener: (() -> Unit)? = null

    @Synchronized
    fun connect(token: String) {
        if (token.isBlank()) return

        if (currentToken == token && socket != null) {
            if (socket?.connected() == false) {
                socket?.connect()
            }
            return
        }

        currentToken = token

        try {
            socket?.off()
            socket?.disconnect()

            val options = IO.Options().apply {
                auth = mapOf("token" to token)
                reconnection = true
                reconnectionAttempts = Int.MAX_VALUE
                reconnectionDelay = 1000
                reconnectionDelayMax = 5000
                timeout = 20000
            }

            // Using local Wi-Fi host IP for real physical device and emulator support
            socket = IO.socket("http://192.168.5.57:3000", options)
            attachListeners()
            socket?.connect()
        } catch (e: Exception) {
            Log.e("SocketManager", "Failed to initialize socket", e)
        }
    }

    private fun attachListeners() {
        val s = socket ?: return
        s.off()

        s.on(Socket.EVENT_CONNECT) {
            Log.d("SocketManager", "Socket connected successfully")
            _isConnected.value = true

            activeConversationId?.let { convId ->
                s.emit("join_conversation", convId)
                val readPayload = JSONObject().apply { put("conversationId", convId) }
                s.emit("mark_read", readPayload)
                Log.d("SocketManager", "Joined/re-joined conversation room: $convId")
            }

            onConnectedListener?.invoke()
        }

        s.on(Socket.EVENT_DISCONNECT) {
            Log.d("SocketManager", "Socket disconnected")
            _isConnected.value = false
        }

        s.on(Socket.EVENT_CONNECT_ERROR) { args ->
            Log.e("SocketManager", "Socket connection error: ${args.firstOrNull()}")
            _isConnected.value = false
        }

        s.on("receive_message") { args ->
            if (args.isNotEmpty()) {
                onNewMessageListener?.invoke(args[0].toString())
            }
        }

        s.on("message_status_update") { args ->
            if (args.isNotEmpty()) {
                try {
                    val obj = if (args[0] is JSONObject) args[0] as JSONObject else JSONObject(args[0].toString())
                    onMessageStatusUpdateListener?.invoke(
                        obj.optString("messageId"),
                        obj.optString("conversationId"),
                        obj.optString("status")
                    )
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }

        s.on("messages_read") { args ->
            if (args.isNotEmpty()) {
                try {
                    val obj = if (args[0] is JSONObject) args[0] as JSONObject else JSONObject(args[0].toString())
                    onMessagesReadListener?.invoke(
                        obj.optString("conversationId"),
                        obj.optString("readBy")
                    )
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }

        s.on("message_reaction_update") { args ->
            if (args.isNotEmpty()) {
                try {
                    val obj = if (args[0] is JSONObject) args[0] as JSONObject else JSONObject(args[0].toString())
                    val msgId = obj.optString("messageId")
                    val convId = obj.optString("conversationId")
                    val reactionsJson = obj.optJSONArray("reactions")?.toString() ?: "[]"
                    onMessageReactionUpdateListener?.invoke(msgId, convId, reactionsJson)
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }

        s.on("message_edited") { args ->
            if (args.isNotEmpty()) {
                try {
                    val obj = if (args[0] is JSONObject) args[0] as JSONObject else JSONObject(args[0].toString())
                    onMessageEditedListener?.invoke(
                        obj.optString("messageId"),
                        obj.optString("conversationId"),
                        obj.optString("newContent")
                    )
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }

        s.on("message_deleted") { args ->
            if (args.isNotEmpty()) {
                try {
                    val obj = if (args[0] is JSONObject) args[0] as JSONObject else JSONObject(args[0].toString())
                    if (obj.optBoolean("deleteForEveryone", false)) {
                        onMessageDeletedListener?.invoke(
                            obj.optString("messageId"),
                            obj.optString("conversationId")
                        )
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }

        s.on("conversation_deleted") { args ->
            if (args.isNotEmpty()) {
                try {
                    val obj = if (args[0] is JSONObject) args[0] as JSONObject else JSONObject(args[0].toString())
                    val convId = obj.optString("conversationId")
                    if (convId.isNotBlank()) {
                        onConversationDeletedListener?.invoke(convId)
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }

        s.on("conversation_created") { args ->
            if (args.isNotEmpty()) {
                onGroupUpdatedListener?.invoke(args[0].toString())
            }
        }

        s.on("group_updated") { args ->
            if (args.isNotEmpty()) {
                onGroupUpdatedListener?.invoke(args[0].toString())
            }
        }

        s.on("typing_start") { args ->
            if (args.isNotEmpty()) {
                try {
                    val obj = if (args[0] is JSONObject) args[0] as JSONObject else JSONObject(args[0].toString())
                    val userName = obj.optString("userName").takeIf { it.isNotBlank() }
                    onTypingListener?.invoke(obj.optString("conversationId"), obj.optString("userId"), userName, true)
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }

        s.on("typing_stop") { args ->
            if (args.isNotEmpty()) {
                try {
                    val obj = if (args[0] is JSONObject) args[0] as JSONObject else JSONObject(args[0].toString())
                    val userName = obj.optString("userName").takeIf { it.isNotBlank() }
                    onTypingListener?.invoke(obj.optString("conversationId"), obj.optString("userId"), userName, false)
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }

        s.on("user_online") { args ->
            if (args.isNotEmpty()) {
                try {
                    val obj = if (args[0] is JSONObject) args[0] as JSONObject else JSONObject(args[0].toString())
                    onUserStatusChangeListener?.invoke(obj.optString("userId"), true)
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }

        s.on("user_offline") { args ->
            if (args.isNotEmpty()) {
                try {
                    val obj = if (args[0] is JSONObject) args[0] as JSONObject else JSONObject(args[0].toString())
                    onUserStatusChangeListener?.invoke(obj.optString("userId"), false)
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }
    }

    @Synchronized
    fun disconnect() {
        try {
            socket?.off()
            socket?.disconnect()
            socket = null
            currentToken = null
            activeConversationId = null
            _isConnected.value = false
        } catch (e: Exception) {
            Log.e("SocketManager", "Error during disconnect", e)
        }
    }

    fun joinConversation(conversationId: String) {
        if (conversationId.isNotBlank()) {
            activeConversationId = conversationId
            if (socket?.connected() == true) {
                socket?.emit("join_conversation", conversationId)
            }
        }
    }

    fun leaveConversation(conversationId: String) {
        if (conversationId.isNotBlank()) {
            if (activeConversationId == conversationId) {
                activeConversationId = null
            }
            if (socket?.connected() == true) {
                socket?.emit("leave_conversation", conversationId)
            }
        }
    }

    fun sendTyping(conversationId: String, isTyping: Boolean) {
        if (conversationId.isBlank() || socket?.connected() != true) return
        val event = if (isTyping) "typing_start" else "typing_stop"
        val payload = JSONObject().apply {
            put("conversationId", conversationId)
        }
        socket?.emit(event, payload)
    }

    fun sendDeliveredReceipt(messageId: String, conversationId: String, senderId: String) {
        if (messageId.isBlank() || socket?.connected() != true) return
        val payload = JSONObject().apply {
            put("messageId", messageId)
            put("conversationId", conversationId)
            put("senderId", senderId)
        }
        socket?.emit("message_delivered", payload)
    }

    fun sendMarkRead(conversationId: String) {
        if (conversationId.isBlank() || socket?.connected() != true) return
        val payload = JSONObject().apply {
            put("conversationId", conversationId)
        }
        socket?.emit("mark_read", payload)
    }

    fun sendReaction(messageId: String, conversationId: String, emoji: String) {
        if (messageId.isBlank() || conversationId.isBlank() || emoji.isBlank()) return
        val payload = JSONObject().apply {
            put("messageId", messageId)
            put("conversationId", conversationId)
            put("emoji", emoji)
        }
        socket?.emit("react_message", payload)
    }

    fun sendEditMessage(messageId: String, conversationId: String, newContent: String) {
        if (messageId.isBlank() || conversationId.isBlank() || newContent.isBlank()) return
        val payload = JSONObject().apply {
            put("messageId", messageId)
            put("conversationId", conversationId)
            put("newContent", newContent)
        }
        socket?.emit("edit_message", payload)
    }

    fun sendDeleteMessage(messageId: String, conversationId: String, deleteForEveryone: Boolean) {
        if (messageId.isBlank() || conversationId.isBlank()) return
        val payload = JSONObject().apply {
            put("messageId", messageId)
            put("conversationId", conversationId)
            put("deleteForEveryone", deleteForEveryone)
        }
        socket?.emit("delete_message", payload)
    }

    fun onConnected(listener: () -> Unit) {
        onConnectedListener = listener
    }

    fun onNewMessage(listener: (String) -> Unit) {
        onNewMessageListener = listener
    }

    fun onMessageStatusUpdate(listener: (messageId: String, conversationId: String, status: String) -> Unit) {
        onMessageStatusUpdateListener = listener
    }

    fun onMessagesRead(listener: (conversationId: String, readBy: String) -> Unit) {
        onMessagesReadListener = listener
    }

    fun onMessageReactionUpdate(listener: (messageId: String, conversationId: String, reactionsJson: String) -> Unit) {
        onMessageReactionUpdateListener = listener
    }

    fun onMessageEdited(listener: (messageId: String, conversationId: String, newContent: String) -> Unit) {
        onMessageEditedListener = listener
    }

    fun onMessageDeleted(listener: (messageId: String, conversationId: String) -> Unit) {
        onMessageDeletedListener = listener
    }

    fun onConversationDeleted(listener: (conversationId: String) -> Unit) {
        onConversationDeletedListener = listener
    }

    fun onGroupUpdated(listener: (conversationJson: String) -> Unit) {
        onGroupUpdatedListener = listener
    }

    fun onTyping(listener: (conversationId: String, userId: String, userName: String?, isTyping: Boolean) -> Unit) {
        onTypingListener = listener
    }

    fun onUserStatusChange(listener: (userId: String, isOnline: Boolean) -> Unit) {
        onUserStatusChangeListener = listener
    }

    fun sendMessageEvent(
        conversationId: String,
        content: String,
        tempId: String? = null,
        replyToId: String? = null,
        replyToContent: String? = null,
        replyToSenderName: String? = null,
        replyToSenderId: String? = null,
        isForwarded: Boolean = false,
        onAck: ((String) -> Unit)? = null
    ) {
        val payload = JSONObject().apply {
            put("conversationId", conversationId)
            put("content", content)
            put("messageType", "TEXT")
            put("isForwarded", isForwarded)
            if (tempId != null) put("tempId", tempId)
            if (replyToId != null) put("replyToId", replyToId)
            if (replyToContent != null) put("replyToContent", replyToContent)
            if (replyToSenderName != null) put("replyToSenderName", replyToSenderName)
            if (replyToSenderId != null) put("replyToSenderId", replyToSenderId)
        }
        if (onAck != null) {
            socket?.emit("send_message", payload, Ack { args ->
                if (args.isNotEmpty()) {
                    onAck(args[0].toString())
                }
            })
        } else {
            socket?.emit("send_message", payload)
        }
    }

    fun getSocket(): Socket? = socket
}
