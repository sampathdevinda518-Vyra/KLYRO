package com.example.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.call.CallPhase
import com.example.call.CallUiState
import com.example.ui.theme.CrimsonPrimary
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary
import java.util.Locale

private fun formatCallTimer(totalSec: Long): String {
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return String.format(Locale.US, "%02d:%02d", mins, secs)
}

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

    val statusText = when (call.phase) {
        CallPhase.OUTGOING -> "Calling…"
        CallPhase.INCOMING -> "Incoming voice call"
        CallPhase.CONNECTING -> "Connecting audio…"
        CallPhase.CONNECTED -> "Voice call · ${formatCallTimer(call.durationSec)}"
        CallPhase.ENDED -> call.endReason ?: "Call ended"
        CallPhase.IDLE -> ""
    }

    val ringColor = when (call.phase) {
        CallPhase.CONNECTED -> SuccessGreen
        CallPhase.ENDED -> Color(0xFF52525B)
        else -> CrimsonPrimary
    }

    val pulseTransition = rememberInfiniteTransition(label = "voice_call_pulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = if (call.phase == CallPhase.ENDED) 1f else 1.24f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (call.phase == CallPhase.CONNECTED) 1900 else 1200),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulse_scale"
    )
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = if (call.phase == CallPhase.ENDED) 0f else 0.45f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (call.phase == CallPhase.CONNECTED) 1900 else 1200),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulse_alpha"
    )

    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = false,
            dismissOnClickOutside = false
        )
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(Color(0xFF2B0B0E), Color(0xFF09090B))
                    )
                )
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp),
                modifier = Modifier
                    .padding(24.dp)
                    .clip(RoundedCornerShape(30.dp))
                    .background(Color(0xE60F0F13))
                    .border(1.dp, CrimsonPrimary.copy(alpha = 0.35f), RoundedCornerShape(30.dp))
                    .padding(horizontal = 30.dp, vertical = 34.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(CrimsonPrimary.copy(alpha = 0.14f))
                        .border(1.dp, CrimsonPrimary.copy(alpha = 0.32f), RoundedCornerShape(99.dp))
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "VOICE CALL",
                        style = MaterialTheme.typography.labelSmall.copy(
                            letterSpacing = 1.6.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = CrimsonSoft
                    )
                }

                Box(contentAlignment = Alignment.Center, modifier = Modifier.size(132.dp)) {
                    if (call.phase != CallPhase.ENDED) {
                        Box(
                            modifier = Modifier
                                .size(110.dp)
                                .scale(pulseScale)
                                .clip(CircleShape)
                                .border(3.dp, ringColor.copy(alpha = pulseAlpha), CircleShape)
                        )
                    }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(108.dp)
                            .clip(CircleShape)
                            .border(3.dp, ringColor, CircleShape)
                            .padding(5.dp)
                    ) {
                        ChatAvatar(
                            initials = call.peerInitials,
                            photoUrl = call.peerPhotoUrl,
                            size = 94.dp
                        )
                    }
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = call.peerDisplayName,
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary
                    )
                    Text(
                        text = "@${call.peerUsername}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextTertiary
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = when (call.phase) {
                            CallPhase.CONNECTED -> SuccessGreen
                            CallPhase.ENDED -> TextSecondary
                            else -> CrimsonSoft
                        }
                    )
                }

                Spacer(Modifier.height(6.dp))

                when (call.phase) {
                    CallPhase.INCOMING -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                            IconButton(
                                onClick = onDecline,
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(CircleShape)
                                    .background(CrimsonPrimary)
                                    .testTag("voice_call_decline_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CallEnd,
                                    contentDescription = "Decline call",
                                    tint = Color.White,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                            IconButton(
                                onClick = onAccept,
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(CircleShape)
                                    .background(SuccessGreen)
                                    .testTag("voice_call_accept_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Call,
                                    contentDescription = "Accept call",
                                    tint = Color.White,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        }
                    }

                    CallPhase.ENDED -> Unit

                    else -> {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(18.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CallCircleButton(
                                icon = if (call.isMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                                active = call.isMuted,
                                contentDescription = if (call.isMuted) "Unmute microphone" else "Mute microphone",
                                testTag = "voice_call_mute_btn",
                                onClick = onToggleMute
                            )
                            IconButton(
                                onClick = onEnd,
                                modifier = Modifier
                                    .size(62.dp)
                                    .clip(CircleShape)
                                    .background(CrimsonPrimary)
                                    .testTag("voice_call_end_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CallEnd,
                                    contentDescription = "End call",
                                    tint = Color.White,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                            CallCircleButton(
                                icon = Icons.Rounded.VolumeUp,
                                active = call.isSpeakerOn,
                                contentDescription = if (call.isSpeakerOn) "Switch to earpiece" else "Switch to speaker",
                                testTag = "voice_call_speaker_btn",
                                onClick = onToggleSpeaker
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CallCircleButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    active: Boolean,
    contentDescription: String,
    testTag: String,
    onClick: () -> Unit
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .size(54.dp)
            .clip(CircleShape)
            .background(
                if (active) CrimsonPrimary.copy(alpha = 0.28f)
                else Color.White.copy(alpha = 0.12f)
            )
            .border(
                1.dp,
                if (active) CrimsonPrimary else Color.White.copy(alpha = 0.2f),
                CircleShape
            )
            .testTag(testTag)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (active) CrimsonSoft else Color.White,
            modifier = Modifier.size(22.dp)
        )
    }
}
