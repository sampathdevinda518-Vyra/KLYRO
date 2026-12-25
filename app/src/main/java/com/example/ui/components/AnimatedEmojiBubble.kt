package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.VisualMode
import com.example.ui.theme.CrimsonPrimary
import kotlin.math.cos
import kotlin.math.sin

private enum class EmojiAnimStyle {
    HEARTBEAT,
    LAUGH,
    FIRE,
    CELEBRATE,
    BOUNCE,
    SAD,
    SPARKLE
}

private fun emojiAnimStyleFor(emoji: String): EmojiAnimStyle = when {
    emoji.contains("❤") || emoji.contains("💖") || emoji.contains("💗") ||
        emoji.contains("💕") || emoji.contains("💓") || emoji.contains("💘") ||
        emoji.contains("😍") || emoji.contains("🥰") || emoji.contains("😘") ||
        emoji.contains("♥") -> EmojiAnimStyle.HEARTBEAT

    emoji.contains("😂") || emoji.contains("🤣") || emoji.contains("😅") ||
        emoji.contains("😆") || emoji.contains("😄") -> EmojiAnimStyle.LAUGH

    emoji.contains("🔥") || emoji.contains("💯") || emoji.contains("⚡") ||
        emoji.contains("💥") -> EmojiAnimStyle.FIRE

    emoji.contains("🎉") || emoji.contains("🥳") || emoji.contains("🎊") ||
        emoji.contains("🚀") -> EmojiAnimStyle.CELEBRATE

    emoji.contains("😭") || emoji.contains("😢") || emoji.contains("💔") ||
        emoji.contains("🥺") || emoji.contains("😔") -> EmojiAnimStyle.SAD

    emoji.contains("✨") || emoji.contains("🌟") || emoji.contains("⭐") ||
        emoji.contains("🤩") -> EmojiAnimStyle.SPARKLE

    else -> EmojiAnimStyle.BOUNCE
}

private fun accentColorFor(style: EmojiAnimStyle): Color = when (style) {
    EmojiAnimStyle.HEARTBEAT -> Color(0xFFEF4444)
    EmojiAnimStyle.LAUGH -> Color(0xFFFBBF24)
    EmojiAnimStyle.FIRE -> Color(0xFFF97316)
    EmojiAnimStyle.CELEBRATE -> Color(0xFFF43F5E)
    EmojiAnimStyle.SAD -> Color(0xFF60A5FA)
    EmojiAnimStyle.SPARKLE -> Color(0xFFFDE047)
    EmojiAnimStyle.BOUNCE -> CrimsonPrimary
}

