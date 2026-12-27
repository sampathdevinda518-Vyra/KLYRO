package com.example.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Forward
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.InsertEmoticon
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import com.example.media.FreeCloudImageService
import com.example.media.MediaCompression
import com.example.media.PhotoLoadState
import com.example.media.VoicePlaybackState
import com.example.model.ChatHelpers
import com.example.model.ChatMessage
import com.example.model.MessageType
import com.example.model.ReplyTarget
import com.example.model.VisualMode
import com.example.security.AppLockManager
import com.example.ui.state.ChatViewModel
import com.example.ui.state.VoiceDraftState
import com.example.ui.theme.CrimsonContainer
import com.example.ui.theme.CrimsonDeep
import com.example.ui.theme.CrimsonPrimary
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceElevated
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary
import kotlin.math.roundToInt

private val QUICK_REACTIONS = listOf("❤️", "👍", "😂", "😮", "😢", "🔥")
private val SEEN_TICK_COLOR = Color(0xFF38BDF8)
private val BUBBLE_OUT_START = Color(0xFFF20F16)
private val BUBBLE_OUT_END = Color(0xFF9E0B10)
private val BUBBLE_IN_BG = Color(0xFF141416)
private val COMPOSER_PILL_BG = Color(0xFF111113)
private val COMPOSER_SEND_RED = Color(0xFFEF0F15)

