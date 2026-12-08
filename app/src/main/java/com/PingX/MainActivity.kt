package com.PingX

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import com.pingx.nexchat.core.designsystem.theme.NexChatTheme
import com.pingx.nexchat.feature.authentication.LoginScreen
import com.pingx.nexchat.feature.authentication.SetUserNameScreen
import com.pingx.nexchat.feature.authentication.repository.AuthRepository
import com.pingx.nexchat.feature.conversations.ChatListScreen
import com.pingx.nexchat.feature.conversations.ChatScreen
import com.pingx.nexchat.feature.conversations.InAppNotificationBannerHost
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var authRepository: AuthRepository

    private var deepLinkConversationId by mutableStateOf<String?>(null)

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        requestNotificationPermissionIfNeeded()
        deepLinkConversationId = intent?.getStringExtra("conversationId")

        setContent {
            NexChatTheme {
                val initialStack = when {
                    !authRepository.isLoggedIn() -> listOf(Screen.Login)
                    !authRepository.isProfileComplete() -> listOf(Screen.SetUserName)
                    !deepLinkConversationId.isNullOrBlank() -> listOf(
                        Screen.ChatList,
                        Screen.Chat(deepLinkConversationId!!)
                    )
                    else -> listOf(Screen.ChatList)
                }

                val backStack = rememberSaveable(saver = ScreenStackSaver) {
                    mutableStateListOf<Screen>().apply { addAll(initialStack) }
                }
                val saveableStateHolder = rememberSaveableStateHolder()
                var isForwardNavigation by remember { mutableStateOf(true) }
                val currentScreen = backStack.lastOrNull() ?: Screen.ChatList

                fun pushScreen(target: Screen) {
                    if (backStack.lastOrNull() == target) return
                    isForwardNavigation = true
                    if (target is Screen.Chat && !backStack.contains(Screen.ChatList)) {
                        backStack.clear()
                        backStack.add(Screen.ChatList)
                    }
                    backStack.remove(target)
                    backStack.add(target)
                }

                fun replaceRoot(root: Screen) {
                    isForwardNavigation = true
                    backStack.clear()
                    backStack.add(root)
                }

                fun popBack() {
                    if (backStack.size > 1) {
                        isForwardNavigation = false
                        val removed = backStack.removeAt(backStack.lastIndex)
                        if (removed is Screen.Chat) {
                            saveableStateHolder.removeState(removed.toRoute())
                        }
                    }
                }

                // Handle system Back button by popping navigation history before exiting the app
                BackHandler(enabled = backStack.size > 1) {
                    popBack()
                }

                // Handle tapping a system notification while the app is already open
                LaunchedEffect(deepLinkConversationId) {
                    val targetId = deepLinkConversationId
                    if (!targetId.isNullOrBlank() && authRepository.isLoggedIn()) {
                        if (authRepository.isProfileComplete()) {
                            pushScreen(Screen.Chat(targetId))
                        }
                        deepLinkConversationId = null
                    }
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    AnimatedContent(
                        targetState = currentScreen,
                        transitionSpec = {
                            val durationMs = 220
                            if (isForwardNavigation) {
                                (slideInHorizontally(tween(durationMs)) { it } + fadeIn(tween(durationMs)))
                                    .togetherWith(
                                        slideOutHorizontally(tween(durationMs)) { -it / 4 } + fadeOut(tween(durationMs))
                                    )
                            } else {
                                (slideInHorizontally(tween(durationMs)) { -it / 4 } + fadeIn(tween(durationMs)))
                                    .togetherWith(
                                        slideOutHorizontally(tween(durationMs)) { it } + fadeOut(tween(durationMs))
                                    )
                            }
                        },
                        contentKey = { it.toRoute() },
                        label = "ScreenNavigation"
                    ) { screen ->
                        saveableStateHolder.SaveableStateProvider(key = screen.toRoute()) {
                            when (screen) {
                                is Screen.Login -> {
                                    LoginScreen(
                                        onLoginSuccess = {
                                            replaceRoot(
                                                if (authRepository.isProfileComplete()) {
                                                    Screen.ChatList
                                                } else {
                                                    Screen.SetUserName
                                                }
                                            )
                                        }
                                    )
                                }
                                is Screen.SetUserName -> {
                                    SetUserNameScreen(
                                        onProfileSetupComplete = {
                                            replaceRoot(Screen.ChatList)
                                        }
                                    )
                                }
                                is Screen.ChatList -> {
                                    ChatListScreen(
                                        onChatClick = { convId -> pushScreen(Screen.Chat(convId)) },
                                        onLogoutClick = { replaceRoot(Screen.Login) }
                                    )
                                }
                                is Screen.Chat -> {
                                    ChatScreen(
                                        conversationId = screen.conversationId,
                                        onBackClick = { popBack() }
                                    )
                                }
                            }
                        }
                    }

                    if (authRepository.isLoggedIn() && currentScreen !is Screen.Login && currentScreen !is Screen.SetUserName) {
                        InAppNotificationBannerHost(
                            onOpenConversation = { convId ->
                                pushScreen(Screen.Chat(convId))
                            }
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val convId = intent.getStringExtra("conversationId")
        if (!convId.isNullOrBlank()) {
            deepLinkConversationId = convId
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}

sealed class Screen {
    object Login : Screen()
    object SetUserName : Screen()
    object ChatList : Screen()
    data class Chat(val conversationId: String) : Screen()

    fun toRoute(): String = when (this) {
        Login -> "login"
        SetUserName -> "set_username"
        ChatList -> "chat_list"
        is Chat -> "chat:$conversationId"
    }

    companion object {
        fun fromRoute(route: String): Screen? = when {
            route == "login" -> Login
            route == "set_username" -> SetUserName
            route == "chat_list" -> ChatList
            route.startsWith("chat:") -> Chat(route.removePrefix("chat:"))
            else -> null
        }
    }
}

private val ScreenStackSaver = listSaver<SnapshotStateList<Screen>, String>(
    save = { list -> list.map { it.toRoute() } },
    restore = { saved ->
        mutableStateListOf<Screen>().apply {
            addAll(saved.mapNotNull { Screen.fromRoute(it) }.ifEmpty { listOf(Screen.ChatList) })
        }
    }
)