@Composable
fun AnimatedEmojiRow(
    emojis: List<String>,
    modifier: Modifier = Modifier
) {
    val visualMode = LocalVisualMode.current
    val fontSize = when (emojis.size) {
        1 -> 58.sp
        2 -> 46.sp
        else -> 38.sp
    }

    Row(
        horizontalArrangement = Arrangement.spacedBy(if (emojis.size == 1) 0.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.padding(horizontal = 4.dp, vertical = 2.dp)
    ) {
        emojis.forEachIndexed { idx, emoji ->
            AnimatedSingleEmoji(
                emoji = emoji,
                fontSize = fontSize,
                delayMs = idx * 120,
                animateLoop = visualMode != VisualMode.PERFORMANCE
            )
        }
    }
}

@Composable
private fun AnimatedSingleEmoji(
    emoji: String,
    fontSize: androidx.compose.ui.unit.TextUnit,
    delayMs: Int,
    animateLoop: Boolean
) {
    val style = remember(emoji) { emojiAnimStyleFor(emoji) }
    val glowColor = remember(style) { accentColorFor(style) }
    val popScale = remember { Animatable(0.35f) }
    var tapReplay by remember { mutableIntStateOf(0) }

    LaunchedEffect(emoji, tapReplay) {
        popScale.snapTo(if (tapReplay == 0) 0.35f else 0.72f)
        popScale.animateTo(
            targetValue = 1f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMediumLow
            )
        )
    }

    val infinite = rememberInfiniteTransition(label = "emoji_loop_$style")
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (style) {
                    EmojiAnimStyle.HEARTBEAT -> 950
                    EmojiAnimStyle.LAUGH -> 700
                    EmojiAnimStyle.FIRE -> 680
                    EmojiAnimStyle.CELEBRATE -> 1150
                    EmojiAnimStyle.SAD -> 1800
                    EmojiAnimStyle.SPARKLE -> 1300
                    EmojiAnimStyle.BOUNCE -> 1250
                },
                delayMillis = delayMs,
                easing = if (style == EmojiAnimStyle.CELEBRATE || style == EmojiAnimStyle.SPARKLE) {
                    LinearEasing
                } else {
                    FastOutSlowInEasing
                }
            ),
            repeatMode = if (style == EmojiAnimStyle.CELEBRATE || style == EmojiAnimStyle.SPARKLE) {
                RepeatMode.Restart
            } else {
                RepeatMode.Reverse
            }
        ),
        label = "emoji_phase"
    )

    val boxDp = if (fontSize.value >= 52f) 86.dp else if (fontSize.value >= 44f) 68.dp else 56.dp

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(boxDp)
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() }
            ) { tapReplay++ }
    ) {
        if (animateLoop) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val r = size.minDimension / 2f
                val cx = size.width / 2f
                val cy = size.height / 2f

                // Soft ambient glow halo behind emoji
                val glowAlpha = when (style) {
                    EmojiAnimStyle.HEARTBEAT -> 0.14f + 0.18f * phase
                    EmojiAnimStyle.FIRE -> 0.16f + 0.22f * sin(phase * Math.PI).toFloat()
                    else -> 0.10f + 0.10f * sin(phase * Math.PI).toFloat()
                }
                drawCircle(
                    color = glowColor.copy(alpha = glowAlpha),
                    radius = r * (0.72f + 0.12f * phase),
                    center = Offset(cx, cy)
                )

                // Orbiting sparkle / confetti / ember dots
                val particleCount = when (style) {
                    EmojiAnimStyle.CELEBRATE -> 8
                    EmojiAnimStyle.SPARKLE, EmojiAnimStyle.FIRE, EmojiAnimStyle.HEARTBEAT -> 5
                    else -> 0
                }
                for (i in 0 until particleCount) {
                    val angle = (i * (360f / particleCount) + phase * 360f) * (Math.PI / 180.0)
                    val dist = r * (0.62f + 0.30f * sin((phase + i * 0.17f) * Math.PI).toFloat())
                    val px = cx + (cos(angle) * dist).toFloat()
                    val py = when (style) {
                        EmojiAnimStyle.FIRE -> cy - r * (0.15f + 0.65f * ((phase + i * 0.2f) % 1f))
                        else -> cy + (sin(angle) * dist).toFloat()
                    }
                    val pColor = if (style == EmojiAnimStyle.CELEBRATE && i % 2 == 0) {
                        Color(0xFFFBBF24)
                    } else {
                        glowColor
                    }
                    val dotAlpha = (0.35f + 0.65f * sin((phase + i * 0.15f) * Math.PI).toFloat()).coerceIn(0f, 1f)
                    drawCircle(
                        color = pColor.copy(alpha = dotAlpha),
                        radius = (if (style == EmojiAnimStyle.CELEBRATE) 3.2.dp else 2.4.dp).toPx(),
                        center = Offset(px, py)
                    )
                }
            }
        }

        val dynScale = if (!animateLoop) 1f else when (style) {
            EmojiAnimStyle.HEARTBEAT -> 1f + 0.20f * phase
            EmojiAnimStyle.FIRE -> 1f + 0.12f * sin(phase * Math.PI * 2).toFloat()
            EmojiAnimStyle.CELEBRATE -> 1f + 0.16f * sin(phase * Math.PI).toFloat()
            EmojiAnimStyle.SPARKLE -> 0.96f + 0.18f * sin(phase * Math.PI).toFloat()
            EmojiAnimStyle.BOUNCE -> 1f + 0.10f * phase
            EmojiAnimStyle.LAUGH -> 1f + 0.08f * phase
            EmojiAnimStyle.SAD -> 0.96f + 0.05f * phase
        }
        val dynRotation = if (!animateLoop) 0f else when (style) {
            EmojiAnimStyle.LAUGH -> -11f + 22f * phase
            EmojiAnimStyle.CELEBRATE -> -14f * sin(phase * Math.PI * 2).toFloat()
            EmojiAnimStyle.FIRE -> -6f + 12f * phase
            EmojiAnimStyle.SAD -> -6f + 12f * phase
            EmojiAnimStyle.SPARKLE -> -8f + 16f * sin(phase * Math.PI).toFloat()
            EmojiAnimStyle.BOUNCE -> -4f + 8f * phase
            EmojiAnimStyle.HEARTBEAT -> 0f
        }
        val dynTransY = if (!animateLoop) 0f else when (style) {
            EmojiAnimStyle.BOUNCE -> -10f * phase
            EmojiAnimStyle.LAUGH -> -8f * sin(phase * Math.PI).toFloat()
            EmojiAnimStyle.CELEBRATE -> -12f * sin(phase * Math.PI).toFloat()
            EmojiAnimStyle.SAD -> 5f * phase
            EmojiAnimStyle.FIRE -> -4f * phase
            else -> 0f
        }

        Text(
            text = emoji,
            fontSize = fontSize,
            modifier = Modifier.graphicsLayer {
                scaleX = popScale.value * dynScale
                scaleY = popScale.value * dynScale
                rotationZ = dynRotation
                translationY = dynTransY * density
            }
        )
    }
}
