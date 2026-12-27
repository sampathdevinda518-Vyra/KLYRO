package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import com.example.call.CallPhase
import com.example.call.GroupCallManager
import com.example.call.GroupCallParticipant
import com.example.call.VoiceCallManager
import com.example.data.repository.CallLogRepository
import com.example.media.MediaDownloadHelper
import com.example.model.ChatMessage
import com.example.model.Conversation
import com.example.model.DirectoryEntry
import com.example.model.GroupChat
import com.example.model.MessageType
import com.example.model.StoryGroup
import com.example.model.UiState
import com.example.model.UserProfile
import com.example.model.ViewedUserProfile
import com.example.notifications.ActiveChatTracker
import com.example.notifications.WyzeBackgroundService
import com.example.notifications.WyzeNotificationHelper
import com.example.notifications.WyzeSoundEngine
import com.example.security.AppLockManager
import com.example.ui.components.CreateStoryDialog
import com.example.ui.components.ForwardMessageDialog
import com.example.ui.components.ImageLightboxDialog
import com.example.ui.components.StoryViewerDialog
import com.example.ui.components.UserProfileDialog
import com.example.ui.components.VideoLightboxDialog
import com.example.ui.components.VoiceCallOverlay
import com.example.ui.screens.CallsTabScreen
import com.example.ui.screens.ChatDetailPane
import com.example.ui.screens.ConversationsPane
import com.example.ui.screens.FriendsScreenDialog
import com.example.ui.screens.GroupChatPane
import com.example.ui.screens.GroupsTabScreen
import com.example.ui.screens.OnboardingScreen
import com.example.ui.screens.ProfileScreenDialog
import com.example.ui.screens.SettingsTabScreen
import com.example.ui.screens.StoryTabScreen
import com.example.ui.state.ChatViewModel
import com.example.ui.theme.CrimsonContainer
import com.example.ui.theme.CrimsonPrimary
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary

private enum class WyzeTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
) {
    CHATS("Chats", Icons.Rounded.ChatBubble, Icons.Outlined.ChatBubbleOutline, "nav_tab_chats"),
    STORY("Stories", Icons.Rounded.AutoAwesome, Icons.Outlined.AutoAwesome, "nav_tab_story"),
    CALLS("Calls", Icons.Rounded.Call, Icons.Outlined.Call, "nav_tab_calls"),
    SETTINGS("Settings", Icons.Rounded.Settings, Icons.Outlined.Settings, "nav_tab_settings")
}

