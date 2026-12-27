package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.credentials.CredentialManager
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.auth.attemptAutoSignIn
import com.example.auth.signOut
import com.example.data.local.PreferencesManager
import com.example.data.repository.CallLogRepository
import com.example.data.repository.ChatRepository
import com.example.data.repository.FriendsRepository
import com.example.data.repository.GroupsRepository
import com.example.media.VoiceNoteManager
import com.example.model.VisualMode
import com.example.notifications.ActiveChatTracker
import com.example.notifications.WyzeMessagingService
import com.example.notifications.WyzeNotificationHelper
import com.example.security.AppLockManager
import com.example.ui.WyzeChatApp
import com.example.ui.components.DynamicWyzeBackground
import com.example.ui.components.KlyroSplashOverlay
import com.example.ui.components.LocalVisualMode
import com.example.ui.screens.AppLockScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.state.ChatViewModel
import com.example.ui.theme.WyzeTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth

class MainActivity : FragmentActivity() {
    private val pendingConversationId = mutableStateOf<String?>(null)
    private val pendingIsGroup = mutableStateOf(false)
    private val pendingCallAction = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WyzeNotificationHelper.ensureChannelsAndCleanLegacy(this)
        handleNotificationIntent(intent)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        setContent {
            var showSplash by remember { mutableStateOf(true) }
            WyzeTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    WyzeRoot(
                        activity = this@MainActivity,
                        pendingConversationId = pendingConversationId.value,
                        pendingIsGroup = pendingIsGroup.value,
                        pendingCallAction = pendingCallAction.value,
                        onPendingConversationConsumed = {
                            pendingConversationId.value = null
                            pendingIsGroup.value = false
                        },
                        onPendingCallActionConsumed = {
                            pendingCallAction.value = null
                        }
                    )
                    if (showSplash) {
                        KlyroSplashOverlay(onFinished = { showSplash = false })
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotificationIntent(intent)
    }

    private fun handleNotificationIntent(intent: Intent?) {
        val callAction = intent?.getStringExtra(WyzeNotificationHelper.EXTRA_CALL_ACTION)
        if (!callAction.isNullOrBlank()) {
            pendingCallAction.value = callAction
        }
        val convId = intent?.getStringExtra(WyzeNotificationHelper.EXTRA_CONVERSATION_ID)
        if (!convId.isNullOrBlank()) {
            pendingIsGroup.value = intent.getBooleanExtra(WyzeNotificationHelper.EXTRA_IS_GROUP, false)
            pendingConversationId.value = convId
        }
    }
}

@Composable
private fun WyzeRoot(
    activity: FragmentActivity,
    pendingConversationId: String?,
    pendingIsGroup: Boolean,
    pendingCallAction: String?,
    onPendingConversationConsumed: () -> Unit,
    onPendingCallActionConsumed: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val preferences = remember(context) { PreferencesManager(context.applicationContext) }
    val globalVisualMode by preferences.visualMode.collectAsStateWithLifecycle(initialValue = VisualMode.BALANCED)
    val appLockEnabled by preferences.appLockEnabled.collectAsStateWithLifecycle(initialValue = false)
    val messageSoundEnabled by preferences.messageSoundEnabled.collectAsStateWithLifecycle(initialValue = true)
    val callRingtoneEnabled by preferences.callRingtoneEnabled.collectAsStateWithLifecycle(initialValue = true)

    LaunchedEffect(messageSoundEnabled) {
        ActiveChatTracker.setMessageSoundEnabled(messageSoundEnabled)
    }
    LaunchedEffect(callRingtoneEnabled) {
        ActiveChatTracker.setCallRingtoneEnabled(callRingtoneEnabled)
    }

    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }
    var isLocked by remember { mutableStateOf(false) }
    var lockError by remember { mutableStateOf<String?>(null) }
    var didColdLockCheck by remember { mutableStateOf(false) }
    var backgroundedAtMs by remember { mutableLongStateOf(0L) }
    var onForegroundSignal by remember { mutableStateOf<(Boolean) -> Unit>({}) }

    // Cold-start lock check once preferences emit
    LaunchedEffect(appLockEnabled, currentUser != null) {
        if (!didColdLockCheck && appLockEnabled && currentUser != null) {
            didColdLockCheck = true
            isLocked = true
        }
    }

