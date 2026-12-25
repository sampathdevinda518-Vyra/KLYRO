package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.example.model.VisualMode
import com.example.ui.theme.CrimsonDeep
import com.example.ui.theme.CrimsonPrimary
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurfaceElevated
import kotlin.math.cos
import kotlin.math.sin

val LocalVisualMode = compositionLocalOf { VisualMode.BALANCED }

/**
 * Lightweight, GPU-friendly red-and-black cinematic ambient background.
 * - PERFORMANCE: flat obsidian #09090B with zero animation loops or radial glow overdraw.
 * - BALANCED: subtle static red/black radial gradient glow.
 * - APPEARANCE: gentle animated drifting crimson radial glows driven by drawBehind.
 */
@Composable
fun DynamicWyzeBackground(
    mode: VisualMode,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    when (mode) {
        VisualMode.PERFORMANCE -> {
            Box(modifier = modifier.fillMaxSize().background(ObsidianBg)) {
                content()
            }
        }

        VisualMode.BALANCED -> {
            Box(
                modifier = modifier
                    .fillMaxSize()
                    .background(ObsidianBg)
                    .drawBehind {
                        val topGlow = if (isPlaying) 0.22f else 0.14f
                        drawRect(
                            brush = Brush.radialGradient(
                                colors = listOf(CrimsonDeep.copy(alpha = topGlow), Color.Transparent),
                                center = Offset(size.width * 0.22f, size.height * 0.08f),
                                radius = size.maxDimension * 0.62f
                            )
                        )
                        drawRect(
                            brush = Brush.radialGradient(
                                colors = listOf(CrimsonPrimary.copy(alpha = topGlow * 0.45f), Color.Transparent),
                                center = Offset(size.width * 0.85f, size.height * 0.82f),
                                radius = size.maxDimension * 0.55f
                            )
                        )
                    }
            ) {
                content()
            }
        }

        VisualMode.APPEARANCE -> {
            val transition = rememberInfiniteTransition(label = "wyze_bg_shift")
            val phase by transition.animateFloat(
                initialValue = 0f,
                targetValue = (Math.PI * 2).toFloat(),
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = if (isPlaying) 9000 else 14000, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart
                ),
                label = "wyze_bg_phase"
            )
            Box(
                modifier = modifier
                    .fillMaxSize()
                    .background(ObsidianBg)
                    .drawBehind {
                        val cx1 = size.width * (0.28f + 0.16f * cos(phase))
                        val cy1 = size.height * (0.14f + 0.10f * sin(phase))
                        val cx2 = size.width * (0.76f - 0.18f * cos(phase * 0.85f))
                        val cy2 = size.height * (0.72f + 0.12f * sin(phase * 0.85f))
                        val alphaBoost = if (isPlaying) 0.34f else 0.22f

                        drawRect(
                            brush = Brush.radialGradient(
                                colors = listOf(CrimsonPrimary.copy(alpha = alphaBoost), Color.Transparent),
                                center = Offset(cx1, cy1),
                                radius = size.maxDimension * 0.68f
                            )
                        )
                        drawRect(
                            brush = Brush.radialGradient(
                                colors = listOf(CrimsonDeep.copy(alpha = alphaBoost * 0.82f), Color.Transparent),
                                center = Offset(cx2, cy2),
                                radius = size.maxDimension * 0.64f
                            )
                        )
                    }
            ) {
                content()
            }
        }
    }
}

/**
 * Lightweight glassy panel styling helper reacting to the active VisualMode.
 */
fun Modifier.wyzeGlassCard(
    mode: VisualMode,
    shape: Shape
): Modifier = when (mode) {
    VisualMode.PERFORMANCE -> this
        .background(ObsidianSurfaceElevated, shape)
        .border(1.dp, ObsidianBorder, shape)
    VisualMode.BALANCED -> this
        .background(
            Brush.verticalGradient(
                listOf(
                    ObsidianSurfaceElevated.copy(alpha = 0.86f),
                    ObsidianBg.copy(alpha = 0.82f)
                )
            ),
            shape
        )
        .border(1.dp, CrimsonPrimary.copy(alpha = 0.16f), shape)
    VisualMode.APPEARANCE -> this
        .background(
            Brush.verticalGradient(
                listOf(
                    Color(0xFF1F1215).copy(alpha = 0.78f),
                    ObsidianSurfaceElevated.copy(alpha = 0.68f)
                )
            ),
            shape
        )
        .border(
            1.dp,
            Brush.linearGradient(
                listOf(
                    CrimsonPrimary.copy(alpha = 0.38f),
                    Color.White.copy(alpha = 0.08f)
                )
            ),
            shape
        )
}