@Composable
fun WyzeChatApp(
    uid: String,
    googleDisplayName: String?,
    googleEmail: String?,
    callLogRepository: CallLogRepository,
    initialConversationId: String?,
    initialIsGroup: Boolean,
    incomingCallNotificationAction: String? = null,
    onInitialConversationConsumed: () -> Unit,
    onIncomingCallNotificationActionConsumed: () -> Unit = {},
    viewModel: ChatViewModel,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val visualMode by viewModel.visualMode.collectAsStateWithLifecycle()
    val appLockEnabled by viewModel.appLockEnabled.collectAsStateWithLifecycle()
    val backgroundAlertsEnabled by viewModel.backgroundAlertsEnabled.collectAsStateWithLifecycle()
    val messageSoundEnabled by viewModel.messageSoundEnabled.collectAsStateWithLifecycle()
    val callRingtoneEnabled by viewModel.callRingtoneEnabled.collectAsStateWithLifecycle()
    val profileState by viewModel.profileState.collectAsStateWithLifecycle()
    val conversationsState by viewModel.conversationsState.collectAsStateWithLifecycle()
    val groupsState by viewModel.groupsState.collectAsStateWithLifecycle()
    val friendships by viewModel.friendships.collectAsStateWithLifecycle()
    val callLogs by viewModel.callLogs.collectAsStateWithLifecycle()
    val peerPresenceMap by viewModel.peerPresenceMap.collectAsStateWithLifecycle()
    val nowMs by viewModel.nowMs.collectAsStateWithLifecycle()
    val activeConversationId by viewModel.activeConversationId.collectAsStateWithLifecycle()
    val activeGroupId by viewModel.activeGroupId.collectAsStateWithLifecycle()
    val messagesState by viewModel.messagesState.collectAsStateWithLifecycle()
    val groupMessagesState by viewModel.groupMessagesState.collectAsStateWithLifecycle()
    val conversationPageLimit by viewModel.conversationPageLimit.collectAsStateWithLifecycle()
    val groupPageLimit by viewModel.groupPageLimit.collectAsStateWithLifecycle()
    val drafts by viewModel.drafts.collectAsStateWithLifecycle()
    val lookupQuery by viewModel.lookupQuery.collectAsStateWithLifecycle()
    val lookupState by viewModel.lookupState.collectAsStateWithLifecycle()
    val voiceDraft by viewModel.voiceDraft.collectAsStateWithLifecycle()
    val voicePlayback by viewModel.voicePlayback.collectAsStateWithLifecycle()
    val isSendingMedia by viewModel.isSendingMedia.collectAsStateWithLifecycle()
    val isSavingProfile by viewModel.isSavingProfile.collectAsStateWithLifecycle()
    val profileError by viewModel.profileError.collectAsStateWithLifecycle()
    val lightboxPayload by viewModel.lightboxPayload.collectAsStateWithLifecycle()
    val lightboxVideoUrl by viewModel.lightboxVideoUrl.collectAsStateWithLifecycle()
    val viewedProfile by viewModel.viewedProfile.collectAsStateWithLifecycle()
    val storyGroups by viewModel.storyGroups.collectAsStateWithLifecycle()
    val isPublishingStory by viewModel.isPublishingStory.collectAsStateWithLifecycle()
    val toastMessage by viewModel.toastMessage.collectAsStateWithLifecycle()

    val scope = rememberCoroutineScope()
    var currentTab by remember { mutableStateOf(WyzeTab.CHATS) }
    val pagerState = rememberPagerState(initialPage = WyzeTab.CHATS.ordinal) { WyzeTab.entries.size }
    LaunchedEffect(pagerState.currentPage) {
        val target = WyzeTab.entries.getOrNull(pagerState.currentPage)
        if (target != null && target != currentTab) {
            currentTab = target
            if (target == WyzeTab.SETTINGS) viewModel.clearProfileError()
        }
    }
    val selectTab: (WyzeTab) -> Unit = { tab ->
        if (tab == WyzeTab.SETTINGS) viewModel.clearProfileError()
        currentTab = tab
        scope.launch { pagerState.animateScrollToPage(tab.ordinal) }
    }
    var showCreateStory by remember { mutableStateOf(false) }
    var showFriendsScreen by remember { mutableStateOf(false) }
    var showProfileScreen by remember { mutableStateOf(false) }
    var activeStoryAuthorId by remember { mutableStateOf<String?>(null) }
    var askedNotificationOnce by remember { mutableStateOf(false) }
    var seededInAppNotifs by remember(uid) { mutableStateOf(false) }
    var seededGroupNotifs by remember(uid) { mutableStateOf(false) }
    val seenConvTimes = remember(uid) { mutableStateMapOf<String, Long>() }
    val seenGroupTimes = remember(uid) { mutableStateMapOf<String, Long>() }
    val snackbarHostState = remember { SnackbarHostState() }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            WyzeBackgroundService.start(context.applicationContext)
        } else {
            viewModel.showToast("Allow notifications in Settings to get new message alerts.")
        }
    }

    LaunchedEffect(toastMessage) {
        val msg = toastMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearToast()
    }

    var showGroupsPill by remember { mutableStateOf(false) }

    LaunchedEffect(initialConversationId, initialIsGroup) {
        val target = initialConversationId ?: return@LaunchedEffect
        if (target.isNotBlank()) {
            WyzeNotificationHelper.cancelConversationNotification(context, target)
            currentTab = WyzeTab.CHATS
            if (initialIsGroup) {
                showGroupsPill = true
                viewModel.openGroup(target)
            } else {
                showGroupsPill = false
                viewModel.openConversation(target)
            }
            onInitialConversationConsumed()
        }
    }

    LaunchedEffect(activeConversationId) {
        activeConversationId?.let { convId ->
            WyzeNotificationHelper.cancelConversationNotification(context, convId)
        }
    }

    LaunchedEffect(activeGroupId) {
        activeGroupId?.let { grpId ->
            WyzeNotificationHelper.cancelConversationNotification(context, grpId)
        }
    }

    when (val pState = profileState) {
        UiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = CrimsonPrimary)
        }

        is UiState.Error -> Box(
            Modifier.fillMaxSize().padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(pState.message, style = MaterialTheme.typography.bodyMedium, color = CrimsonSoft)
        }

        is UiState.Success -> {
            val profile = pState.data
            if (profile == null) {
                OnboardingScreen(
                    uid = uid,
                    initialDisplayName = googleDisplayName,
                    email = googleEmail,
                    isSaving = isSavingProfile,
                    errorMessage = profileError,
                    onSave = { username, displayName ->
                        viewModel.completeProfile(username, displayName, googleEmail)
                    },
                    onSignOut = {
                        WyzeBackgroundService.stop(context.applicationContext)
                        viewModel.prepareForSignOut()
                        onSignOut()
                    }
                )
            } else {
                LaunchedEffect(profile.userId, profile.username) {
                    viewModel.markOnlineIfReady()
                    viewModel.ensureE2eeRegistered(context, profile)
                }

                // Silent notification listener (no ongoing foreground banner)
                LaunchedEffect(profile.userId, backgroundAlertsEnabled) {
                    if (backgroundAlertsEnabled) {
                        val hasPerm = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                            ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.POST_NOTIFICATIONS
                            ) == PackageManager.PERMISSION_GRANTED
                        if (hasPerm) {
                            WyzeBackgroundService.start(context.applicationContext)
                        } else if (!askedNotificationOnce && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            askedNotificationOnce = true
                            AppLockManager.suppressNextBackgroundLock = true
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    } else {
                        WyzeBackgroundService.stop(context.applicationContext)
                    }
                }

                val conversations = (conversationsState as? UiState.Success)?.data ?: emptyList()
                val groups = (groupsState as? UiState.Success)?.data ?: emptyList()
                val activeConversation = conversations.firstOrNull { it.id == activeConversationId }
                val activeGroup = groups.firstOrNull { it.id == activeGroupId }
                val pendingFriendRequestsCount = remember(friendships, profile.userId) {
                    friendships.count { it.isIncomingFor(profile.userId) }
                }
                val mutualFriendsCount = remember(friendships) {
                    friendships.count { it.isAccepted }
                }
                val totalChatUnread = remember(conversations, profile.userId) {
                    conversations.sumOf { it.unreadCountFor(profile.userId) }
                }
                val totalGroupUnread = remember(groups, profile.userId) {
                    groups.sumOf { it.unreadCountFor(profile.userId) }
                }

                val voiceCallManager = remember(profile.userId) {
                    VoiceCallManager(
                        context = context.applicationContext,
                        myUid = profile.userId,
                        callLogRepository = callLogRepository,
                        onToast = viewModel::showToast
                    )
                }
                val groupCallManager = remember(profile.userId) {
                    GroupCallManager(
                        context = context.applicationContext,
                        myUid = profile.userId,
                        onToast = viewModel::showToast
                    )
                }
                val callState by voiceCallManager.callState.collectAsStateWithLifecycle()
                val groupCallState by groupCallManager.state.collectAsStateWithLifecycle()
                var forwardTarget by remember { mutableStateOf<Pair<String, ChatMessage>?>(null) }

                LaunchedEffect(callRingtoneEnabled) {
                    voiceCallManager.setCallRingtoneEnabled(callRingtoneEnabled)
                    groupCallManager.setCallRingtoneEnabled(callRingtoneEnabled)
                }

                var pendingCallAction by remember { mutableStateOf<(() -> Unit)?>(null) }

                val callMicPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) { granted ->
                    val action = pendingCallAction
                    pendingCallAction = null
                    if (granted) {
                        action?.invoke()
                    } else {
                        viewModel.showToast("Allow microphone permission to use calls.")
                    }
                }

                val runWithCallMic: (() -> Unit) -> Unit = { action ->
                    val granted = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
                    if (granted) {
                        action()
                    } else {
                        pendingCallAction = action
                        AppLockManager.suppressNextBackgroundLock = true
                        callMicPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                }

                DisposableEffect(voiceCallManager, groupCallManager) {
                    voiceCallManager.startListening()
                    groupCallManager.startListening()
                    onDispose {
                        WyzeSoundEngine.stopPreview()
                        voiceCallManager.dispose()
                        groupCallManager.dispose()
                    }
                }

                // Clear incoming call popup notification whenever call is no longer ringing or app handles it
                LaunchedEffect(callState.phase) {
                    if (callState.phase != com.example.call.CallPhase.INCOMING) {
                        WyzeNotificationHelper.cancelCallNotification(context)
                    }
                }

                // Handle ACCEPT / OPEN intent from incoming call full-screen popup notification
                LaunchedEffect(incomingCallNotificationAction, callState.phase) {
                    if (incomingCallNotificationAction.isNullOrBlank()) return@LaunchedEffect
                    if (incomingCallNotificationAction == WyzeNotificationHelper.CALL_ACTION_ACCEPT &&
                        callState.phase == com.example.call.CallPhase.INCOMING
                    ) {
                        WyzeNotificationHelper.cancelCallNotification(context)
                        onIncomingCallNotificationActionConsumed()
                        runWithCallMic { voiceCallManager.acceptIncomingCall() }
                    } else if (incomingCallNotificationAction == WyzeNotificationHelper.CALL_ACTION_OPEN) {
                        WyzeNotificationHelper.cancelCallNotification(context)
                        onIncomingCallNotificationActionConsumed()
                    }
                }

                // In-app / background rich notifications for 1-on-1 messages
                LaunchedEffect(conversations, backgroundAlertsEnabled) {
                    if (conversationsState !is UiState.Success) return@LaunchedEffect
                    if (!seededInAppNotifs) {
                        conversations.forEach { c ->
                            seenConvTimes[c.id] = c.lastMessageAt?.toDate()?.time ?: 0L
                        }
                        seededInAppNotifs = true
                        return@LaunchedEffect
                    }
                    conversations.forEach { conv ->
                        val msgTime = conv.lastMessageAt?.toDate()?.time ?: 0L
                        val prevTime = seenConvTimes[conv.id] ?: 0L
                        seenConvTimes[conv.id] = maxOf(prevTime, msgTime)
                        val msgType = MessageType.fromRaw(conv.lastMessageType)
                        val isNewIncoming = msgTime > prevTime &&
                            conv.lastMessageSenderId.isNotBlank() &&
                            conv.lastMessageSenderId != profile.userId &&
                            msgType != MessageType.NONE
                        if (backgroundAlertsEnabled && isNewIncoming && ActiveChatTracker.shouldNotifyFor(conv.id)) {
                            val senderName = conv.peerDisplayName(profile.userId)
                                .ifBlank { "@${conv.peerUsername(profile.userId)}" }
                            val preview = conv.lastMessagePreview.ifBlank {
                                when (msgType) {
                                    MessageType.IMAGE -> "Sent a photo"
                                    MessageType.VIDEO -> "Sent a video"
                                    MessageType.VOICE -> "Sent a voice note"
                                    MessageType.FILE -> "Sent a file"
                                    else -> "New message"
                                }
                            }
                            WyzeNotificationHelper.showIncomingMessageNotification(
                                context = context,
                                conversationId = conv.id,
                                senderName = senderName,
                                senderInitials = conv.peerInitials(profile.userId).ifBlank { senderName.take(2) },
                                senderPhotoUrl = conv.peerPhotoUrl(profile.userId),
                                preview = preview,
                                messageTimestampMs = msgTime,
                                isGroup = false
                            )
                        }
                    }
                }

                // In-app / background rich notifications for group messages
                LaunchedEffect(groups, backgroundAlertsEnabled) {
                    if (groupsState !is UiState.Success) return@LaunchedEffect
                    if (!seededGroupNotifs) {
                        groups.forEach { g ->
                            seenGroupTimes[g.id] = g.lastMessageAt?.toDate()?.time ?: 0L
                        }
                        seededGroupNotifs = true
                        return@LaunchedEffect
                    }
                    groups.forEach { group ->
                        val msgTime = group.lastMessageAt?.toDate()?.time ?: 0L
                        val prevTime = seenGroupTimes[group.id] ?: 0L
                        seenGroupTimes[group.id] = maxOf(prevTime, msgTime)
                        val msgType = MessageType.fromRaw(group.lastMessageType)
                        val isNewIncoming = msgTime > prevTime &&
                            group.lastMessageSenderId.isNotBlank() &&
                            group.lastMessageSenderId != profile.userId &&
                            msgType != MessageType.NONE
                        if (backgroundAlertsEnabled && isNewIncoming && ActiveChatTracker.shouldNotifyFor(group.id)) {
                            val senderLabel = group.lastMessageSenderName.ifBlank { "Member" }
                            val previewText = group.lastMessagePreview.ifBlank {
                                when (msgType) {
                                    MessageType.IMAGE -> "Sent a photo"
                                    MessageType.VIDEO -> "Sent a video"
                                    MessageType.VOICE -> "Sent a voice note"
                                    MessageType.FILE -> "Sent a file"
                                    else -> "New message"
                                }
                            }
                            WyzeNotificationHelper.showIncomingMessageNotification(
                                context = context,
                                conversationId = group.id,
                                senderName = "${group.name} · $senderLabel",
                                senderInitials = group.initials.ifBlank { group.name.take(2) },
                                senderPhotoUrl = group.photoUrl,
                                preview = previewText,
                                messageTimestampMs = msgTime,
                                isGroup = true
                            )
                        }
                    }
                }

                val handleToggleAppLock: (Boolean) -> Unit = { enable ->
                    if (activity == null) {
                        viewModel.showToast("Lock screen check unavailable right now.")
                    } else {
                        AppLockManager.suppressNextBackgroundLock = true
                        AppLockManager.promptUnlock(
                            activity = activity,
                            title = if (enable) "Enable App Lock" else "Disable App Lock",
                            subtitle = "Confirm with your fingerprint or phone lock",
                            onSuccess = {
                                viewModel.setAppLockEnabled(enable)
                                viewModel.showToast(
                                    if (enable) "App Lock enabled (Fingerprint / Phone Lock)."
                                    else "App Lock turned off."
                                )
                            },
                            onFailure = { msg -> viewModel.showToast(msg) }
                        )
                    }
                }

                val handleToggleAlerts: (Boolean) -> Unit = { enable ->
                    viewModel.setBackgroundAlertsEnabled(enable)
                    if (enable) {
                        val hasPerm = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                            ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.POST_NOTIFICATIONS
                            ) == PackageManager.PERMISSION_GRANTED
                        if (hasPerm) {
                            WyzeBackgroundService.start(context.applicationContext)
                            viewModel.showToast("New message alerts enabled.")
                        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            AppLockManager.suppressNextBackgroundLock = true
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    } else {
                        WyzeBackgroundService.stop(context.applicationContext)
                        viewModel.showToast("Message alerts muted.")
                    }
                }

                val handleSignOut: () -> Unit = {
                    WyzeSoundEngine.stopPreview()
                    WyzeSoundEngine.stopIncomingCallRingtone()
                    voiceCallManager.endCurrentCall()
                    voiceCallManager.dispose()
                    groupCallManager.leaveCall()
                    groupCallManager.dispose()
                    WyzeBackgroundService.stop(context.applicationContext)
                    viewModel.prepareForSignOut()
                    onSignOut()
                }

                val handleMentionClick: (String) -> Unit = { username ->
                    scope.launch {
                        val res = viewModel.lookupUserDirect(username)
                        val entry = res.getOrNull()
                        if (entry != null) {
                            currentTab = WyzeTab.CHATS
                            viewModel.startChatWith(profile, entry)
                        } else {
                            viewModel.showToast("User @$username not found.")
                        }
                    }
                }

                val downloadMessageMedia: (String, ChatMessage) -> Unit = { chatId, msg ->
                    val src = when (msg.messageType) {
                        MessageType.IMAGE -> msg.imageUrl ?: msg.imageBase64
                        MessageType.VIDEO -> msg.videoUrl
                        MessageType.FILE -> msg.fileUrl
                        MessageType.VOICE -> msg.audioBase64
                        else -> null
                    }
                    if (src.isNullOrBlank()) {
                        viewModel.showToast("No downloadable media found.")
                    } else {
                        scope.launch {
                            viewModel.showToast("Saving media…")
                            val extName = when (msg.messageType) {
                                MessageType.IMAGE -> msg.effectiveFileName ?: "klyro_photo_${System.currentTimeMillis()}.jpg"
                                MessageType.VIDEO -> msg.effectiveFileName ?: "klyro_video_${System.currentTimeMillis()}.mp4"
                                MessageType.VOICE -> msg.effectiveFileName ?: "klyro_voice_${System.currentTimeMillis()}.m4a"
                                else -> msg.effectiveFileName ?: "klyro_file_${System.currentTimeMillis()}"
                            }
                            val mime = msg.effectiveMime ?: when (msg.messageType) {
                                MessageType.IMAGE -> "image/jpeg"
                                MessageType.VIDEO -> "video/mp4"
                                MessageType.VOICE -> "audio/mp4"
                                else -> "application/octet-stream"
                            }
                            val result = MediaDownloadHelper.saveMediaToDownloads(
                                context = context,
                                source = src,
                                fileName = extName,
                                mimeType = mime,
                                isEncrypted = msg.isEncrypted,
                                chatId = chatId,
                                myUid = profile.userId,
                                encKeys = msg.encKeys
                            )
                            viewModel.showToast(
                                result.getOrElse { it.message ?: "Could not save file." }
                            )
                        }
                    }
                }

                val availableCallPeople: List<GroupCallParticipant> = remember(conversations, friendships, profile.userId) {
                    buildList {
                        conversations.forEach { c ->
                            val uid = c.peerUid(profile.userId)
                            if (uid.isNotBlank() && uid != profile.userId) {
                                add(
                                    GroupCallParticipant(
                                        uid = uid,
                                        displayName = c.peerDisplayName(profile.userId),
                                        username = c.peerUsername(profile.userId),
                                        initials = c.peerInitials(profile.userId),
                                        photoUrl = c.peerPhotoUrl(profile.userId)
                                    )
                                )
                            }
                        }
                        friendships.filter { it.isAccepted }.forEach { f ->
                            val uid = f.peerUid(profile.userId)
                            if (uid.isNotBlank() && uid != profile.userId) {
                                add(
                                    GroupCallParticipant(
                                        uid = uid,
                                        displayName = f.peerDisplayName(profile.userId),
                                        username = f.peerUsername(profile.userId),
                                        initials = f.peerInitials(profile.userId),
                                        photoUrl = f.peerPhotoUrl(profile.userId)
                                    )
                                )
                            }
                        }
                    }.distinctBy { it.uid }
                }

                val openEncryptedMediaFile: (String, com.example.model.ChatMessage, Boolean) -> Unit = { chatId, msg, isVideo ->
                    val source = if (isVideo) msg.videoUrl else msg.fileUrl
                    if (source.isNullOrBlank()) {
                        viewModel.showToast("Missing encrypted file link.")
                    } else {
                        scope.launch {
                            viewModel.showToast(if (isVideo) "Decrypting video…" else "Decrypting file…")
                            val plain = com.example.media.FreeCloudImageService.downloadAndDecryptBytes(
                                context = context,
                                source = source,
                                chatId = chatId,
                                myUid = profile.userId,
                                encKeys = msg.encKeys
                            )
                            if (plain == null) {
                                viewModel.showToast("Unable to decrypt on this device.")
                                return@launch
                            }
                            runCatching {
                                val outDir = java.io.File(context.cacheDir, "klyro_shared").apply { mkdirs() }
                                val rawName = (msg.effectiveFileName ?: if (isVideo) "video.mp4" else "file")
                                    .replace(Regex("[^a-zA-Z0-9._-]"), "_")
                                    .take(80)
                                    .ifBlank { if (isVideo) "video.mp4" else "file.bin" }
                                val outFile = java.io.File(outDir, "${msg.id.take(10)}_$rawName")
                                outFile.writeBytes(plain)
                                if (isVideo) {
                                    viewModel.openVideoLightbox(android.net.Uri.fromFile(outFile).toString())
                                } else {
                                    val uri = androidx.core.content.FileProvider.getUriForFile(
                                        context,
                                        "${context.packageName}.fileprovider",
                                        outFile
                                    )
                                    val viewIntent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                                        setDataAndType(uri, msg.effectiveMime ?: "*/*")
                                        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(android.content.Intent.createChooser(viewIntent, "Open decrypted file"))
                                }
                            }.onFailure {
                                viewModel.showToast("Saved locally, no app found to open this file type.")
                            }
                        }
                    }
                }

                val renderChatDetail: @Composable (Conversation, Boolean) -> Unit = { conv, showBack ->
                    val peerPresence = peerPresenceMap[conv.peerUid(profile.userId)]
                    ChatDetailPane(
                        me = profile,
                        conversation = conv,
                        peerPresence = peerPresence,
                        nowMs = nowMs,
                        messagesState = messagesState,
                        currentPageLimit = conversationPageLimit,
                        draftText = drafts[conv.id].orEmpty(),
                        onDraftChange = { txt -> viewModel.updateDraft(conv.id, txt) },
                        onTypingChanged = { hasText -> viewModel.onTypingChanged(conv.id, hasText) },
                        onLoadOlder = viewModel::loadOlderMessages,
                        voiceDraft = voiceDraft,
                        voicePlayback = voicePlayback,
                        isSendingMedia = isSendingMedia,
                        showBackButton = showBack,
                        onBack = viewModel::closeConversation,
                        onSendText = { txt, reply ->
                            viewModel.sendText(conv, profile, txt, reply)
                            viewModel.clearDraft(conv.id)
                        },
                        onSendPhoto = { uri, cap, reply ->
                            viewModel.sendPhoto(context, uri, conv, profile, cap, reply)
                        },
                        onSendVideo = { uri, cap, reply ->
                            viewModel.sendVideo(context, uri, conv, profile, cap, reply)
                        },
                        onStartRecording = viewModel::startVoiceRecording,
                        onStopRecording = viewModel::stopVoiceRecordingToPreview,
                        onCancelVoiceNote = viewModel::cancelVoiceNote,
                        onToggleVoicePreview = viewModel::toggleVoicePreview,
                        onSendVoicePreview = { reply -> viewModel.sendVoicePreview(context, conv, profile, reply) },
                        onToggleVoicePlay = { msg -> viewModel.toggleVoicePlay(context, conv.id, msg) },
                        onSeekVoice = viewModel::seekVoice,
                        onToggleReaction = { msg, emoji -> viewModel.toggleReaction(conv.id, msg, emoji) },
                        onEditMessage = { msgId, text -> viewModel.editMessage(conv.id, msgId, text) },
                        onDeleteMessage = { msgId -> viewModel.deleteMessage(conv.id, msgId) },
                        onOpenLightbox = viewModel::openLightbox,
                        onOpenVideoLightbox = viewModel::openVideoLightbox,
                        onViewProfile = viewModel::viewProfile,
                        onMarkRead = { msgs ->
                            WyzeNotificationHelper.cancelConversationNotification(context, conv.id)
                            viewModel.markVisibleMessagesRead(conv.id, msgs)
                        },
                        onStartVoiceCall = {
                            runWithCallMic {
                                voiceCallManager.startOutgoingCall(profile, conv)
                            }
                        },
                        isCallActive = callState.phase != CallPhase.IDLE || groupCallState.phase != CallPhase.IDLE,
                        onPermissionDeniedToast = viewModel::showToast,
                        onSendFile = { uri, reply ->
                            viewModel.sendFile(context, uri, conv, profile, reply)
                        },
                        onOpenEncryptedLightbox = viewModel::openEncryptedLightbox,
                        onOpenEncryptedVideo = { msg -> openEncryptedMediaFile(conv.id, msg, true) },
                        onOpenFile = { msg -> openEncryptedMediaFile(conv.id, msg, false) },
                        onMentionClick = handleMentionClick,
                        onForwardMessage = { msg -> forwardTarget = conv.id to msg },
                        onDownloadMedia = { msg -> downloadMessageMedia(conv.id, msg) }
                    )
                }

                val renderGroupDetail: @Composable (GroupChat, Boolean) -> Unit = { group, showBack ->
                    val draftKey = "grp_${group.id}"
                    GroupChatPane(
                        me = profile,
                        group = group,
                        nowMs = nowMs,
                        messagesState = groupMessagesState,
                        currentPageLimit = groupPageLimit,
                        draftText = drafts[draftKey].orEmpty(),
                        onDraftChange = { txt -> viewModel.updateDraft(draftKey, txt) },
                        onTypingChanged = { hasText -> viewModel.onGroupTypingChanged(group.id, hasText) },
                        onLoadOlder = viewModel::loadOlderGroupMessages,
                        voiceDraft = voiceDraft,
                        voicePlayback = voicePlayback,
                        isSendingMedia = isSendingMedia,
                        showBackButton = showBack,
                        onBack = viewModel::closeGroup,
                        onSendText = { txt, reply ->
                            viewModel.sendGroupText(group, profile, txt, reply)
                            viewModel.clearDraft(draftKey)
                        },
                        onSendPhoto = { uri, cap, reply ->
                            viewModel.sendGroupPhoto(context, uri, group, profile, cap, reply)
                        },
                        onSendVideo = { uri, cap, reply ->
                            viewModel.sendGroupVideo(context, uri, group, profile, cap, reply)
                        },
                        onStartRecording = viewModel::startVoiceRecording,
                        onStopRecording = viewModel::stopVoiceRecordingToPreview,
                        onCancelVoiceNote = viewModel::cancelVoiceNote,
                        onToggleVoicePreview = viewModel::toggleVoicePreview,
                        onSendVoicePreview = { reply -> viewModel.sendGroupVoicePreview(context, group, profile, reply) },
                        onToggleVoicePlay = { msg -> viewModel.toggleVoicePlay(context, group.id, msg) },
                        onSeekVoice = viewModel::seekVoice,
                        onToggleReaction = { msg, emoji -> viewModel.toggleGroupReaction(group.id, msg, emoji) },
                        onEditMessage = { msgId, text -> viewModel.editGroupMessage(group.id, msgId, text) },
                        onDeleteMessage = { msgId -> viewModel.deleteGroupMessage(group.id, msgId) },
                        onOpenLightbox = viewModel::openLightbox,
                        onOpenVideoLightbox = viewModel::openVideoLightbox,
                        onMarkRead = { msgs ->
                            WyzeNotificationHelper.cancelConversationNotification(context, group.id)
                            viewModel.markVisibleGroupMessagesRead(group.id, msgs)
                        },
                        onLookupUsername = viewModel::lookupUserDirect,
                        onUpdateGroupInfo = { name, photoUrl ->
                            viewModel.updateGroupInfo(group.id, name, photoUrl)
                        },
                        onAddMember = { entry -> viewModel.addGroupMember(group, entry) },
                        onRemoveMember = { memberUid, memberName ->
                            viewModel.removeGroupMember(group, memberUid, memberName)
                        },
                        onLeaveGroup = { viewModel.leaveGroup(group) {} },
                        onPermissionDeniedToast = viewModel::showToast,
                        onViewProfile = viewModel::viewProfile,
                        onSendFile = { uri, reply ->
                            viewModel.sendGroupFile(context, uri, group, profile, reply)
                        },
                        onOpenEncryptedLightbox = viewModel::openEncryptedLightbox,
                        peerPresenceMap = peerPresenceMap,
                        onOpenEncryptedVideo = { msg -> openEncryptedMediaFile(group.id, msg, true) },
                        onOpenFile = { msg -> openEncryptedMediaFile(group.id, msg, false) },
                        onStartGroupCall = {
                            runWithCallMic {
                                groupCallManager.startFromGroup(profile, group)
                            }
                        },
                        isCallActive = callState.phase != CallPhase.IDLE || groupCallState.phase != CallPhase.IDLE,
                        onMentionClick = handleMentionClick,
                        onForwardMessage = { msg -> forwardTarget = group.id to msg },
                        onDownloadMedia = { msg -> downloadMessageMedia(group.id, msg) }
                    )
                }

                val renderTabContent: @Composable (WyzeTab) -> Unit = { tab ->
                    when (tab) {
                        WyzeTab.CHATS -> ConversationsPane(
                            profile = profile,
                            conversationsState = conversationsState,
                            groupsState = groupsState,
                            friendships = friendships,
                            peerPresenceMap = peerPresenceMap,
                            nowMs = nowMs,
                            activeConversationId = activeConversationId,
                            activeGroupId = activeGroupId,
                            showGroupsSelected = showGroupsPill,
                            onShowGroupsSelectedChange = { showGroupsPill = it },
                            lookupQuery = lookupQuery,
                            lookupState = lookupState,
                            onLookupQueryChange = viewModel::updateLookupQuery,
                            onLookupSubmit = viewModel::searchUsername,
                            onStartChatWith = { peer -> viewModel.startChatWith(profile, peer) },
                            onOpenConversation = viewModel::openConversation,
                            onOpenGroup = viewModel::openGroup,
                            onLookupUsername = viewModel::lookupUserDirect,
                            onCreateGroup = { name, photoUrl, members, onDone ->
                                viewModel.createGroup(profile, name, photoUrl, members) { newGroupId ->
                                    onDone(newGroupId)
                                    viewModel.openGroup(newGroupId)
                                }
                            },
                            onOpenMyProfile = { showProfileScreen = true },
                            onViewProfile = viewModel::viewProfile
                        )

                        WyzeTab.STORY -> StoryTabScreen(
                            me = profile,
                            storyGroups = storyGroups,
                            nowMs = nowMs,
                            onAddStory = { showCreateStory = true },
                            onOpenStoryGroup = { group -> activeStoryAuthorId = group.authorId }
                        )

                        WyzeTab.CALLS -> CallsTabScreen(
                            me = profile,
                            callLogs = callLogs,
                            onCallBack = { entry ->
                                runWithCallMic {
                                    voiceCallManager.startOutgoingCallDirect(
                                        me = profile,
                                        peerUid = entry.peerUid(profile.userId),
                                        peerName = entry.peerDisplayName(profile.userId),
                                        peerUsername = entry.peerUsername(profile.userId),
                                        peerInitials = entry.peerInitials(profile.userId),
                                        peerPhotoUrl = entry.peerPhotoUrl(profile.userId)
                                    )
                                }
                            },
                            onDeleteLog = viewModel::deleteCallLog,
                            onViewProfile = viewModel::viewProfile
                        )

                        WyzeTab.SETTINGS -> SettingsTabScreen(
                            profile = profile,
                            visualMode = visualMode,
                            appLockEnabled = appLockEnabled,
                            backgroundAlertsEnabled = backgroundAlertsEnabled,
                            messageSoundEnabled = messageSoundEnabled,
                            callRingtoneEnabled = callRingtoneEnabled,
                            pendingFriendRequestsCount = pendingFriendRequestsCount,
                            isSaving = isSavingProfile,
                            errorMessage = profileError,
                            onSaveProfile = { dn, un -> viewModel.updateProfile(profile, dn, un) {} },
                            onUploadPhoto = { uri -> viewModel.updateProfilePhoto(context, profile, uri) },
                            onRemovePhoto = { viewModel.removeProfilePhoto(profile) },
                            onOpenProfileScreen = { showProfileScreen = true },
                            onVisualModeChange = viewModel::setVisualMode,
                            onToggleAppLock = handleToggleAppLock,
                            onToggleBackgroundAlerts = handleToggleAlerts,
                            onToggleMessageSound = viewModel::setMessageSoundEnabled,
                            onToggleCallRingtone = viewModel::setCallRingtoneEnabled,
                            onPreviewMessageTone = { WyzeSoundEngine.playMessageTonePreview(context) },
                            onPreviewCallRingtone = { WyzeSoundEngine.playCallRingtonePreview(context) },
                            onCopiedNotice = viewModel::showToast,
                            onSignOut = handleSignOut
                        )
                    }
                }

                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val isWide = maxWidth >= 700.dp
                    val hasOpenThread = activeConversation != null || activeGroup != null
                    val showBottomBar = !isWide && !hasOpenThread

                    Scaffold(
                        containerColor = Color.Transparent,
                        snackbarHost = { SnackbarHost(snackbarHostState) },
                        bottomBar = {
                            if (showBottomBar) {
                                Column {
                                    HorizontalDivider(color = ObsidianBorder.copy(alpha = 0.6f))
                                    NavigationBar(
                                        containerColor = ObsidianSurface.copy(alpha = 0.96f),
                                        tonalElevation = 0.dp
                                    ) {
                                        WyzeTab.entries.forEach { tab ->
                                            val selected = currentTab == tab
                                            val badgeCount = when (tab) {
                                                WyzeTab.CHATS -> totalChatUnread + totalGroupUnread
                                                else -> 0
                                            }
                                            NavigationBarItem(
                                                selected = selected,
                                                onClick = { selectTab(tab) },
                                                icon = {
                                                    TabBadgeIcon(
                                                        icon = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                        contentDescription = tab.label,
                                                        badgeCount = badgeCount,
                                                        sizeDp = 22
                                                    )
                                                },
                                                label = {
                                                    Text(
                                                        text = tab.label,
                                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                },
                                                alwaysShowLabel = true,
                                                colors = NavigationBarItemDefaults.colors(
                                                    selectedIconColor = CrimsonPrimary,
                                                    selectedTextColor = CrimsonPrimary,
                                                    unselectedIconColor = TextTertiary,
                                                    unselectedTextColor = TextTertiary,
                                                    indicatorColor = CrimsonContainer.copy(alpha = 0.55f)
                                                ),
                                                modifier = Modifier.testTag(tab.testTag)
                                            )
                                        }
                                    }
                                }
                            }
                        },
                        contentWindowInsets = WindowInsets(0, 0, 0, 0)
                    ) { innerPadding ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                                .statusBarsPadding()
                        ) {
                            if (isWide) {
                                Row(modifier = Modifier.fillMaxSize()) {
                                    NavigationRail(
                                        containerColor = ObsidianSurface.copy(alpha = 0.9f),
                                        modifier = Modifier.fillMaxHeight()
                                    ) {
                                        Spacer(Modifier.height(12.dp))
                                        WyzeTab.entries.forEach { tab ->
                                            val selected = currentTab == tab
                                            val badgeCount = when (tab) {
                                                WyzeTab.CHATS -> totalChatUnread + totalGroupUnread
                                                else -> 0
                                            }
                                            NavigationRailItem(
                                                selected = selected,
                                                onClick = { selectTab(tab) },
                                                icon = {
                                                    TabBadgeIcon(
                                                        icon = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                        contentDescription = tab.label,
                                                        badgeCount = badgeCount,
                                                        sizeDp = 24
                                                    )
                                                },
                                                label = {
                                                    Text(
                                                        text = tab.label,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        maxLines = 1
                                                    )
                                                },
                                                colors = NavigationRailItemDefaults.colors(
                                                    selectedIconColor = CrimsonPrimary,
                                                    selectedTextColor = CrimsonPrimary,
                                                    unselectedIconColor = TextTertiary,
                                                    unselectedTextColor = TextTertiary,
                                                    indicatorColor = CrimsonContainer.copy(alpha = 0.55f)
                                                ),
                                                modifier = Modifier.testTag(tab.testTag)
                                            )
                                        }
                                    }
                                    VerticalDivider(color = ObsidianBorder.copy(alpha = 0.65f))
                                    Box(modifier = Modifier.width(340.dp).fillMaxHeight()) {
                                        renderTabContent(currentTab)
                                    }
                                    VerticalDivider(color = ObsidianBorder.copy(alpha = 0.65f))
                                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                        when {
                                            activeConversation != null -> renderChatDetail(activeConversation, false)
                                            activeGroup != null -> renderGroupDetail(activeGroup, false)
                                            else -> EmptyChatDetailPlaceholder()
                                        }
                                    }
                                }
                            } else {
                                if (activeConversation != null) {
                                    BackHandler { viewModel.closeConversation() }
                                } else if (activeGroup != null) {
                                    BackHandler { viewModel.closeGroup() }
                                } else if (currentTab != WyzeTab.CHATS) {
                                    BackHandler { selectTab(WyzeTab.CHATS) }
                                }

                                val liveConv = activeConversation
                                val liveGroup = activeGroup
                                if (liveConv != null) {
                                    renderChatDetail(liveConv, true)
                                } else if (liveGroup != null) {
                                    renderGroupDetail(liveGroup, true)
                                } else {
                                    HorizontalPager(
                                        state = pagerState,
                                        modifier = Modifier.fillMaxSize()
                                    ) { page ->
                                        renderTabContent(WyzeTab.entries[page])
                                    }
                                }
                            }
                        }
                    }
                }

                // Lightboxes
                lightboxPayload?.let { payload ->
                    ImageLightboxDialog(
                        imageSource = payload.source,
                        isEncrypted = payload.isEncrypted,
                        chatId = payload.chatId,
                        encKeys = payload.encKeys,
                        isProfilePhoto = payload.isProfilePhoto,
                        onDismiss = viewModel::closeLightbox
                    )
                }

                lightboxVideoUrl?.let { url ->
                    VideoLightboxDialog(
                        videoUrl = url,
                        onDismiss = viewModel::closeVideoLightbox,
                        onDownload = {
                            scope.launch {
                                val res = MediaDownloadHelper.saveMediaToDownloads(
                                    context = context,
                                    source = url,
                                    fileName = "klyro_video_${System.currentTimeMillis()}.mp4",
                                    mimeType = "video/mp4",
                                    isEncrypted = false,
                                    chatId = null,
                                    myUid = profile.userId,
                                    encKeys = emptyMap()
                                )
                                viewModel.showToast(res.getOrElse { it.message ?: "Could not save video." })
                            }
                        }
                    )
                }

                forwardTarget?.let { (sourceChatId, msg) ->
                    val previewLabel = when (msg.messageType) {
                        MessageType.TEXT -> msg.text?.take(80).orEmpty()
                        MessageType.IMAGE -> "Photo"
                        MessageType.VIDEO -> "Video"
                        MessageType.VOICE -> "Voice note"
                        MessageType.FILE -> msg.effectiveFileName ?: "File"
                        else -> "Message"
                    }
                    ForwardMessageDialog(
                        myUid = profile.userId,
                        conversations = conversations,
                        groups = groups,
                        previewLabel = previewLabel,
                        onSelectDM = { targetConv ->
                            scope.launch {
                                if (msg.messageType == MessageType.TEXT && !msg.text.isNullOrBlank()) {
                                    viewModel.sendText(targetConv, profile, msg.text, null)
                                    viewModel.showToast("Forwarded to ${targetConv.peerDisplayName(profile.userId)}!")
                                } else {
                                    val src = when (msg.messageType) {
                                        MessageType.IMAGE -> msg.imageUrl ?: msg.imageBase64
                                        MessageType.VIDEO -> msg.videoUrl
                                        MessageType.FILE -> msg.fileUrl
                                        else -> null
                                    }
                                    if (src.isNullOrBlank()) {
                                        viewModel.showToast("Could not forward this item.")
                                    } else {
                                        val bytes = if (msg.isEncrypted) {
                                            com.example.media.FreeCloudImageService.downloadAndDecryptBytes(
                                                context, src, sourceChatId, profile.userId, msg.encKeys
                                            )
                                        } else null
                                        if (bytes != null) {
                                            val f = java.io.File(context.cacheDir, "fwd_${System.currentTimeMillis()}_${msg.effectiveFileName ?: "media"}")
                                            f.writeBytes(bytes)
                                            val u = android.net.Uri.fromFile(f)
                                            when (msg.messageType) {
                                                MessageType.IMAGE -> viewModel.sendPhoto(context, u, targetConv, profile, msg.text, null)
                                                MessageType.VIDEO -> viewModel.sendVideo(context, u, targetConv, profile, msg.text, null)
                                                MessageType.FILE -> viewModel.sendFile(context, u, targetConv, profile, null)
                                                else -> Unit
                                            }
                                            viewModel.showToast("Forwarded!")
                                        } else if (!msg.text.isNullOrBlank()) {
                                            viewModel.sendText(targetConv, profile, msg.text, null)
                                            viewModel.showToast("Caption forwarded.")
                                        } else {
                                            viewModel.showToast("Save media first to forward it securely.")
                                        }
                                    }
                                }
                            }
                        },
                        onSelectGroup = { targetGroup ->
                            scope.launch {
                                if (msg.messageType == MessageType.TEXT && !msg.text.isNullOrBlank()) {
                                    viewModel.sendGroupText(targetGroup, profile, msg.text, null)
                                    viewModel.showToast("Forwarded to ${targetGroup.name}!")
                                } else {
                                    val src = when (msg.messageType) {
                                        MessageType.IMAGE -> msg.imageUrl ?: msg.imageBase64
                                        MessageType.VIDEO -> msg.videoUrl
                                        MessageType.FILE -> msg.fileUrl
                                        else -> null
                                    }
                                    if (src.isNullOrBlank()) {
                                        viewModel.showToast("Could not forward this item.")
                                    } else {
                                        val bytes = if (msg.isEncrypted) {
                                            com.example.media.FreeCloudImageService.downloadAndDecryptBytes(
                                                context, src, sourceChatId, profile.userId, msg.encKeys
                                            )
                                        } else null
                                        if (bytes != null) {
                                            val f = java.io.File(context.cacheDir, "fwd_${System.currentTimeMillis()}_${msg.effectiveFileName ?: "media"}")
                                            f.writeBytes(bytes)
                                            val u = android.net.Uri.fromFile(f)
                                            when (msg.messageType) {
                                                MessageType.IMAGE -> viewModel.sendGroupPhoto(context, u, targetGroup, profile, msg.text, null)
                                                MessageType.VIDEO -> viewModel.sendGroupVideo(context, u, targetGroup, profile, msg.text, null)
                                                MessageType.FILE -> viewModel.sendGroupFile(context, u, targetGroup, profile, null)
                                                else -> Unit
                                            }
                                            viewModel.showToast("Forwarded!")
                                        } else if (!msg.text.isNullOrBlank()) {
                                            viewModel.sendGroupText(targetGroup, profile, msg.text, null)
                                            viewModel.showToast("Caption forwarded.")
                                        } else {
                                            viewModel.showToast("Save media first to forward it securely.")
                                        }
                                    }
                                }
                            }
                        },
                        onDismiss = { forwardTarget = null }
                    )
                }

                // Viewed Peer / Self Quick Profile Dialog
                viewedProfile?.let { target ->
                    val isSelf = target.userId == profile.userId
                    val targetEntry = DirectoryEntry(
                        docId = target.username,
                        userId = target.userId,
                        username = target.username,
                        displayName = target.displayName,
                        photoUrl = target.photoUrl,
                        avatarInitials = target.initials
                    )
                    val matchingFriendship = friendships.firstOrNull {
                        target.userId in it.uids || target.userId == it.userA || target.userId == it.userB
                    }
                    val friendState = when {
                        isSelf -> com.example.ui.components.ProfileFriendState.ACCEPTED
                        matchingFriendship == null -> com.example.ui.components.ProfileFriendState.NONE
                        matchingFriendship.isAccepted -> com.example.ui.components.ProfileFriendState.ACCEPTED
                        matchingFriendship.isIncomingFor(profile.userId) -> com.example.ui.components.ProfileFriendState.INCOMING_PENDING
                        matchingFriendship.isOutgoingFor(profile.userId) -> com.example.ui.components.ProfileFriendState.OUTGOING_PENDING
                        else -> com.example.ui.components.ProfileFriendState.NONE
                    }
                    UserProfileDialog(
                        profile = target,
                        presence = peerPresenceMap[target.userId],
                        nowMs = nowMs,
                        isSelf = isSelf,
                        selfEmail = if (isSelf) (profile.email?.takeIf { it.isNotBlank() } ?: googleEmail) else null,
                        friendState = friendState,
                        onAddFriend = if (!isSelf && friendState == com.example.ui.components.ProfileFriendState.NONE) {
                            { viewModel.sendFriendRequest(profile, targetEntry) }
                        } else null,
                        onConfirmFriend = if (!isSelf && friendState == com.example.ui.components.ProfileFriendState.INCOMING_PENDING && matchingFriendship != null) {
                            { viewModel.acceptFriendRequest(matchingFriendship.id, profile) }
                        } else null,
                        onMessageClick = if (!isSelf) {
                            {
                                currentTab = WyzeTab.CHATS
                                viewModel.startChatWith(
                                    me = profile,
                                    peer = targetEntry
                                )
                            }
                        } else null,
                        onPhotoClick = { url -> viewModel.openProfilePhotoLightbox(url) },
                        onDismiss = viewModel::closeViewedProfile
                    )
                }

                // Dedicated Editable Profile Screen Dialog (includes Friends & Requests button)
                if (showProfileScreen) {
                    ProfileScreenDialog(
                        profile = profile,
                        email = profile.email?.takeIf { it.isNotBlank() } ?: googleEmail,
                        mutualFriendsCount = mutualFriendsCount,
                        pendingFriendRequestsCount = pendingFriendRequestsCount,
                        isSaving = isSavingProfile,
                        errorMessage = profileError,
                        onOpenFriends = { showFriendsScreen = true },
                        onSaveProfile = { dn, un, onDone ->
                            viewModel.updateProfile(profile, dn, un, onDone)
                        },
                        onUploadPhoto = { uri -> viewModel.updateProfilePhoto(context, profile, uri) },
                        onRemovePhoto = { viewModel.removeProfilePhoto(profile) },
                        onNotice = viewModel::showToast,
                        onDismiss = {
                            viewModel.clearProfileError()
                            showProfileScreen = false
                        }
                    )
                }

                // Friends & Pending Requests Screen Dialog
                if (showFriendsScreen) {
                    FriendsScreenDialog(
                        me = profile,
                        friendships = friendships,
                        peerPresenceMap = peerPresenceMap,
                        nowMs = nowMs,
                        onLookupUsername = viewModel::lookupUserDirect,
                        onSendRequest = { entry -> viewModel.sendFriendRequest(profile, entry) },
                        onAcceptRequest = { pairId -> viewModel.acceptFriendRequest(pairId, profile) },
                        onDeclineOrRemove = { pairId, label -> viewModel.removeOrDeclineFriendship(pairId, label) },
                        onOpenChat = { entry ->
                            showFriendsScreen = false
                            currentTab = WyzeTab.CHATS
                            viewModel.startChatWith(profile, entry)
                        },
                        onDismiss = { showFriendsScreen = false }
                    )
                }

                // Story Creation Dialog
                if (showCreateStory) {
                    CreateStoryDialog(
                        isPublishing = isPublishingStory,
                        onPostTextStory = { txt, hex ->
                            viewModel.postTextStory(profile, txt, hex) { showCreateStory = false }
                        },
                        onPostImageStory = { uri, cap ->
                            viewModel.postImageStory(context, profile, uri, cap) { showCreateStory = false }
                        },
                        onPostVideoStory = { uri, cap ->
                            viewModel.postVideoStory(context, profile, uri, cap) { showCreateStory = false }
                        },
                        onDismiss = { showCreateStory = false }
                    )
                }

                // Story Viewer Dialog with Viewers List
                val activeStoryGroup: StoryGroup? = activeStoryAuthorId?.let { id ->
                    storyGroups.firstOrNull { it.authorId == id }
                }
                if (activeStoryGroup != null) {
                    StoryViewerDialog(
                        group = activeStoryGroup,
                        myUid = profile.userId,
                        resolveViewers = { viewerUids ->
                            viewModel.resolveStoryViewers(viewerUids, profile.userId)
                        },
                        onViewed = viewModel::markStoryViewed,
                        onDelete = { story ->
                            viewModel.deleteStory(story.id) {
                                if (activeStoryGroup.stories.size <= 1) activeStoryAuthorId = null
                            }
                        },
                        onViewAuthorProfile = {
                            activeStoryAuthorId = null
                            viewModel.viewProfile(
                                ViewedUserProfile(
                                    userId = activeStoryGroup.authorId,
                                    username = activeStoryGroup.authorUsername,
                                    displayName = activeStoryGroup.authorDisplayName,
                                    initials = activeStoryGroup.authorInitials,
                                    photoUrl = activeStoryGroup.authorPhotoUrl
                                )
                            )
                        },
                        onAddAnotherStory = {
                            activeStoryAuthorId = null
                            showCreateStory = true
                        },
                        onDismiss = { activeStoryAuthorId = null }
                    )
                }

                // Voice Call Overlay (1-on-1 & Group Voice, minimizable, Add People)
                VoiceCallOverlay(
                    call = callState,
                    groupCall = groupCallState,
                    availablePeople = availableCallPeople,
                    onAccept = {
                        runWithCallMic { voiceCallManager.acceptIncomingCall() }
                    },
                    onDecline = voiceCallManager::declineIncomingCall,
                    onEnd = { voiceCallManager.endCurrentCall() },
                    onToggleMute = voiceCallManager::toggleMute,
                    onToggleSpeaker = voiceCallManager::toggleSpeaker,
                    onAcceptGroup = {
                        runWithCallMic { groupCallManager.acceptIncoming() }
                    },
                    onDeclineGroup = groupCallManager::declineIncoming,
                    onLeaveGroup = groupCallManager::leaveCall,
                    onToggleGroupMute = groupCallManager::toggleMute,
                    onToggleGroupSpeaker = groupCallManager::toggleSpeaker,
                    onAddParticipant = { person ->
                        runWithCallMic {
                            if (groupCallState.phase != CallPhase.IDLE && groupCallState.phase != CallPhase.ENDED) {
                                groupCallManager.inviteParticipant(person)
                            } else if (callState.phase != CallPhase.IDLE && callState.peerUid.isNotBlank()) {
                                val currentPeer = GroupCallParticipant(
                                    uid = callState.peerUid,
                                    displayName = callState.peerDisplayName,
                                    username = callState.peerUsername,
                                    initials = callState.peerInitials,
                                    photoUrl = callState.peerPhotoUrl
                                )
                                voiceCallManager.endCurrentCall()
                                groupCallManager.startAdHocGroupCall(
                                    me = profile,
                                    callTitle = "${currentPeer.displayName}, ${person.displayName}",
                                    invitees = listOf(currentPeer, person),
                                    delayStartMs = 350L
                                )
                            }
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun TabBadgeIcon(
    icon: ImageVector,
    contentDescription: String,
    badgeCount: Int,
    sizeDp: Int
) {
    if (badgeCount > 0) {
        BadgedBox(
            badge = {
                Badge(
                    containerColor = CrimsonPrimary,
                    contentColor = Color.White
                ) {
                    Text(
                        text = if (badgeCount > 99) "99+" else badgeCount.toString(),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp)
                    )
                }
            }
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                modifier = Modifier.size(sizeDp.dp)
            )
        }
    } else {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = Modifier.size(sizeDp.dp)
        )
    }
}

@Composable
private fun EmptyChatDetailPlaceholder() {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier.fillMaxSize().padding(32.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(CrimsonContainer.copy(alpha = 0.45f))
        ) {
            Icon(
                imageVector = Icons.Rounded.ChatBubbleOutline,
                contentDescription = null,
                tint = CrimsonSoft,
                modifier = Modifier.size(34.dp)
            )
        }
        Spacer(Modifier.height(14.dp))
        Text(
            text = "Select a conversation",
            style = MaterialTheme.typography.titleLarge,
            color = TextPrimary
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "Or search an exact @username to start a new private chat or group.",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary
        )
    }
}
