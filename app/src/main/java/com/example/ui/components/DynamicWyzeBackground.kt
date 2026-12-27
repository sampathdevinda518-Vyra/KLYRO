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
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp
import com.example.model.VisualMode
import com.example.ui.theme.CrimsonPrimary
import kotlin.math.cos
import kotlin.math.sin

val LocalVisualMode = compositionLocalOf { VisualMode.BALANCED }

private val PitchBlack = Color(0xFF000000)
private val CrimsonWaveBright = Color(0xFFD10B12)
private val CrimsonWaveDeep = Color(0xFF5A0408)
private val CrimsonHighlightBalanced = Color(0xFFFF3A40).copy(alpha = 0.18f)
private val CrimsonHighlightAppearance = Color(0xFFFF4248).copy(alpha = 0.24f)

/**
 * Deep pitch-black (#000000) cinematic background scaled across RAM tiers:
 * - PERFORMANCE (1GB–2GB RAM): flat pitch-black with zero gradients, paths, or animations.
 * - BALANCED (4GB–6GB RAM): static crimson waves cached once per layout size.
 * - APPEARANCE (6GB+ RAM): smooth drifting crimson waves with cached strokes and paths.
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
            Box(modifier = modifier.fillMaxSize().background(PitchBlack)) {
                content()
            }
        }

        VisualMode.BALANCED -> {
            Box(
                modifier = modifier
                    .fillMaxSize()
                    .background(PitchBlack)
                    .drawWithCache {
                        val w = size.width
                        val h = size.height
                        val topGlow = Brush.radialGradient(
                            colors = listOf(CrimsonWaveBright.copy(alpha = 0.24f), Color.Transparent),
                            center = Offset(w * 0.14f, h * 0.04f),
                            radius = size.maxDimension * 0.42f
                        )
                        val bottomGlow = Brush.radialGradient(
                            colors = listOf(CrimsonWaveDeep.copy(alpha = 0.36f), Color.Transparent),
                            center = Offset(w * 0.90f, h * 0.80f),
                            radius = size.maxDimension * 0.50f
                        )
                        val topWave = Path().apply {
                            moveTo(-w * 0.1f, h * 0.06f)
                            cubicTo(w * 0.22f, h * 0.16f, w * 0.36f, -h * 0.02f, w * 0.65f, h * 0.09f)
                        }
                        val bottomWave = Path().apply {
                            moveTo(w * 0.35f, h * 0.98f)
                            cubicTo(w * 0.62f, h * 0.72f, w * 0.78f, h * 0.88f, w * 1.12f, h * 0.66f)
                        }
                        val topGlowStroke = Stroke(width = 6.dp.toPx())
                        val topFineStroke = Stroke(width = 1.6.dp.toPx())
                        val bottomGlowStroke = Stroke(width = 18.dp.toPx())
                        val bottomFineStroke = Stroke(width = 2.dp.toPx())
                        val topGlowColor = CrimsonWaveBright.copy(alpha = 0.26f)
                        val bottomGlowColor = CrimsonWaveDeep.copy(alpha = 0.42f)
                        val bottomFineColor = CrimsonWaveBright.copy(alpha = 0.22f)

                        onDrawBehind {
                            drawRect(brush = topGlow)
                            drawRect(brush = bottomGlow)
                            drawPath(path = topWave, color = topGlowColor, style = topGlowStroke)
                            drawPath(path = topWave, color = CrimsonHighlightBalanced, style = topFineStroke)
                            drawPath(path = bottomWave, color = bottomGlowColor, style = bottomGlowStroke)
                            drawPath(path = bottomWave, color = bottomFineColor, style = bottomFineStroke)
                        }
                    }
            ) {
                content()
            }
        }

        VisualMode.APPEARANCE -> {
            val topWave = remember { Path() }
            val bottomWave = remember { Path() }
            val transition = rememberInfiniteTransition(label = "klyro_silk_wave")
            val phase by transition.animateFloat(
                initialValue = 0f,
                targetValue = (Math.PI * 2).toFloat(),
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = if (isPlaying) 10000 else 18000, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart
                ),
                label = "klyro_wave_phase"
            )
            Box(
                modifier = modifier
                    .fillMaxSize()
                    .background(PitchBlack)
                    .drawWithCache {
                        val w = size.width
                        val h = size.height
                        val topRadius = size.maxDimension * 0.46f
                        val bottomRadius = size.maxDimension * 0.54f
                        val topGlowStroke = Stroke(width = 8.dp.toPx())
                        val topFineStroke = Stroke(width = 1.8.dp.toPx())
                        val bottomGlowStroke = Stroke(width = 22.dp.toPx())
                        val bottomFineStroke = Stroke(width = 2.2.dp.toPx())
                        val topGlowColor = CrimsonWaveBright.copy(alpha = 0.30f)
                        val bottomGlowColor = CrimsonWaveDeep.copy(alpha = 0.44f)
                        val topStrokeColor = CrimsonWaveBright.copy(alpha = 0.32f)
                        val bottomStrokeColor = CrimsonWaveDeep.copy(alpha = 0.50f)
                        val bottomFineColor = CrimsonWaveBright.copy(alpha = 0.28f)

                        val topGlowBrush = Brush.radialGradient(
                            colors = listOf(topGlowColor, Color.Transparent),
                            center = Offset.Zero,
                            radius = topRadius
                        )
                        val bottomGlowBrush = Brush.radialGradient(
                            colors = listOf(bottomGlowColor, Color.Transparent),
                            center = Offset.Zero,
                            radius = bottomRadius
                        )

                        onDrawBehind {
                            val sway = sin(phase) * h * 0.03f
                            val drift = cos(phase) * w * 0.05f

                            translate(left = w * 0.16f + drift, top = h * 0.05f + sway) {
                                drawCircle(
                                    brush = topGlowBrush,
                                    radius = topRadius,
                                    center = Offset.Zero
                                )
                            }
                            translate(left = w * 0.88f - drift, top = h * 0.78f - sway) {
                                drawCircle(
                                    brush = bottomGlowBrush,
                                    radius = bottomRadius,
                                    center = Offset.Zero
                                )
                            }

                            topWave.reset()
                            topWave.moveTo(-w * 0.1f, h * 0.05f + sway)
                            topWave.cubicTo(
                                w * 0.22f + drift, h * 0.17f - sway,
                                w * 0.40f, -h * 0.02f + sway,
                                w * 0.72f, h * 0.10f - sway
                            )
                            drawPath(path = topWave, color = topStrokeColor, style = topGlowStroke)
                            drawPath(path = topWave, color = CrimsonHighlightAppearance, style = topFineStroke)

                            bottomWave.reset()
                            bottomWave.moveTo(w * 0.28f, h * 1.0f)
                            bottomWave.cubicTo(
                                w * 0.58f - drift, h * 0.72f + sway,
                                w * 0.78f, h * 0.89f - sway,
                                w * 1.15f, h * 0.64f + sway
                            )
                            drawPath(path = bottomWave, color = bottomStrokeColor, style = bottomGlowStroke)
                            drawPath(path = bottomWave, color = bottomFineColor, style = bottomFineStroke)
                        }
                    }
            ) {
                content()
            }
        }
    }
}

/**
 * Lightweight dark-obsidian glass card styling helper reacting to the active VisualMode.
 */
fun Modifier.wyzeGlassCard(
    mode: VisualMode,
    shape: Shape
): Modifier = when (mode) {
    VisualMode.PERFORMANCE -> this
        .background(Color(0xFF141416), shape)
        .border(1.dp, Color.White.copy(alpha = 0.06f), shape)
    VisualMode.BALANCED -> this
        .background(Color(0xFF141416).copy(alpha = 0.94f), shape)
        .border(1.dp, Color.White.copy(alpha = 0.07f), shape)
    VisualMode.APPEARANCE -> this
        .background(
            Brush.verticalGradient(
                listOf(
                    Color(0xFF1A1416).copy(alpha = 0.90f),
                    Color(0xFF111113).copy(alpha = 0.92f)
                )
            ),
            shape
        )
        .border(
            1.dp,
            Brush.linearGradient(
                listOf(
                    CrimsonPrimary.copy(alpha = 0.30f),
                    Color.White.copy(alpha = 0.08f)
                )
            ),
            shape
        )
}