/**
 * Shared message bubble used in both 1-on-1 DMs and Group chats.
 * Supports: swipe-to-reply, tap quoted reply to jump/highlight, emoji reactions,
 * soft-delete ("This message was deleted"), "edited" label, colored double seen ticks,
 * optional sender name label for group chats, and voice/image/video rendering.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun WyzeMessageBubble(
    message: ChatMessage,
    myUid: String,
    isMine: Boolean,
    isReadByPeer: Boolean,
    showSenderName: Boolean,
    senderDisplayName: String,
    avatarInitials: String,
    avatarPhotoUrl: String?,
    isHighlighted: Boolean,
    voicePlayback: VoicePlaybackState,
    onToggleVoicePlay: () -> Unit,
    onSeekVoice: (Float) -> Unit,
    onOpenLightbox: (String) -> Unit,
    onOpenVideoLightbox: (String) -> Unit,
    onSwipeReply: (ReplyTarget) -> Unit,
    onTapReplyQuote: (String) -> Unit,
    onLongPressMessage: (ChatMessage) -> Unit,
    onToggleReaction: (String) -> Unit,
    modifier: Modifier = Modifier,
    chatId: String = "",
    onAvatarClick: (() -> Unit)? = null,
    onOpenEncryptedLightbox: ((String, String, Map<String, Map<String, String>>) -> Unit)? = null,
    onOpenEncryptedVideo: ((ChatMessage) -> Unit)? = null,
    onOpenFile: ((ChatMessage) -> Unit)? = null,
    isPeerOnline: Boolean = false,
    onMentionClick: ((String) -> Unit)? = null
) {
    val visualMode = LocalVisualMode.current
    var dragOffsetX by remember(message.id) { mutableFloatStateOf(0f) }
    val animatedOffset = if (visualMode == VisualMode.PERFORMANCE) {
        dragOffsetX
    } else {
        animateFloatAsState(targetValue = dragOffsetX, label = "swipe_reply_offset").value
    }
    val swipeThreshold = 90f

    val emojiOnlyList = remember(message.type, message.text, message.isDeleted) {
        if (!message.isDeleted && message.messageType == MessageType.TEXT) {
            ChatHelpers.extractEmojiOnlyList(message.text)
        } else null
    }
    val isFramelessPhoto = !message.isDeleted &&
        message.messageType == MessageType.IMAGE &&
        !message.hasReply &&
        message.text.isNullOrBlank() &&
        !(showSenderName && !isMine)

    val bubbleShape = remember(isMine) {
        RoundedCornerShape(
            topStart = if (isMine) 26.dp else 4.dp,
            topEnd = if (isMine) 4.dp else 26.dp,
            bottomStart = 26.dp,
            bottomEnd = 26.dp
        )
    }

    val formattedTime = remember(message.id, message.createdAt) {
        ChatHelpers.formatTime(message.createdAt)
    }

    val reactionCounts = remember(message.reactions) {
        message.reactions.values
            .filter { it.isNotBlank() }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
    }
    val myReaction = message.reactions[myUid]

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(
                if (isHighlighted) CrimsonPrimary.copy(alpha = 0.22f) else Color.Transparent,
                RoundedCornerShape(14.dp)
            )
            .padding(vertical = if (isHighlighted) 3.dp else 0.dp)
    ) {
        if (animatedOffset > 16f) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.Reply,
                contentDescription = null,
                tint = if (animatedOffset >= swipeThreshold) CrimsonPrimary else TextTertiary,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 10.dp)
                    .size(22.dp)
            )
        }

        Column(
            horizontalAlignment = if (isMine) Alignment.End else Alignment.Start,
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { translationX = animatedOffset }
                .draggable(
                    orientation = Orientation.Horizontal,
                    enabled = !message.isDeleted,
                    state = rememberDraggableState { delta ->
                        val next = (dragOffsetX + delta).coerceIn(0f, 130f)
                        dragOffsetX = next
                    },
                    onDragStopped = {
                        if (dragOffsetX >= swipeThreshold && !message.isDeleted) {
                            onSwipeReply(
                                ReplyTarget(
                                    messageId = message.id,
                                    senderName = if (isMine) "You" else senderDisplayName,
                                    preview = ChatHelpers.messagePreviewFor(message),
                                    type = message.messageType
                                )
                            )
                        }
                        dragOffsetX = 0f
                    }
                )
        ) {
            Row(
                horizontalArrangement = if (isMine) Arrangement.End else Arrangement.Start,
                verticalAlignment = Alignment.Bottom,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (!isMine) {
                    Box(
                        modifier = Modifier
                            .padding(end = 6.dp, bottom = 2.dp)
                            .clip(CircleShape)
                            .clickable(enabled = onAvatarClick != null) { onAvatarClick?.invoke() }
                    ) {
                        ChatAvatar(
                            initials = avatarInitials,
                            photoUrl = avatarPhotoUrl,
                            size = 26.dp,
                            accent = false
                        )
                    }
                }
                Column(
                    modifier = Modifier
                        .widthIn(min = if (isFramelessPhoto) 0.dp else 90.dp, max = 290.dp)
                        .then(
                            when {
                                isFramelessPhoto -> Modifier
                                emojiOnlyList != null && !message.hasReply ->
                                    Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                else -> Modifier
                                    .clip(bubbleShape)
                                    .then(
                                        when {
                                            message.isDeleted -> Modifier
                                                .background(Color.White.copy(alpha = 0.05f), bubbleShape)
                                                .border(1.dp, Color.White.copy(alpha = 0.08f), bubbleShape)
                                            isMine -> Modifier
                                                .background(
                                                    Brush.linearGradient(listOf(BUBBLE_OUT_START, BUBBLE_OUT_END)),
                                                    bubbleShape
                                                )
                                            else -> Modifier
                                                .background(BUBBLE_IN_BG, bubbleShape)
                                                .border(1.dp, Color.White.copy(alpha = 0.06f), bubbleShape)
                                        }
                                    )
                                    .padding(start = 14.dp, end = 12.dp, top = 9.dp, bottom = 7.dp)
                            }
                        )
                        .combinedClickable(
                            onClick = { if (!message.isDeleted) onLongPressMessage(message) },
                            onLongClick = { if (!message.isDeleted) onLongPressMessage(message) }
                        ),
                    verticalArrangement = Arrangement.spacedBy(if (isFramelessPhoto) 0.dp else 5.dp)
                ) {
                    if (showSenderName && !isMine && !message.isDeleted) {
                        Text(
                            text = senderDisplayName,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = CrimsonSoft,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (!message.isDeleted && message.hasReply) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.Black.copy(alpha = 0.25f))
                                .clickable { message.replyToId?.let(onTapReplyQuote) }
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(28.dp)
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(if (isMine) Color.White.copy(alpha = 0.8f) else CrimsonPrimary)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = message.replyToSenderName ?: "Message",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (isMine) Color.White else CrimsonSoft,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = message.replyToPreview.orEmpty(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.72f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    if (message.isDeleted) {
                        Text(
                            text = "This message was deleted",
                            style = MaterialTheme.typography.bodySmall.copy(fontStyle = FontStyle.Italic),
                            color = TextTertiary
                        )
                    } else when (message.messageType) {
                        MessageType.IMAGE -> {
                            val imgSource = message.imageUrl?.takeIf { it.isNotBlank() } ?: message.imageBase64
                            if (!imgSource.isNullOrBlank()) {
                                val ctx = LocalContext.current
                                var retryTick by remember(message.id) { mutableIntStateOf(0) }
                                val loadState by produceState<PhotoLoadState>(
                                    initialValue = if (!message.isEncrypted && !imgSource.startsWith("https://")) {
                                        MediaCompression.decodeImageBitmap(message.id, imgSource)
                                            ?.let { PhotoLoadState.Loaded(it) }
                                            ?: PhotoLoadState.Loading
                                    } else PhotoLoadState.Loading,
                                    key1 = message.id,
                                    key2 = imgSource,
                                    key3 = retryTick
                                ) {
                                    if (retryTick > 0) value = PhotoLoadState.Loading
                                    value = if (message.isEncrypted && chatId.isNotBlank()) {
                                        FreeCloudImageService.loadEncryptedImageState(
                                            context = ctx,
                                            cacheKey = "enc_${chatId}_${message.id}",
                                            source = imgSource,
                                            chatId = chatId,
                                            myUid = myUid,
                                            encKeys = message.encKeys
                                        )
                                    } else {
                                        FreeCloudImageService.loadImageState(
                                            context = ctx,
                                            cacheKey = message.id,
                                            source = imgSource,
                                            forceRefresh = retryTick > 0
                                        )
                                    }
                                }
                                when (val st = loadState) {
                                    is PhotoLoadState.Loaded -> {
                                        val naturalRatio = (st.bitmap.width.toFloat() / st.bitmap.height.coerceAtLeast(1).toFloat())
                                            .coerceIn(0.58f, 1.95f)
                                        Box(
                                            modifier = Modifier.clip(RoundedCornerShape(if (isFramelessPhoto) 18.dp else 12.dp))
                                        ) {
                                            Image(
                                                bitmap = st.bitmap,
                                                contentDescription = "Shared photo, tap to zoom",
                                                contentScale = ContentScale.Fit,
                                                filterQuality = androidx.compose.ui.graphics.FilterQuality.High,
                                                modifier = Modifier
                                                    .widthIn(min = 120.dp, max = 270.dp)
                                                    .heightIn(max = 380.dp)
                                                    .aspectRatio(naturalRatio)
                                                    .clip(RoundedCornerShape(if (isFramelessPhoto) 18.dp else 12.dp))
                                                    .combinedClickable(
                                                        onClick = {
                                                            if (message.isEncrypted && chatId.isNotBlank() && onOpenEncryptedLightbox != null) {
                                                                onOpenEncryptedLightbox(imgSource, chatId, message.encKeys)
                                                            } else {
                                                                onOpenLightbox(imgSource)
                                                            }
                                                        },
                                                        onLongClick = { onLongPressMessage(message) }
                                                    )
                                                    .testTag("chat_photo_thumb")
                                            )
                                        if (isFramelessPhoto) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                                modifier = Modifier
                                                    .align(Alignment.BottomEnd)
                                                    .padding(8.dp)
                                                    .clip(RoundedCornerShape(999.dp))
                                                    .background(Color.Black.copy(alpha = 0.6f))
                                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                                            ) {
                                                if (message.isEncrypted) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Lock,
                                                        contentDescription = "Encrypted",
                                                        tint = Color.White.copy(alpha = 0.9f),
                                                        modifier = Modifier.size(10.dp)
                                                    )
                                                }
                                                Text(
                                                    text = formattedTime,
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                    color = Color.White
                                                )
                                                if (isMine) {
                                                    val showDoubleTick = isReadByPeer || isPeerOnline
                                                    Icon(
                                                        imageVector = if (showDoubleTick) Icons.Rounded.DoneAll else Icons.Rounded.Done,
                                                        contentDescription = when {
                                                            isReadByPeer -> "Seen"
                                                            isPeerOnline -> "Delivered"
                                                            else -> "Sent"
                                                        },
                                                        tint = when {
                                                            isReadByPeer -> SEEN_TICK_COLOR
                                                            isPeerOnline -> Color.White.copy(alpha = 0.92f)
                                                            else -> Color.White.copy(alpha = 0.68f)
                                                        },
                                                        modifier = Modifier.size(if (showDoubleTick) 15.dp else 13.dp)
                                                    )
                                                }
                                            }
                                        }
                                        }
                                    }
                                    PhotoLoadState.Loading -> Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(150.dp)
                                            .clip(RoundedCornerShape(if (isFramelessPhoto) 18.dp else 12.dp))
                                            .background(Color.Black.copy(alpha = 0.28f))
                                    ) {
                                        CircularProgressIndicator(color = CrimsonSoft, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
                                    }
                                    is PhotoLoadState.Failed -> Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(120.dp)
                                            .clip(RoundedCornerShape(if (isFramelessPhoto) 18.dp else 12.dp))
                                            .background(Color.Black.copy(alpha = 0.35f))
                                            .clickable { retryTick++ }
                                            .padding(12.dp)
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Icon(Icons.Rounded.BrokenImage, contentDescription = "Retry photo", tint = CrimsonSoft, modifier = Modifier.size(24.dp))
                                            Text(st.reason, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                                        }
                                    }
                                }
                            }
                            message.text?.takeIf { it.isNotBlank() }?.let { caption ->
                                RichMessageText(
                                    text = caption,
                                    isMine = isMine,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextPrimary,
                                    onMentionClick = onMentionClick
                                )
                            }
                        }

                        MessageType.VIDEO -> {
                            message.videoUrl?.takeIf { it.isNotBlank() }?.let { url ->
                                VideoMessageCard(
                                    videoUrl = url,
                                    durationMs = message.videoDurationMs ?: 0L,
                                    onOpenVideo = { rawUrl ->
                                        if (message.isEncrypted && onOpenEncryptedVideo != null) {
                                            onOpenEncryptedVideo(message)
                                        } else {
                                            onOpenVideoLightbox(rawUrl)
                                        }
                                    }
                                )
                            }
                            message.text?.takeIf { it.isNotBlank() }?.let { caption ->
                                RichMessageText(
                                    text = caption,
                                    isMine = isMine,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextPrimary,
                                    onMentionClick = onMentionClick
                                )
                            }
                        }

                        MessageType.FILE -> {
                            val fileName = message.effectiveFileName ?: "Attachment"
                            val sizeBytes = message.effectiveFileSize ?: 0L
                            val sizeLabel = if (sizeBytes >= 1024 * 1024) {
                                String.format(java.util.Locale.US, "%.1f MB", sizeBytes / (1024f * 1024f))
                            } else if (sizeBytes >= 1024) {
                                "${sizeBytes / 1024} KB"
                            } else if (sizeBytes > 0) {
                                "$sizeBytes B"
                            } else "File"
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color.Black.copy(alpha = 0.25f))
                                    .clickable { onOpenFile?.invoke(message) }
                                    .padding(10.dp)
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (isMine) Color.White.copy(alpha = 0.18f) else CrimsonPrimary.copy(alpha = 0.18f))
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.InsertDriveFile,
                                        contentDescription = "File attachment",
                                        tint = Color.White,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = fileName,
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (message.isEncrypted) "$sizeLabel · Encrypted" else sizeLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White.copy(alpha = 0.7f),
                                        maxLines = 1
                                    )
                                }
                            }
                        }

                        MessageType.VOICE -> {
                            val active = voicePlayback.activeMessageId == message.id
                            VoiceNotePlayerRow(
                                isPlaying = active && voicePlayback.isPlaying,
                                positionMs = if (active) voicePlayback.positionMs else 0L,
                                durationMs = message.audioDurationMs ?: 0L,
                                waveform = message.waveform ?: emptyList(),
                                isMine = isMine,
                                onTogglePlay = onToggleVoicePlay,
                                onSeek = onSeekVoice
                            )
                        }

                        else -> {
                            if (emojiOnlyList != null) {
                                AnimatedEmojiRow(emojis = emojiOnlyList)
                            } else {
                                RichMessageText(
                                    text = message.text.orEmpty(),
                                    isMine = isMine,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextPrimary,
                                    onMentionClick = onMentionClick
                                )
                            }
                        }
                    }

                    // Meta row: lock + edited + timestamp + 3-state delivery/seen ticks (hidden on frameless photo-only which overlays pill)
                    if (!isFramelessPhoto) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.End,
                            modifier = Modifier
                                .align(Alignment.End)
                                .padding(top = 2.dp, end = 2.dp)
                        ) {
                            if (message.isEncrypted && !message.isDeleted) {
                                Icon(
                                    imageVector = Icons.Rounded.Lock,
                                    contentDescription = "End-to-end encrypted",
                                    tint = if (isMine) Color.White.copy(alpha = 0.72f) else TextTertiary,
                                    modifier = Modifier.size(11.dp).padding(end = 2.dp)
                                )
                            }
                            if (message.isEdited) {
                                Text(
                                    text = "edited · ",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontStyle = FontStyle.Italic),
                                    color = if (isMine) Color.White.copy(alpha = 0.65f) else TextTertiary
                                )
                            }
                            Text(
                                text = formattedTime,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                color = if (isMine) Color.White.copy(alpha = 0.72f) else TextTertiary
                            )
                            if (isMine && !message.isDeleted) {
                                Spacer(Modifier.size(4.dp))
                                val showDoubleTick = isReadByPeer || isPeerOnline
                                Icon(
                                    imageVector = if (showDoubleTick) Icons.Rounded.DoneAll else Icons.Rounded.Done,
                                    contentDescription = when {
                                        isReadByPeer -> "Seen"
                                        isPeerOnline -> "Delivered"
                                        else -> "Sent"
                                    },
                                    tint = when {
                                        isReadByPeer -> SEEN_TICK_COLOR
                                        isPeerOnline -> Color.White.copy(alpha = 0.92f)
                                        else -> Color.White.copy(alpha = 0.68f)
                                    },
                                    modifier = Modifier.size(if (showDoubleTick) 15.5.dp else 14.dp)
                                )
                            }
                        }
                    }
                }
            }

            if (reactionCounts.isNotEmpty() && !message.isDeleted) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(
                        start = if (isMine) 0.dp else 34.dp,
                        top = 2.dp
                    )
                ) {
                    reactionCounts.forEach { (emoji, count) ->
                        val isMineReaction = emoji == myReaction
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(
                                    if (isMineReaction) CrimsonPrimary.copy(alpha = 0.35f)
                                    else ObsidianSurfaceElevated
                                )
                                .border(
                                    1.dp,
                                    if (isMineReaction) CrimsonPrimary else ObsidianBorder,
                                    RoundedCornerShape(999.dp)
                                )
                                .clickable { onToggleReaction(emoji) }
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(emoji, fontSize = 13.sp)
                            if (count > 1) {
                                Text(
                                    text = "$count",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextPrimary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MessageActionDialog(
    message: ChatMessage,
    myUid: String,
    isMine: Boolean,
    senderDisplayName: String,
    onReact: (String) -> Unit,
    onReply: (ReplyTarget) -> Unit,
    onEdit: (String) -> Unit,
    onDeleteConfirm: () -> Unit,
    onDismiss: () -> Unit,
    onForward: (() -> Unit)? = null,
    onDownload: (() -> Unit)? = null
) {
    val context = LocalContext.current
    var mode by remember { mutableStateOf("MENU") }
    var editedText by remember(message.id, message.text) { mutableStateOf(message.text.orEmpty()) }
    val myCurrentReaction = message.reactions[myUid]
    val firstUrl = remember(message.text) {
        message.text?.let { extractUrlsFromText(it).firstOrNull() }
    }

    when (mode) {
        "EDIT" -> AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = ObsidianSurface,
            title = { Text("Edit Message", color = TextPrimary) },
            text = {
                OutlinedTextField(
                    value = editedText,
                    onValueChange = { if (it.length <= 2000) editedText = it },
                    maxLines = 5,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = CrimsonPrimary,
                        unfocusedBorderColor = ObsidianBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        cursorColor = CrimsonPrimary
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().testTag("edit_message_input")
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (editedText.isNotBlank()) {
                            onEdit(editedText)
                            onDismiss()
                        }
                    },
                    enabled = editedText.isNotBlank() && editedText.trim() != message.text?.trim()
                ) { Text("Save", color = CrimsonPrimary, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { Text("Cancel", color = TextSecondary) }
            }
        )

        "DELETE" -> AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = ObsidianSurface,
            title = { Text("Delete message?", color = TextPrimary) },
            text = {
                Text(
                    "This will replace the message with \"This message was deleted\" for everyone.",
                    color = TextSecondary
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteConfirm()
                        onDismiss()
                    },
                    modifier = Modifier.testTag("confirm_delete_message_btn")
                ) { Text("Delete", color = CrimsonPrimary, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { Text("Cancel", color = TextSecondary) }
            }
        )

        else -> Dialog(onDismissRequest = onDismiss) {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(ObsidianSurface)
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(22.dp))
                    .padding(14.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    QUICK_REACTIONS.forEach { emoji ->
                        val selected = emoji == myCurrentReaction
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(if (selected) CrimsonPrimary.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.05f))
                                .clickable {
                                    onReact(emoji)
                                    onDismiss()
                                }
                        ) {
                            Text(emoji, fontSize = 22.sp)
                        }
                    }
                }
                HorizontalDivider(color = ObsidianBorder.copy(alpha = 0.6f))
                ActionSheetItem(Icons.AutoMirrored.Rounded.Reply, "Reply", TextPrimary) {
                    onReply(
                        ReplyTarget(
                            messageId = message.id,
                            senderName = if (isMine) "You" else senderDisplayName,
                            preview = ChatHelpers.messagePreviewFor(message),
                            type = message.messageType
                        )
                    )
                    onDismiss()
                }
                if (onForward != null) {
                    ActionSheetItem(Icons.Rounded.Forward, "Forward", TextPrimary) {
                        onForward()
                        onDismiss()
                    }
                }
                if (onDownload != null && message.messageType != MessageType.TEXT && message.messageType != MessageType.NONE) {
                    ActionSheetItem(Icons.Rounded.Download, "Download", TextPrimary) {
                        onDownload()
                        onDismiss()
                    }
                }
                if (!message.text.isNullOrBlank()) {
                    ActionSheetItem(Icons.Rounded.ContentCopy, if (firstUrl != null) "Copy link" else "Copy text", TextPrimary) {
                        val copyVal = firstUrl ?: message.text.orEmpty()
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("Message", copyVal))
                        Toast.makeText(context, if (firstUrl != null) "Link copied" else "Text copied", Toast.LENGTH_SHORT).show()
                        onDismiss()
                    }
                }
                if (isMine && message.messageType == MessageType.TEXT) {
                    ActionSheetItem(Icons.Rounded.Edit, "Edit message", TextPrimary) {
                        mode = "EDIT"
                    }
                }
                if (isMine) {
                    ActionSheetItem(Icons.Rounded.DeleteOutline, "Delete message", CrimsonSoft) {
                        mode = "DELETE"
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionSheetItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp)
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, color = tint)
    }
}

@Composable
fun WyzeChatComposer(
    draftText: String,
    onDraftChange: (String) -> Unit,
    replyTarget: ReplyTarget?,
    onCancelReply: () -> Unit,
    voiceDraft: VoiceDraftState,
    voicePlayback: VoicePlaybackState,
    isSendingMedia: Boolean,
    focusRequester: FocusRequester,
    onSendText: (String) -> Unit,
    onSendPhoto: (Uri, String?) -> Unit,
    onSendVideo: (Uri, String?) -> Unit,
    onStartRecording: () -> Unit,
    onStopRecording: () -> Unit,
    onCancelVoiceNote: () -> Unit,
    onToggleVoicePreview: () -> Unit,
    onSendVoicePreview: () -> Unit,
    onSeekVoice: (String, Float) -> Unit,
    onPermissionDeniedToast: (String) -> Unit,
    onSendFile: (Uri) -> Unit = {}
) {
    val context = LocalContext.current
    val visualMode = LocalVisualMode.current
    var showEmoji by remember { mutableStateOf(false) }

    val handlePickedImage: (Uri?) -> Unit = { uri ->
        if (uri != null) {
            val caption = draftText.takeIf { it.isNotBlank() }
            onSendPhoto(uri, caption)
            if (caption != null) onDraftChange("")
        }
    }
    val handlePickedVideo: (Uri?) -> Unit = { uri ->
        if (uri != null) {
            val caption = draftText.takeIf { it.isNotBlank() }
            onSendVideo(uri, caption)
            if (caption != null) onDraftChange("")
        }
    }
    val handlePickedFile: (Uri?) -> Unit = { uri ->
        if (uri != null) onSendFile(uri)
    }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia(), handlePickedImage)
    val photoFallback = rememberLauncherForActivityResult(ActivityResultContracts.GetContent(), handlePickedImage)
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia(), handlePickedVideo)
    val videoFallback = rememberLauncherForActivityResult(ActivityResultContracts.GetContent(), handlePickedVideo)
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument(), handlePickedFile)

    val micPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) onStartRecording()
        else onPermissionDeniedToast("Microphone permission is required to record voice notes.")
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        AnimatedVisibility(visible = replyTarget != null && voiceDraft is VoiceDraftState.Idle) {
            replyTarget?.let { rt ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(ObsidianSurfaceElevated)
                        .border(1.dp, ObsidianBorder.copy(alpha = 0.6f))
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .height(30.dp)
                            .clip(RoundedCornerShape(99.dp))
                            .background(CrimsonPrimary)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Replying to ${rt.senderName}",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = CrimsonSoft
                        )
                        Text(
                            text = rt.preview,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = onCancelReply, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Cancel reply", tint = TextSecondary, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }

        AnimatedVisibility(visible = showEmoji && voiceDraft is VoiceDraftState.Idle) {
            EmojiPickerPanel(
                onEmojiSelected = { emoji ->
                    if (draftText.length + emoji.length <= 2000) {
                        onDraftChange(draftText + emoji)
                    }
                }
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.88f))
                .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            when (voiceDraft) {
                is VoiceDraftState.Recording -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .wyzeGlassCard(visualMode, RoundedCornerShape(22.dp))
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    IconButton(onClick = onCancelVoiceNote, modifier = Modifier.testTag("voice_cancel_btn")) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Cancel recording", tint = CrimsonSoft)
                    }
                    Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(CrimsonPrimary))
                    Text(ChatHelpers.formatDuration(voiceDraft.elapsedMs), style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                    LiveWaveformBar(bars = voiceDraft.liveBars, modifier = Modifier.weight(1f).height(26.dp))
                    IconButton(
                        onClick = onStopRecording,
                        modifier = Modifier.clip(CircleShape).background(CrimsonPrimary).testTag("voice_stop_btn")
                    ) {
                        Icon(Icons.Rounded.Stop, contentDescription = "Stop recording", tint = TextPrimary)
                    }
                }

                is VoiceDraftState.Preview -> {
                    val note = voiceDraft.note
                    val isPlaying = voicePlayback.activeMessageId == ChatViewModel.PREVIEW_PLAY_KEY && voicePlayback.isPlaying
                    val posMs = if (voicePlayback.activeMessageId == ChatViewModel.PREVIEW_PLAY_KEY) voicePlayback.positionMs else 0L
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .wyzeGlassCard(visualMode, RoundedCornerShape(22.dp))
                            .padding(horizontal = 6.dp, vertical = 6.dp)
                    ) {
                        IconButton(onClick = onCancelVoiceNote, modifier = Modifier.testTag("voice_preview_discard_btn")) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Discard voice note", tint = CrimsonSoft)
                        }
                        VoiceNotePlayerRow(
                            isPlaying = isPlaying,
                            positionMs = posMs,
                            durationMs = note.durationMs,
                            waveform = note.waveform,
                            isMine = false,
                            onTogglePlay = onToggleVoicePreview,
                            onSeek = { frac -> onSeekVoice(ChatViewModel.PREVIEW_PLAY_KEY, frac) },
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = onSendVoicePreview,
                            enabled = !isSendingMedia,
                            modifier = Modifier.clip(CircleShape).background(CrimsonPrimary).testTag("voice_preview_send_btn")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Send voice note", tint = TextPrimary)
                        }
                    }
                }

                VoiceDraftState.Idle -> {
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        var showAttachMenu by remember { mutableStateOf(false) }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(999.dp))
                                .background(COMPOSER_PILL_BG)
                                .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(999.dp))
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            IconButton(
                                onClick = { showEmoji = !showEmoji },
                                modifier = Modifier.testTag("emoji_toggle_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.InsertEmoticon,
                                    contentDescription = "Toggle emoji picker",
                                    tint = if (showEmoji) COMPOSER_SEND_RED else Color.White
                                )
                            }
                            OutlinedTextField(
                                value = draftText,
                                onValueChange = { if (it.length <= 2000) onDraftChange(it) },
                                placeholder = { Text("Type a message...", color = Color(0xFF9E9EA4)) },
                                maxLines = 4,
                                keyboardOptions = KeyboardOptions(
                                    capitalization = KeyboardCapitalization.Sentences,
                                    imeAction = ImeAction.Default
                                ),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = Color.Transparent,
                                    unfocusedBorderColor = Color.Transparent,
                                    focusedContainerColor = Color.Transparent,
                                    unfocusedContainerColor = Color.Transparent,
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White,
                                    cursorColor = COMPOSER_SEND_RED
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .focusRequester(focusRequester)
                                    .testTag("chat_message_input")
                            )
                            Box {
                                IconButton(
                                    onClick = {
                                        showEmoji = false
                                        showAttachMenu = true
                                    },
                                    enabled = !isSendingMedia,
                                    modifier = Modifier.testTag("attach_media_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AttachFile,
                                        contentDescription = "Attach photo or video",
                                        tint = if (showAttachMenu) COMPOSER_SEND_RED else Color.White,
                                        modifier = Modifier.graphicsLayer { rotationZ = 40f }
                                    )
                                }
                                DropdownMenu(
                                    expanded = showAttachMenu,
                                    onDismissRequest = { showAttachMenu = false },
                                    containerColor = ObsidianSurface
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Photo", color = TextPrimary) },
                                        leadingIcon = { Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, tint = CrimsonSoft) },
                                        onClick = {
                                            showAttachMenu = false
                                            AppLockManager.suppressNextBackgroundLock = true
                                            runCatching {
                                                photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                            }.onFailure {
                                                runCatching { photoFallback.launch("image/*") }
                                                    .onFailure {
                                                        AppLockManager.suppressNextBackgroundLock = false
                                                        onPermissionDeniedToast("Could not open photo picker.")
                                                    }
                                            }
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Video", color = TextPrimary) },
                                        leadingIcon = { Icon(Icons.Rounded.Videocam, contentDescription = null, tint = CrimsonSoft) },
                                        onClick = {
                                            showAttachMenu = false
                                            AppLockManager.suppressNextBackgroundLock = true
                                            runCatching {
                                                videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                                            }.onFailure {
                                                runCatching { videoFallback.launch("video/*") }
                                                    .onFailure {
                                                        AppLockManager.suppressNextBackgroundLock = false
                                                        onPermissionDeniedToast("Could not open video picker.")
                                                    }
                                            }
                                        }
                                    )
                                }
                            }
                        }

                        if (draftText.isNotBlank()) {
                            IconButton(
                                onClick = {
                                    val toSend = draftText
                                    onSendText(toSend)
                                    showEmoji = false
                                    // Keep keyboard open & focused after sending
                                    runCatching { focusRequester.requestFocus() }
                                },
                                modifier = Modifier
                                    .size(50.dp)
                                    .clip(CircleShape)
                                    .background(COMPOSER_SEND_RED)
                                    .testTag("send_message_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Send,
                                    contentDescription = "Send message",
                                    tint = Color.White,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        } else {
                            IconButton(
                                onClick = {
                                    showEmoji = false
                                    val granted = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.RECORD_AUDIO
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (granted) onStartRecording()
                                    else micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                },
                                modifier = Modifier
                                    .size(50.dp)
                                    .clip(CircleShape)
                                    .background(COMPOSER_SEND_RED)
                                    .testTag("record_voice_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Mic,
                                    contentDescription = "Record voice note",
                                    tint = Color.White,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveWaveformBar(bars: List<Double>, modifier: Modifier = Modifier) {
    val display = if (bars.isEmpty()) List(20) { 0.16 } else bars
    Canvas(modifier = modifier) {
        val count = display.size
        val gap = 2.dp.toPx()
        val width = ((size.width - gap * (count - 1)) / count).coerceAtLeast(2.dp.toPx())
        display.forEachIndexed { i, amp ->
            val h = (size.height * amp.toFloat().coerceIn(0.15f, 1f)).coerceAtLeast(3.dp.toPx())
            drawRoundRect(
                color = CrimsonPrimary,
                topLeft = Offset(i * (width + gap), (size.height - h) / 2f),
                size = Size(width, h),
                cornerRadius = CornerRadius(width / 2f, width / 2f)
            )
        }
    }
}
