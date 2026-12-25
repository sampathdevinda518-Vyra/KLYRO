package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.model.ChatHelpers
import com.example.ui.theme.CrimsonPrimary
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun VoiceNotePlayerRow(
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    waveform: List<Double>,
    isMine: Boolean,
    onTogglePlay: () -> Unit,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val bars = if (waveform.isNotEmpty()) waveform else List(28) { 0.25 + (it % 4) * 0.14 }
    val progress = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
    val activeColor = if (isMine) TextPrimary else CrimsonPrimary
    val inactiveColor = if (isMine) Color.White.copy(alpha = 0.28f) else TextSecondary.copy(alpha = 0.35f)
    val buttonBg = if (isMine) Color.White.copy(alpha = 0.2f) else CrimsonPrimary.copy(alpha = 0.18f)
    val iconTint = if (isMine) TextPrimary else CrimsonSoft

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.widthIn(min = 190.dp, max = 250.dp)
    ) {
        IconButton(
            onClick = onTogglePlay,
            modifier = Modifier
                .clip(CircleShape)
                .background(buttonBg)
                .testTag("voice_play_toggle")
        ) {
            Icon(
                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (isPlaying) "Pause voice note" else "Play voice note",
                tint = iconTint,
                modifier = Modifier.size(22.dp)
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(28.dp)
                    .pointerInput(durationMs) {
                        detectTapGestures { offset ->
                            if (size.width > 0) {
                                onSeek((offset.x / size.width.toFloat()).coerceIn(0f, 1f))
                            }
                        }
                    }
            ) {
                val barCount = bars.size
                val gap = 2.dp.toPx()
                val totalGap = gap * (barCount - 1)
                val barWidth = ((size.width - totalGap) / barCount).coerceAtLeast(2.dp.toPx())
                bars.forEachIndexed { idx, amp ->
                    val frac = idx.toFloat() / barCount.coerceAtLeast(1)
                    val h = (size.height * amp.toFloat().coerceIn(0.16f, 1f)).coerceAtLeast(4.dp.toPx())
                    val x = idx * (barWidth + gap)
                    val y = (size.height - h) / 2f
                    drawRoundRect(
                        color = if (frac <= progress && (isPlaying || positionMs > 0L)) activeColor else inactiveColor,
                        topLeft = Offset(x, y),
                        size = Size(barWidth, h),
                        cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
                    )
                }
            }
            Text(
                text = if (isPlaying || positionMs > 0L) {
                    "${ChatHelpers.formatDuration(positionMs)} / ${ChatHelpers.formatDuration(durationMs)}"
                } else {
                    ChatHelpers.formatDuration(durationMs)
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (isMine) Color.White.copy(alpha = 0.8f) else TextSecondary
            )
        }
    }
}
