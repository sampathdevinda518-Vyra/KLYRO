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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import com.example.ui.theme.CrimsonPrimary
import com.example.ui.theme.CrimsonSoft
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
    onToggleSpeaker: () -> Unit
) {
    if (call.phase == CallPhase.IDLE) return

    var isMinimized by remember(call.callId) { mutableStateOf(false) }
    var pillOffsetX by remember { mutableFloatStateOf(0f) }
    var pillOffsetY by remember { mutableFloatStateOf(0f) }

    // If a call ends, briefly show status or reset cleanly
    LaunchedEffect(call.phase) {
        if (call.phase == CallPhase.ENDED) {
            isMinimized = false
            pillOffsetX = 0f
            pillOffsetY = 0f
        }
    }

    val statusText = when (call.phase) {
        CallPhase.OUTGOING -> "Calling…"
        CallPhase.INCOMING -> "Incoming voice call"
        CallPhase.CONNECTING -> "Connecting…"
        CallPhase.CONNECTED -> formatCallTimer(call.durationSec)
        CallPhase.ENDED -> call.endReason ?: "Call ended"
        CallPhase.IDLE -> ""
    }

    val accentColor = when (call.phase) {
        CallPhase.CONNECTED -> SuccessGreen
        CallPhase.ENDED -> Color(0xFF52525B)
        else -> CrimsonPrimary
    }

    val pulse = rememberInfiniteTransition(label = "klyro_call_aura")
    val ring1Scale by pulse.animateFloat(
        initialValue = 1f,
        targetValue = if (call.phase == CallPhase.ENDED) 1f else 1.48f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (call.phase == CallPhase.CONNECTED) 2400 else 1400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ring1_scale"
    )
    val ring1Alpha by pulse.animateFloat(
        initialValue = if (call.phase == CallPhase.ENDED) 0f else 0.42f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (call.phase == CallPhase.CONNECTED) 2400 else 1400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ring1_alpha"
    )
    val ring2Scale by pulse.animateFloat(
        initialValue = 0.96f,
        targetValue = if (call.phase == CallPhase.ENDED) 0.96f else 1.26f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (call.phase == CallPhase.CONNECTED) 1800 else 1100, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ring2_scale"
    )
    val ring2Alpha by pulse.animateFloat(
        initialValue = if (call.phase == CallPhase.ENDED) 0f else 0.5f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (call.phase == CallPhase.CONNECTED) 1800 else 1100, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ring2_alpha"
    )

    // Back minimizes the call instead of locking the user inside it
    if (!isMinimized && call.phase != CallPhase.ENDED) {
        BackHandler { isMinimized = true }
    }

    AnimatedContent(
        targetState = isMinimized && call.phase != CallPhase.ENDED,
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
                        initials = call.peerInitials,
                        photoUrl = call.peerPhotoUrl,
                        size = 34.dp,
                        accent = true
                    )
                    Column(
                        modifier = Modifier.weight(1f, fill = false),
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = call.peerDisplayName.ifBlank { "Voice Call" },
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (call.phase == CallPhase.INCOMING) "Incoming call · Tap" else "$statusText · Tap to open",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                            color = accentColor,
                            maxLines = 1
                        )
                    }
                    if (call.phase == CallPhase.INCOMING) {
                        IconButton(
                            onClick = onAccept,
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
                            onClick = onToggleMute,
                            modifier = Modifier
                                .size(48.dp)
                                .padding(4.dp)
                                .clip(CircleShape)
                                .background(if (call.isMuted) CrimsonPrimary.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.12f))
                        ) {
                            Icon(
                                imageVector = if (call.isMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                                contentDescription = if (call.isMuted) "Unmute" else "Mute",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    IconButton(
                        onClick = if (call.phase == CallPhase.INCOMING) onDecline else onEnd,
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
                    if (call.phase != CallPhase.ENDED) {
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
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = CrimsonSoft,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = "KLYRO VOICE",
                            style = MaterialTheme.typography.labelSmall.copy(
                                letterSpacing = 1.2.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = Color.White.copy(alpha = 0.88f)
                        )
                    }

                    Spacer(Modifier.width(48.dp))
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
                        if (call.phase != CallPhase.ENDED) {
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
                                initials = call.peerInitials,
                                photoUrl = call.peerPhotoUrl,
                                size = 118.dp,
                                accent = true
                            )
                        }
                    }

                    Spacer(Modifier.height(22.dp))

                    Text(
                        text = call.peerDisplayName.ifBlank { "KLYRO User" },
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (call.peerUsername.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "@${call.peerUsername}",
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
                            text = when (call.phase) {
                                CallPhase.CONNECTED -> "Connected · $statusText"
                                else -> statusText
                            },
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = if (call.phase == CallPhase.CONNECTED) SuccessGreen else if (call.phase == CallPhase.ENDED) TextSecondary else CrimsonSoft
                        )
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
                    when (call.phase) {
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
                                    onClick = onDecline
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
                                    onClick = onAccept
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
                                    icon = if (call.isMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                                    label = if (call.isMuted) "Muted" else "Mute",
                                    containerColor = if (call.isMuted) Color.White else Color.White.copy(alpha = 0.12f),
                                    contentColor = if (call.isMuted) Color.Black else Color.White,
                                    sizeDp = 54,
                                    testTag = "voice_call_mute_btn",
                                    onClick = onToggleMute
                                )
                                LabeledCallButton(
                                    icon = Icons.Rounded.VolumeUp,
                                    label = "Speaker",
                                    containerColor = if (call.isSpeakerOn) Color.White else Color.White.copy(alpha = 0.12f),
                                    contentColor = if (call.isSpeakerOn) Color.Black else Color.White,
                                    sizeDp = 54,
                                    testTag = "voice_call_speaker_btn",
                                    onClick = onToggleSpeaker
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
                                    onClick = onEnd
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
