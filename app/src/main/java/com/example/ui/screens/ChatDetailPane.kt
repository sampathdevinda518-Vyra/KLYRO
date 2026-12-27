package com.example.ui.screens

import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.media.VoicePlaybackState
import com.example.model.ChatHelpers
import com.example.model.ChatMessage
import com.example.model.Conversation
import com.example.model.ReplyTarget
import com.example.model.UiState
import com.example.model.UserPresence
import com.example.model.UserProfile
import com.example.model.ViewedUserProfile
import com.example.ui.components.ChatAvatar
import com.example.ui.components.MessageActionDialog
import com.example.ui.components.WyzeChatComposer
import com.example.ui.components.WyzeMessageBubble
import com.example.ui.state.VoiceDraftState
import com.example.ui.theme.CrimsonContainer
import com.example.ui.theme.CrimsonPrimary
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun ChatDetailPane(
    me: UserProfile,
    conversation: Conversation,
    peerPresence: UserPresence?,
    nowMs: Long,
    messagesState: UiState<List<ChatMessage>>,
    currentPageLimit: Long,
    draftText: String,
    onDraftChange: (String) -> Unit,
    onTypingChanged: (Boolean) -> Unit,
    onLoadOlder: () -> Unit,
    voiceDraft: VoiceDraftState,
    voicePlayback: VoicePlaybackState,
    isSendingMedia: Boolean,
    showBackButton: Boolean,
    onBack: () -> Unit,
    onSendText: (String, ReplyTarget?) -> Unit,
    onSendPhoto: (Uri, String?, ReplyTarget?) -> Unit,
    onSendVideo: (Uri, String?, ReplyTarget?) -> Unit,
    onStartRecording: () -> Unit,
    onStopRecording: () -> Unit,
    onCancelVoiceNote: () -> Unit,
    onToggleVoicePreview: () -> Unit,
    onSendVoicePreview: (ReplyTarget?) -> Unit,
    onToggleVoicePlay: (ChatMessage) -> Unit,
    onSeekVoice: (String, Float) -> Unit,
    onToggleReaction: (ChatMessage, String) -> Unit,
    onEditMessage: (String, String) -> Unit,
    onDeleteMessage: (String) -> Unit,
    onOpenLightbox: (String) -> Unit,
    onOpenVideoLightbox: (String) -> Unit,
    onViewProfile: (ViewedUserProfile) -> Unit,
    onMarkRead: (List<ChatMessage>) -> Unit,
    onStartVoiceCall: () -> Unit,
    isCallActive: Boolean,
    onPermissionDeniedToast: (String) -> Unit,
    modifier: Modifier = Modifier,
    onSendFile: (Uri, ReplyTarget?) -> Unit = { _, _ -> },
    onOpenEncryptedLightbox: ((String, String, Map<String, Map<String, String>>) -> Unit)? = null,
    onOpenEncryptedVideo: ((ChatMessage) -> Unit)? = null,
    onOpenFile: ((ChatMessage) -> Unit)? = null,
    onMentionClick: ((String) -> Unit)? = null,
    onForwardMessage: ((ChatMessage) -> Unit)? = null,
    onDownloadMedia: ((ChatMessage) -> Unit)? = null
) {
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val inputFocusRequester = remember { FocusRequester() }

    var showSearch by remember(conversation.id) { mutableStateOf(false) }
    var searchQuery by remember(conversation.id) { mutableStateOf("") }
    var replyTarget by remember(conversation.id) { mutableStateOf<ReplyTarget?>(null) }
    var actionTarget by remember(conversation.id) { mutableStateOf<ChatMessage?>(null) }
    var highlightedMessageId by remember(conversation.id) { mutableStateOf<String?>(null) }
    var unseenBelowCount by remember(conversation.id) { mutableIntStateOf(0) }
    var prevLastId by remember(conversation.id) { mutableStateOf<String?>(null) }

    val allMessages = (messagesState as? UiState.Success)?.data ?: emptyList()
    val displayedMessages = remember(allMessages, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) allMessages
        else allMessages.filter { !it.isDeleted && (it.text?.contains(q, ignoreCase = true) == true) }
    }

    val isNearBottom by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            info.totalItemsCount == 0 || lastVisible >= info.totalItemsCount - 3
        }
    }

    // Smart auto-scroll: only jump on initial load or when a genuinely new message arrives
    LaunchedEffect(allMessages.lastOrNull()?.id, conversation.id) {
        if (allMessages.isEmpty()) return@LaunchedEffect
        val latest = allMessages.last()
        val isInitialLoad = prevLastId == null
        val isNewMessage = latest.id != prevLastId
        if (!isNewMessage) return@LaunchedEffect
        prevLastId = latest.id

        if (isInitialLoad) {
            if (displayedMessages.isNotEmpty() && searchQuery.isBlank()) {
                listState.scrollToItem(displayedMessages.lastIndex)
            }
            unseenBelowCount = 0
            onMarkRead(allMessages)
        } else if (latest.senderId == me.userId || isNearBottom) {
            if (displayedMessages.isNotEmpty() && searchQuery.isBlank()) {
                listState.animateScrollToItem(displayedMessages.lastIndex)
            }
            unseenBelowCount = 0
            onMarkRead(allMessages)
        } else {
            unseenBelowCount += 1
        }
    }

    val unreadPeerCount = remember(allMessages, me.userId) {
        allMessages.count { it.senderId != me.userId && me.userId !in it.readBy }
    }

    LaunchedEffect(unreadPeerCount, conversation.id) {
        if (unreadPeerCount > 0 && (isNearBottom || prevLastId == null)) {
            onMarkRead(allMessages)
        }
    }

    LaunchedEffect(isNearBottom) {
        if (isNearBottom && (unseenBelowCount > 0 || unreadPeerCount > 0)) {
            unseenBelowCount = 0
            onMarkRead(allMessages)
        }
    }

    val scrollToMessage: (String) -> Unit = { targetId ->
        val idx = displayedMessages.indexOfFirst { it.id == targetId }
        if (idx >= 0) {
            scope.launch {
                listState.animateScrollToItem(idx)
                highlightedMessageId = targetId
                delay(1600L)
                if (highlightedMessageId == targetId) highlightedMessageId = null
            }
        } else {
            onPermissionDeniedToast("Original message is earlier — tap Load older messages.")
        }
    }

    val peerName = conversation.peerDisplayName(me.userId)
    val peerUsername = conversation.peerUsername(me.userId)
    val peerInitials = conversation.peerInitials(me.userId)
    val peerPhotoUrl = conversation.peerPhotoUrl(me.userId)
    val isPeerTyping = conversation.isPeerTyping(me.userId, nowMs)
    val isPeerOnline = ChatHelpers.isEffectivelyOnline(peerPresence, nowMs)

    Column(
        modifier = modifier.fillMaxSize()
    ) {
        // Top Header with voice call icon (voice-only) + search
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
                .fillMaxWidth()
                .background(ObsidianSurface.copy(alpha = 0.90f))
                .padding(horizontal = 6.dp, vertical = 8.dp)
        ) {
            if (showBackButton) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("chat_back_btn")) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to messages", tint = TextPrimary)
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp),
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable {
                        onViewProfile(
                            ViewedUserProfile(
                                userId = conversation.peerUid(me.userId),
                                username = peerUsername,
                                displayName = peerName,
                                initials = peerInitials,
                                photoUrl = peerPhotoUrl
                            )
                        )
                    }
                    .padding(vertical = 2.dp, horizontal = 4.dp)
                    .testTag("chat_header_profile_btn")
            ) {
                ChatAvatar(
                    initials = peerInitials,
                    photoUrl = peerPhotoUrl,
                    size = 40.dp,
                    showOnlineDot = true,
                    isOnline = isPeerOnline
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = peerName,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = when {
                            isPeerTyping -> "typing…"
                            peerPresence != null -> ChatHelpers.formatPresenceLabel(peerPresence, nowMs)
                            else -> "@$peerUsername"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = when {
                            isPeerTyping -> SuccessGreen
                            isPeerOnline -> SuccessGreen
                            else -> CrimsonSoft
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            IconButton(
                onClick = {
                    showSearch = !showSearch
                    if (!showSearch) searchQuery = ""
                },
                modifier = Modifier.size(48.dp).testTag("chat_search_toggle_btn")
            ) {
                Icon(
                    imageVector = if (showSearch) Icons.Rounded.Close else Icons.Rounded.Search,
                    contentDescription = if (showSearch) "Close message search" else "Search messages",
                    tint = if (showSearch) CrimsonPrimary else TextSecondary,
                    modifier = Modifier.size(21.dp)
                )
            }
            IconButton(
                onClick = onStartVoiceCall,
                enabled = !isCallActive,
                modifier = Modifier.size(48.dp).testTag("chat_voice_call_btn")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Call,
                    contentDescription = "Start voice call",
                    tint = if (isCallActive) TextTertiary else CrimsonSoft,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        AnimatedVisibility(visible = showSearch) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search messages in this chat…", color = TextTertiary) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(18.dp)) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear search", tint = TextSecondary, modifier = Modifier.size(18.dp))
                        }
                    }
                },
                singleLine = true,
                colors = wyzeTextFieldColors(),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .testTag("chat_search_input")
            )
        }

        HorizontalDivider(color = ObsidianBorder.copy(alpha = 0.65f))

        if (isSendingMedia) {
            LinearProgressIndicator(
                color = CrimsonPrimary,
                trackColor = CrimsonContainer.copy(alpha = 0.35f),
                modifier = Modifier.fillMaxWidth()
            )
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (messagesState) {
                UiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = CrimsonPrimary)
                }

                is UiState.Error -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(messagesState.message, style = MaterialTheme.typography.bodySmall, color = CrimsonSoft)
                }

                is UiState.Success -> {
                    if (displayedMessages.isEmpty()) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier.fillMaxSize().padding(24.dp)
                        ) {
                            ChatAvatar(initials = peerInitials, photoUrl = peerPhotoUrl, size = 64.dp)
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = if (searchQuery.isNotBlank()) "No matching messages" else "Say hello to $peerName",
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary
                            )
                            Text(
                                text = if (searchQuery.isNotBlank()) "Try another search word." else "Send a message, voice note, photo, or video.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    } else {
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            if (searchQuery.isBlank() && allMessages.size >= currentPageLimit && currentPageLimit < 400L) {
                                item(key = "load_older_dm") {
                                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                        TextButton(onClick = onLoadOlder) {
                                            Text("Load older messages", color = CrimsonSoft)
                                        }
                                    }
                                }
                            }
                            items(
                                items = displayedMessages,
                                key = { it.id },
                                contentType = { it.messageType }
                            ) { msg ->
                                val isMine = msg.senderId == me.userId
                                val isReadByPeer = msg.readBy.any { it != me.userId }
                                WyzeMessageBubble(
                                    message = msg,
                                    myUid = me.userId,
                                    isMine = isMine,
                                    isReadByPeer = isReadByPeer,
                                    showSenderName = false,
                                    senderDisplayName = if (isMine) me.displayName else peerName,
                                    avatarInitials = if (isMine) me.avatarInitials else peerInitials,
                                    avatarPhotoUrl = if (isMine) me.photoUrl else peerPhotoUrl,
                                    isHighlighted = highlightedMessageId == msg.id,
                                    voicePlayback = voicePlayback,
                                    onToggleVoicePlay = { onToggleVoicePlay(msg) },
                                    onSeekVoice = { frac -> onSeekVoice(msg.id, frac) },
                                    onOpenLightbox = onOpenLightbox,
                                    onOpenVideoLightbox = onOpenVideoLightbox,
                                    onSwipeReply = { target ->
                                        replyTarget = target
                                        runCatching { inputFocusRequester.requestFocus() }
                                    },
                                    onTapReplyQuote = scrollToMessage,
                                    onLongPressMessage = { actionTarget = it },
                                    onToggleReaction = { emoji -> onToggleReaction(msg, emoji) },
                                    chatId = conversation.id,
                                    onAvatarClick = {
                                        onViewProfile(
                                            ViewedUserProfile(
                                                userId = conversation.peerUid(me.userId),
                                                username = peerUsername,
                                                displayName = peerName,
                                                initials = peerInitials,
                                                photoUrl = peerPhotoUrl
                                            )
                                        )
                                    },
                                    onOpenEncryptedLightbox = onOpenEncryptedLightbox,
                                    onOpenEncryptedVideo = onOpenEncryptedVideo,
                                    onOpenFile = onOpenFile,
                                    isPeerOnline = isPeerOnline,
                                    onMentionClick = onMentionClick
                                )
                            }
                        }
                    }
                }
            }

            // Floating "New messages" smart auto-scroll pill
            if (!isNearBottom && displayedMessages.isNotEmpty() && searchQuery.isBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 12.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(CrimsonPrimary)
                        .clickable {
                            scope.launch {
                                listState.animateScrollToItem(displayedMessages.lastIndex)
                                unseenBelowCount = 0
                                onMarkRead(allMessages)
                            }
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                        .testTag("scroll_new_messages_btn")
                ) {
                    Icon(Icons.Rounded.ArrowDownward, contentDescription = "Jump to latest", tint = Color.White, modifier = Modifier.size(16.dp))
                    Text(
                        text = if (unseenBelowCount > 0) "$unseenBelowCount new message${if (unseenBelowCount == 1) "" else "s"}" else "Latest",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = Color.White
                    )
                }
            }
        }

        WyzeChatComposer(
            draftText = draftText,
            onDraftChange = { next ->
                onDraftChange(next)
                onTypingChanged(next.isNotBlank())
            },
            replyTarget = replyTarget,
            onCancelReply = { replyTarget = null },
            voiceDraft = voiceDraft,
            voicePlayback = voicePlayback,
            isSendingMedia = isSendingMedia,
            focusRequester = inputFocusRequester,
            onSendText = { txt ->
                val target = replyTarget
                onSendText(txt, target)
                onDraftChange("")
                onTypingChanged(false)
                replyTarget = null
            },
            onSendPhoto = { uri, cap ->
                val target = replyTarget
                onSendPhoto(uri, cap, target)
                replyTarget = null
            },
            onSendVideo = { uri, cap ->
                val target = replyTarget
                onSendVideo(uri, cap, target)
                replyTarget = null
            },
            onStartRecording = onStartRecording,
            onStopRecording = onStopRecording,
            onCancelVoiceNote = onCancelVoiceNote,
            onToggleVoicePreview = onToggleVoicePreview,
            onSendVoicePreview = {
                val target = replyTarget
                onSendVoicePreview(target)
                replyTarget = null
            },
            onSeekVoice = onSeekVoice,
            onPermissionDeniedToast = onPermissionDeniedToast,
            onSendFile = { uri ->
                val target = replyTarget
                onSendFile(uri, target)
                replyTarget = null
            }
        )
    }

    actionTarget?.let { msg ->
        val isMine = msg.senderId == me.userId
        MessageActionDialog(
            message = msg,
            myUid = me.userId,
            isMine = isMine,
            senderDisplayName = if (isMine) me.displayName else peerName,
            onReact = { emoji -> onToggleReaction(msg, emoji) },
            onReply = { target ->
                replyTarget = target
                runCatching { inputFocusRequester.requestFocus() }
            },
            onEdit = { newText -> onEditMessage(msg.id, newText) },
            onDeleteConfirm = { onDeleteMessage(msg.id) },
            onDismiss = { actionTarget = null },
            onForward = onForwardMessage?.let { fn -> { fn(msg) } },
            onDownload = onDownloadMedia?.let { fn -> { fn(msg) } }
        )
    }
}
