package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.window.Dialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.call.CallPhase
import com.example.call.CallUiState
import com.example.call.GroupCallParticipant
import com.example.call.GroupCallUiState
import com.example.ui.theme.CrimsonPrimary
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceElevated
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary
import java.util.Locale
import kotlin.math.roundToInt

private fun formatCallTimer(totalSec: Long): String {
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return String.format(Locale.US, "%02d:%02d", mins, secs)
}

/**
 * Non-blocking, minimizable voice call overlay.
 * When expanded it renders a sleek full-screen crimson obsidian aura with layered pulsing rings
 * and frosted control dock. Pressing Minimize (or Back) collapses it into a draggable floating pill
 * so the user can freely chat, browse groups, and send messages while staying on the call!
 */
@Composable
fun VoiceCallOverlay(
    call: CallUiState,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
    onEnd: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleSpeaker: () -> Unit,
    groupCall: GroupCallUiState? = null,
    availablePeople: List<GroupCallParticipant> = emptyList(),
    onAcceptGroup: (() -> Unit)? = null,
    onDeclineGroup: (() -> Unit)? = null,
    onLeaveGroup: (() -> Unit)? = null,
    onToggleGroupMute: (() -> Unit)? = null,
    onToggleGroupSpeaker: (() -> Unit)? = null,
    onAddParticipant: ((GroupCallParticipant) -> Unit)? = null
) {
    val isGroup = groupCall != null && groupCall.phase != CallPhase.IDLE
    val isOneToOne = call.phase != CallPhase.IDLE
    if (!isOneToOne && !isGroup) return

    val phase = if (isGroup) groupCall!!.phase else call.phase
    val activeCallId = if (isGroup) groupCall!!.callId else call.callId
    val displayName = if (isGroup) groupCall!!.groupName.ifBlank { "Group Voice Call" } else call.peerDisplayName.ifBlank { "KLYRO User" }
    val handleText = if (isGroup) "${groupCall!!.activeUids.size} joined · ${groupCall.participantUids.size} total" else if (call.peerUsername.isNotBlank()) "@${call.peerUsername}" else ""
    val avatarInitials = if (isGroup) groupCall!!.groupName.take(2).uppercase().ifBlank { "GC" } else call.peerInitials
    val avatarPhotoUrl = if (isGroup) groupCall!!.groupPhotoUrl else call.peerPhotoUrl
    val isMuted = if (isGroup) groupCall!!.isMuted else call.isMuted
    val isSpeakerOn = if (isGroup) groupCall!!.isSpeakerOn else call.isSpeakerOn
    val durationSec = if (isGroup) groupCall!!.durationSec else call.durationSec
    val endReason = if (isGroup) groupCall!!.endReason else call.endReason

    val doAccept = { if (isGroup) onAcceptGroup?.invoke() ?: Unit else onAccept() }
    val doDecline = { if (isGroup) onDeclineGroup?.invoke() ?: Unit else onDecline() }
    val doEnd = { if (isGroup) onLeaveGroup?.invoke() ?: Unit else onEnd() }
    val doMute = { if (isGroup) onToggleGroupMute?.invoke() ?: Unit else onToggleMute() }
    val doSpeaker = { if (isGroup) onToggleGroupSpeaker?.invoke() ?: Unit else onToggleSpeaker() }

    var isMinimized by remember(activeCallId) { mutableStateOf(false) }
    var showAddPicker by remember(activeCallId) { mutableStateOf(false) }
    var pillOffsetX by remember { mutableFloatStateOf(0f) }
    var pillOffsetY by remember { mutableFloatStateOf(0f) }

    // If a call ends, briefly show status or reset cleanly
    LaunchedEffect(phase) {
        if (phase == CallPhase.ENDED) {
            isMinimized = false
            showAddPicker = false
            pillOffsetX = 0f
            pillOffsetY = 0f
        }
    }

    val statusText = when (phase) {
        CallPhase.OUTGOING -> "Calling…"
        CallPhase.INCOMING -> if (isGroup) "Incoming group call" else "Incoming voice call"
        CallPhase.CONNECTING -> "Connecting…"
        CallPhase.CONNECTED -> formatCallTimer(durationSec)
        CallPhase.ENDED -> endReason ?: "Call ended"
        CallPhase.IDLE -> ""
    }

    val accentColor = when (phase) {
        CallPhase.CONNECTED -> SuccessGreen
        CallPhase.ENDED -> Color(0xFF52525B)
        else -> CrimsonPrimary
    }

    val pulse = rememberInfiniteTransition(label = "klyro_call_aura")
    val ring1Scale by pulse.animateFloat(
        initialValue = 1f,
        targetValue = if (phase == CallPhase.ENDED) 1f else 1.48f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (phase == CallPhase.CONNECTED) 2400 else 1400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ring1_scale"
    )
    val ring1Alpha by pulse.animateFloat(
        initialValue = if (phase == CallPhase.ENDED) 0f else 0.42f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (phase == CallPhase.CONNECTED) 2400 else 1400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ring1_alpha"
    )
    val ring2Scale by pulse.animateFloat(
        initialValue = 0.96f,
        targetValue = if (phase == CallPhase.ENDED) 0.96f else 1.26f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (phase == CallPhase.CONNECTED) 1800 else 1100, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ring2_scale"
    )
    val ring2Alpha by pulse.animateFloat(
        initialValue = if (phase == CallPhase.ENDED) 0f else 0.5f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (phase == CallPhase.CONNECTED) 1800 else 1100, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ring2_alpha"
    )

    // Back minimizes the call instead of locking the user inside it
    if (!isMinimized && phase != CallPhase.ENDED) {
        BackHandler { isMinimized = true }
    }

    AnimatedContent(
        targetState = isMinimized && phase != CallPhase.ENDED,
        transitionSpec = { (fadeIn(tween(180)) + scaleIn(initialScale = 0.92f)) togetherWith (fadeOut(tween(140)) + scaleOut(targetScale = 0.94f)) },
        modifier = Modifier
            .fillMaxSize()
            .zIndex(50f),
        label = "call_overlay_mode"
    ) { minimized ->
        if (minimized) {
            // Draggable Floating Active-Call Pill — lets the user chat freely while on call
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .padding(top = 8.dp, start = 14.dp, end = 14.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .offset { IntOffset(pillOffsetX.roundToInt(), pillOffsetY.roundToInt()) }
                        .pointerInput(Unit) {
                            detectDragGestures { change, dragAmount ->
                                change.consume()
                                pillOffsetX = (pillOffsetX + dragAmount.x).coerceIn(-360f, 360f)
                                pillOffsetY = (pillOffsetY + dragAmount.y).coerceIn(0f, 1500f)
                            }
                        }
                        .clip(RoundedCornerShape(999.dp))
                        .background(
                            Brush.horizontalGradient(
                                listOf(Color(0xF519080A), Color(0xF50E0E11))
                            )
                        )
                        .border(
                            1.dp,
                            accentColor.copy(alpha = 0.65f),
                            RoundedCornerShape(999.dp)
                        )
                        .clickable { isMinimized = false }
                        .padding(start = 10.dp, end = 8.dp, top = 6.dp, bottom = 6.dp)
                        .testTag("minimized_call_pill")
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(accentColor)
                    )
                    ChatAvatar(
                        initials = avatarInitials,
                        photoUrl = avatarPhotoUrl,
                        size = 34.dp,
                        accent = true
                    )
                    Column(
                        modifier = Modifier.weight(1f, fill = false),
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = displayName,
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (phase == CallPhase.INCOMING) "Incoming call · Tap" else "$statusText · Tap to open",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                            color = accentColor,
                            maxLines = 1
                        )
                    }
                    if (phase == CallPhase.INCOMING) {
                        IconButton(
                            onClick = doAccept,
                            modifier = Modifier
                                .size(48.dp)
                                .padding(4.dp)
                                .clip(CircleShape)
                                .background(SuccessGreen)
                        ) {
                            Icon(Icons.Rounded.Call, contentDescription = "Accept call", tint = Color.White, modifier = Modifier.size(18.dp))
                        }
                    } else {
                        IconButton(
                            onClick = doMute,
                            modifier = Modifier
                                .size(48.dp)
                                .padding(4.dp)
                                .clip(CircleShape)
                                .background(if (isMuted) CrimsonPrimary.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.12f))
                        ) {
                            Icon(
                                imageVector = if (isMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                                contentDescription = if (isMuted) "Unmute" else "Mute",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    IconButton(
                        onClick = if (phase == CallPhase.INCOMING) doDecline else doEnd,
                        modifier = Modifier
                            .size(48.dp)
                            .padding(4.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFE10E14))
                    ) {
                        Icon(Icons.Rounded.CallEnd, contentDescription = "End call", tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                    Icon(
                        imageVector = Icons.Rounded.OpenInFull,
                        contentDescription = "Expand call",
                        tint = TextSecondary,
                        modifier = Modifier
                            .padding(end = 6.dp)
                            .size(16.dp)
                    )
                }
            }
        } else {
            // Sleek Expanded Full-Screen Call View
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0xFF28060A),
                                Color(0xFF0A0305),
                                Color(0xFF000000)
                            )
                        )
                    )
                    .clickable(enabled = false) {}
            ) {
                // Soft ambient radial glow behind avatar
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .offset(y = (-60).dp)
                        .size(340.dp)
                        .background(
                            Brush.radialGradient(
                                listOf(accentColor.copy(alpha = 0.22f), Color.Transparent)
                            ),
                            CircleShape
                        )
                )

                // Top bar: minimize-to-chat button + security pill
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    if (phase != CallPhase.ENDED) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(Color.White.copy(alpha = 0.1f))
                                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(999.dp))
                                .clickable { isMinimized = true }
                                .padding(horizontal = 14.dp)
                                .testTag("voice_call_minimize_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = "Minimize call",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "Chat",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                                color = Color.White
                            )
                        }
                    } else {
                        Spacer(Modifier.width(48.dp))
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color.White.copy(alpha = 0.08f))
                            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(999.dp))
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = if (isGroup) Icons.Rounded.Groups else Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = CrimsonSoft,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = if (isGroup) "GROUP VOICE" else "KLYRO VOICE",
                            style = MaterialTheme.typography.labelSmall.copy(
                                letterSpacing = 1.2.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = Color.White.copy(alpha = 0.88f)
                        )
                    }

                    if (phase != CallPhase.ENDED && onAddParticipant != null) {
                        IconButton(
                            onClick = { showAddPicker = true },
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.1f))
                                .testTag("voice_call_add_people_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PersonAdd,
                                contentDescription = "Add people to call",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    } else {
                        Spacer(Modifier.width(48.dp))
                    }
                }

                // Center hero avatar + pulsing rings + peer details
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .offset(y = (-42).dp)
                        .padding(horizontal = 24.dp)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(196.dp)) {
                        if (phase != CallPhase.ENDED) {
                            Box(
                                modifier = Modifier
                                    .size(132.dp)
                                    .scale(ring1Scale)
                                    .clip(CircleShape)
                                    .background(accentColor.copy(alpha = ring1Alpha * 0.25f))
                                    .border(1.5.dp, accentColor.copy(alpha = ring1Alpha), CircleShape)
                            )
                            Box(
                                modifier = Modifier
                                    .size(132.dp)
                                    .scale(ring2Scale)
                                    .clip(CircleShape)
                                    .border(2.5.dp, accentColor.copy(alpha = ring2Alpha), CircleShape)
                            )
                        }
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(134.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF140709))
                                .border(3.dp, accentColor, CircleShape)
                                .padding(6.dp)
                        ) {
                            ChatAvatar(
                                initials = avatarInitials,
                                photoUrl = avatarPhotoUrl,
                                size = 118.dp,
                                accent = true
                            )
                        }
                    }

                    Spacer(Modifier.height(22.dp))

                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (handleText.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = handleText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextTertiary
                        )
                    }

                    Spacer(Modifier.height(14.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(accentColor.copy(alpha = 0.14f))
                            .border(1.dp, accentColor.copy(alpha = 0.35f), RoundedCornerShape(999.dp))
                            .padding(horizontal = 16.dp, vertical = 7.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(accentColor)
                        )
                        Text(
                            text = when (phase) {
                                CallPhase.CONNECTED -> "Connected · $statusText"
                                else -> statusText
                            },
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = if (phase == CallPhase.CONNECTED) SuccessGreen else if (phase == CallPhase.ENDED) TextSecondary else CrimsonSoft
                        )
                    }

                    if (isGroup && groupCall!!.participantUids.isNotEmpty()) {
                        Spacer(Modifier.height(16.dp))
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(groupCall.participantUids, key = { it }) { uid ->
                                val active = uid in groupCall.activeUids
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(if (active) SuccessGreen.copy(alpha = 0.15f) else Color.White.copy(alpha = 0.08f))
                                        .border(
                                            1.dp,
                                            if (active) SuccessGreen.copy(alpha = 0.5f) else Color.White.copy(alpha = 0.12f),
                                            RoundedCornerShape(999.dp)
                                        )
                                        .padding(start = 4.dp, end = 10.dp, top = 4.dp, bottom = 4.dp)
                                ) {
                                    ChatAvatar(
                                        initials = groupCall.memberInitials[uid] ?: "?",
                                        photoUrl = groupCall.memberPhotos[uid],
                                        size = 24.dp
                                    )
                                    Text(
                                        text = groupCall.memberNames[uid] ?: "Member",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (active) SuccessGreen else TextSecondary,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }

                // Bottom frosted glass control dock
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 42.dp)
                ) {
                    when (phase) {
                        CallPhase.INCOMING -> {
                            Row(
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(32.dp))
                                    .background(Color(0xD9121216))
                                    .border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(32.dp))
                                    .padding(horizontal = 20.dp, vertical = 22.dp)
                            ) {
                                LabeledCallButton(
                                    icon = Icons.Rounded.CallEnd,
                                    label = "Decline",
                                    containerColor = Color(0xFFE50E15),
                                    contentColor = Color.White,
                                    sizeDp = 66,
                                    testTag = "voice_call_decline_btn",
                                    onClick = doDecline
                                )
                                LabeledCallButton(
                                    icon = Icons.Rounded.ChatBubble,
                                    label = "Chat",
                                    containerColor = Color.White.copy(alpha = 0.12f),
                                    contentColor = Color.White,
                                    sizeDp = 54,
                                    testTag = "voice_call_incoming_chat_btn",
                                    onClick = { isMinimized = true }
                                )
                                LabeledCallButton(
                                    icon = Icons.Rounded.Call,
                                    label = "Accept",
                                    containerColor = SuccessGreen,
                                    contentColor = Color.White,
                                    sizeDp = 66,
                                    testTag = "voice_call_accept_btn",
                                    onClick = doAccept
                                )
                            }
                        }

                        CallPhase.ENDED -> Unit

                        else -> {
                            Row(
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(32.dp))
                                    .background(Color(0xD9121216))
                                    .border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(32.dp))
                                    .padding(horizontal = 16.dp, vertical = 20.dp)
                            ) {
                                LabeledCallButton(
                                    icon = if (isMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                                    label = if (isMuted) "Muted" else "Mute",
                                    containerColor = if (isMuted) Color.White else Color.White.copy(alpha = 0.12f),
                                    contentColor = if (isMuted) Color.Black else Color.White,
                                    sizeDp = 54,
                                    testTag = "voice_call_mute_btn",
                                    onClick = doMute
                                )
                                LabeledCallButton(
                                    icon = Icons.Rounded.VolumeUp,
                                    label = "Speaker",
                                    containerColor = if (isSpeakerOn) Color.White else Color.White.copy(alpha = 0.12f),
                                    contentColor = if (isSpeakerOn) Color.Black else Color.White,
                                    sizeDp = 54,
                                    testTag = "voice_call_speaker_btn",
                                    onClick = doSpeaker
                                )
                                LabeledCallButton(
                                    icon = Icons.Rounded.ChatBubble,
                                    label = "Chat",
                                    containerColor = Color.White.copy(alpha = 0.12f),
                                    contentColor = Color.White,
                                    sizeDp = 54,
                                    testTag = "voice_call_chat_btn",
                                    onClick = { isMinimized = true }
                                )
                                LabeledCallButton(
                                    icon = Icons.Rounded.CallEnd,
                                    label = "End",
                                    containerColor = Color(0xFFE50E15),
                                    contentColor = Color.White,
                                    sizeDp = 62,
                                    testTag = "voice_call_end_btn",
                                    onClick = doEnd
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddPicker && onAddParticipant != null) {
        val currentMemberUids = if (isGroup) groupCall!!.participantUids.toSet() else setOf(call.peerUid)
        val invitable = availablePeople.filter { it.uid.isNotBlank() && it.uid !in currentMemberUids }
        Dialog(onDismissRequest = { showAddPicker = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(ObsidianSurface)
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(22.dp))
                    .padding(16.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Add people to call",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary
                    )
                    IconButton(onClick = { showAddPicker = false }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = TextSecondary)
                    }
                }
                Spacer(Modifier.height(8.dp))
                if (invitable.isEmpty()) {
                    Text(
                        text = "No more contacts available to add.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.heightIn(max = 280.dp)
                    ) {
                        items(invitable, key = { it.uid }) { person ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(ObsidianSurfaceElevated.copy(alpha = 0.75f))
                                    .clickable {
                                        onAddParticipant(person)
                                        showAddPicker = false
                                    }
                                    .padding(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                ChatAvatar(initials = person.initials, photoUrl = person.photoUrl, size = 36.dp)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(person.displayName, style = MaterialTheme.typography.bodyMedium, color = TextPrimary, maxLines = 1)
                                    Text("@${person.username}", style = MaterialTheme.typography.labelSmall, color = CrimsonSoft, maxLines = 1)
                                }
                                Icon(Icons.Rounded.PersonAdd, contentDescription = "Add", tint = SuccessGreen, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LabeledCallButton(
    icon: ImageVector,
    label: String,
    containerColor: Color,
    contentColor: Color,
    sizeDp: Int,
    testTag: String,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        IconButton(
            onClick = onClick,
            modifier = Modifier
                .size(sizeDp.dp)
                .clip(CircleShape)
                .background(containerColor)
                .testTag(testTag)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = contentColor,
                modifier = Modifier.size((sizeDp * 0.44f).dp)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary,
            maxLines = 1
        )
    }
}