    // Track foreground/background for online presence, notifications, and App Lock
    DisposableEffect(lifecycleOwner, appLockEnabled, currentUser != null) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    ActiveChatTracker.setAppForeground(true)
                    onForegroundSignal(true)
                    val awayMs = if (backgroundedAtMs > 0L) System.currentTimeMillis() - backgroundedAtMs else 0L
                    backgroundedAtMs = 0L
                    if (AppLockManager.suppressNextBackgroundLock) {
                        AppLockManager.suppressNextBackgroundLock = false
                    } else if (appLockEnabled && currentUser != null && awayMs >= 1500L) {
                        lockError = null
                        isLocked = true
                    }
                }

                Lifecycle.Event.ON_STOP -> {
                    ActiveChatTracker.setAppForeground(false)
                    backgroundedAtMs = System.currentTimeMillis()
                    onForegroundSignal(false)
                }

                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Automatically open Biometric / Phone Lock prompt when locked
    LaunchedEffect(isLocked) {
        if (isLocked && appLockEnabled) {
            lockError = null
            AppLockManager.promptUnlock(
                activity = activity,
                onSuccess = {
                    isLocked = false
                    lockError = null
                },
                onFailure = { msg -> lockError = msg }
            )
        }
    }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    LaunchedEffect(currentUser?.uid) {
        if (currentUser != null) {
            WyzeMessagingService.syncCurrentFcmToken(context.applicationContext)
        }
    }

    LaunchedEffect(Unit) {
        if (currentUser == null) {
            attemptAutoSignIn(
                context = context,
                credentialManager = credentialManager,
                onAuthSuccess = { currentUser = Firebase.auth.currentUser },
                onUnauthenticated = {},
                scope = scope
            )
        }
    }

    CompositionLocalProvider(LocalVisualMode provides globalVisualMode) {
        DynamicWyzeBackground(mode = globalVisualMode, isPlaying = false) {
            Box(modifier = Modifier.fillMaxSize()) {
                val user = currentUser
                if (user == null) {
                    AuthScreen(onAuthSuccess = { currentUser = Firebase.auth.currentUser })
                } else {
                    val uid = user.uid
                    key(uid) {
                        val callLogRepo = remember(context) { CallLogRepository(context.applicationContext) }
                        val vm: ChatViewModel = viewModel(
                            key = uid,
                            factory = viewModelFactory {
                                initializer {
                                    ChatViewModel(
                                        repository = ChatRepository(context.applicationContext),
                                        friendsRepository = FriendsRepository(context.applicationContext),
                                        groupsRepository = GroupsRepository(context.applicationContext),
                                        callLogRepository = callLogRepo,
                                        preferences = preferences,
                                        voiceNoteManager = VoiceNoteManager(context.applicationContext)
                                    )
                                }
                            }
                        )
                        DisposableEffect(vm) {
                            onForegroundSignal = vm::onForegroundChanged
                            vm.onForegroundChanged(true)
                            onDispose {
                                onForegroundSignal = {}
                            }
                        }
                        WyzeChatApp(
                            uid = uid,
                            googleDisplayName = user.displayName,
                            googleEmail = user.email,
                            callLogRepository = callLogRepo,
                            initialConversationId = pendingConversationId,
                            initialIsGroup = pendingIsGroup,
                            incomingCallNotificationAction = pendingCallAction,
                            onInitialConversationConsumed = onPendingConversationConsumed,
                            onIncomingCallNotificationActionConsumed = onPendingCallActionConsumed,
                            viewModel = vm,
                            onSignOut = {
                                isLocked = false
                                signOut(
                                    credentialManager = credentialManager,
                                    scope = scope,
                                    onSignOutComplete = { currentUser = null }
                                )
                            }
                        )
                    }
                }

                if (isLocked && appLockEnabled && currentUser != null) {
                    AppLockScreen(
                        errorMessage = lockError,
                        showPhoneLockButton = AppLockManager.hasDeviceCredentialOnly(activity),
                        onUnlockWithBiometric = {
                            lockError = null
                            AppLockManager.promptUnlock(
                                activity = activity,
                                onSuccess = {
                                    isLocked = false
                                    lockError = null
                                },
                                onFailure = { msg -> lockError = msg }
                            )
                        },
                        onUnlockWithPhoneLock = {
                            lockError = null
                            AppLockManager.promptUnlock(
                                activity = activity,
                                subtitle = "Enter your phone PIN, pattern, or password",
                                deviceCredentialOnly = true,
                                onSuccess = {
                                    isLocked = false
                                    lockError = null
                                },
                                onFailure = { msg -> lockError = msg }
                            )
                        }
                    )
                }
            }
        }
    }
}
