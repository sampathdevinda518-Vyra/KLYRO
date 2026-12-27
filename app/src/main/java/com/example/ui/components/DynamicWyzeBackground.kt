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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.example.model.VisualMode
import com.example.ui.theme.CrimsonPrimary
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurfaceElevated
import kotlin.math.cos
import kotlin.math.sin

val LocalVisualMode = compositionLocalOf { VisualMode.BALANCED }

private val PitchBlack = Color(0xFF000000)
private val CrimsonWaveBright = Color(0xFFD10B12)
private val CrimsonWaveDeep = Color(0xFF5A0408)

/**
 * Deep pitch-black (#000000) cinematic background with subtle drifting crimson silk waves
 * inspired by the KLYRO 11.png chat theme.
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
            val topWave = androidx.compose.runtime.remember { Path() }
            val bottomWave = androidx.compose.runtime.remember { Path() }
            Box(
                modifier = modifier
                    .fillMaxSize()
                    .background(PitchBlack)
                    .drawBehind {
                        val w = size.width
                        val h = size.height

                        drawRect(
                            brush = Brush.radialGradient(
                                colors = listOf(CrimsonWaveBright.copy(alpha = 0.24f), Color.Transparent),
                                center = Offset(w * 0.14f, h * 0.04f),
                                radius = size.maxDimension * 0.42f
                            )
                        )
                        drawRect(
                            brush = Brush.radialGradient(
                                colors = listOf(CrimsonWaveDeep.copy(alpha = 0.36f), Color.Transparent),
                                center = Offset(w * 0.90f, h * 0.80f),
                                radius = size.maxDimension * 0.50f
                            )
                        )

                        topWave.reset()
                        topWave.moveTo(-w * 0.1f, h * 0.06f)
                        topWave.cubicTo(w * 0.22f, h * 0.16f, w * 0.36f, -h * 0.02f, w * 0.65f, h * 0.09f)
                        drawPath(
                            path = topWave,
                            color = CrimsonWaveBright.copy(alpha = 0.26f),
                            style = Stroke(width = 6.dp.toPx())
                        )
                        drawPath(
                            path = topWave,
                            color = Color(0xFFFF3A40).copy(alpha = 0.18f),
                            style = Stroke(width = 1.6.dp.toPx())
                        )

                        bottomWave.reset()
                        bottomWave.moveTo(w * 0.35f, h * 0.98f)
                        bottomWave.cubicTo(w * 0.62f, h * 0.72f, w * 0.78f, h * 0.88f, w * 1.12f, h * 0.66f)
                        drawPath(
                            path = bottomWave,
                            color = CrimsonWaveDeep.copy(alpha = 0.42f),
                            style = Stroke(width = 18.dp.toPx())
                        )
                        drawPath(
                            path = bottomWave,
                            color = CrimsonWaveBright.copy(alpha = 0.22f),
                            style = Stroke(width = 2.dp.toPx())
                        )
                    }
            ) {
                content()
            }
        }

        VisualMode.APPEARANCE -> {
            val topWave = androidx.compose.runtime.remember { Path() }
            val bottomWave = androidx.compose.runtime.remember { Path() }
            val transition = rememberInfiniteTransition(label = "klyro_silk_wave")
            val phase by transition.animateFloat(
                initialValue = 0f,
                targetValue = (Math.PI * 2).toFloat(),
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = if (isPlaying) 9000 else 15000, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart
                ),
                label = "klyro_wave_phase"
            )
            Box(
                modifier = modifier
                    .fillMaxSize()
                    .background(PitchBlack)
                    .drawBehind {
                        val w = size.width
                        val h = size.height
                        val sway = sin(phase) * h * 0.03f
                        val drift = cos(phase) * w * 0.05f

                        drawRect(
                            brush = Brush.radialGradient(
                                colors = listOf(CrimsonWaveBright.copy(alpha = 0.30f), Color.Transparent),
                                center = Offset(w * 0.16f + drift, h * 0.05f + sway),
                                radius = size.maxDimension * 0.46f
                            )
                        )
                        drawRect(
                            brush = Brush.radialGradient(
                                colors = listOf(CrimsonWaveDeep.copy(alpha = 0.44f), Color.Transparent),
                                center = Offset(w * 0.88f - drift, h * 0.78f - sway),
                                radius = size.maxDimension * 0.54f
                            )
                        )

                        topWave.reset()
                        topWave.moveTo(-w * 0.1f, h * 0.05f + sway)
                        topWave.cubicTo(
                            w * 0.22f + drift, h * 0.17f - sway,
                            w * 0.40f, -h * 0.02f + sway,
                            w * 0.72f, h * 0.10f - sway
                        )
                        drawPath(
                            path = topWave,
                            color = CrimsonWaveBright.copy(alpha = 0.32f),
                            style = Stroke(width = 8.dp.toPx())
                        )
                        drawPath(
                            path = topWave,
                            color = Color(0xFFFF4248).copy(alpha = 0.24f),
                            style = Stroke(width = 1.8.dp.toPx())
                        )

                        bottomWave.reset()
                        bottomWave.moveTo(w * 0.28f, h * 1.0f)
                        bottomWave.cubicTo(
                            w * 0.58f - drift, h * 0.72f + sway,
                            w * 0.78f, h * 0.89f - sway,
                            w * 1.15f, h * 0.64f + sway
                        )
                        drawPath(
                            path = bottomWave,
                            color = CrimsonWaveDeep.copy(alpha = 0.50f),
                            style = Stroke(width = 22.dp.toPx())
                        )
                        drawPath(
                            path = bottomWave,
                            color = CrimsonWaveBright.copy(alpha = 0.28f),
                            style = Stroke(width = 2.2.dp.toPx())
                        )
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
