package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private const val LOGO_RING_PATH =
    "M 342 52 C 235 20, 108 66, 66 174 C 40 242, 52 315, 92 368 L 44 494 L 164 438 " +
        "C 220 462, 286 462, 342 436 L 318 392 C 264 414, 202 412, 152 384 L 116 402 " +
        "L 138 342 C 104 298, 96 238, 116 184 C 150 96, 250 62, 336 96 Z"

private const val LOGO_K_PATH =
    "M 154 148 L 216 148 L 216 242 L 398 56 L 474 56 L 292 246 L 456 426 L 382 426 " +
        "L 252 284 L 216 322 L 216 376 L 154 376 Z"

private const val LOGO_ARC_PATH =
    "M 442 152 C 482 212, 480 296, 434 354 L 354 262 Z"

private val SplashBg = Color(0xFF0B0506)
private val LogoEmptyFill = Color(0xFF1A0809)
private val LogoOutline = Color(0xFF6B1A1F)
private val WaveBackColor = Color(0xFF8B0000).copy(alpha = 0.85f)
private val WaveFrontColor = Color(0xFFFF2A2A)
private val BubbleColor = Color.White.copy(alpha = 0.35f)
private val PercentColor = Color(0xFFA86A6A)

private data class SplashBubble(val cx: Float, val r: Float, val speed: Float, val phase: Float)

private val SPLASH_BUBBLES = listOf(
    SplashBubble(cx = 135f, r = 8f, speed = 80f, phase = 0f),
    SplashBubble(cx = 220f, r = 12f, speed = 102f, phase = 120f),
    SplashBubble(cx = 315f, r = 7f, speed = 124f, phase = 240f),
    SplashBubble(cx = 410f, r = 10f, speed = 146f, phase = 360f)
)

/**
 * Lightweight native Compose Canvas implementation of Android_Load_6887181e.html.
 * Zero WebView overhead; runs once on cold start, fades out smoothly, then unmounts.
 */
@Composable
fun KlyroSplashOverlay(
    onFinished: () -> Unit
) {
    val logoClipPath = remember {
        Path().apply {
            addPath(PathParser().parsePathString(LOGO_RING_PATH).toPath())
            addPath(PathParser().parsePathString(LOGO_K_PATH).toPath())
            addPath(PathParser().parsePathString(LOGO_ARC_PATH).toPath())
        }
    }
    val ringPath = remember { PathParser().parsePathString(LOGO_RING_PATH).toPath() }
    val kPath = remember { PathParser().parsePathString(LOGO_K_PATH).toPath() }
    val arcPath = remember { PathParser().parsePathString(LOGO_ARC_PATH).toPath() }
    val waveBackPath = remember { Path() }
    val waveFrontPath = remember { Path() }

    val overlayAlpha = remember { Animatable(1f) }
    var elapsedSec by remember { mutableFloatStateOf(0f) }

    val durationSec = 3.2f
    val progress = (elapsedSec / durationSec).coerceIn(0f, 1f)
    val eased = 1f - (1f - progress) * (1f - progress)
    val percent = (eased * 100f).roundToInt()

    LaunchedEffect(Unit) {
        val startNanos = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val sec = ((now - startNanos) / 1_000_000_000.0).toFloat()
            elapsedSec = sec
            if (sec >= durationSec) break
        }
        delay(400L)
        overlayAlpha.animateTo(
            targetValue = 0f,
            animationSpec = tween(durationMillis = 650, easing = LinearEasing)
        )
        onFinished()
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = overlayAlpha.value }
            .background(SplashBg)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth(0.74f)
                    .widthIn(max = 320.dp)
                    .aspectRatio(1f)
            ) {
                val s = min(size.width, size.height) / 512f
                val offsetX = (size.width - 512f * s) / 2f
                val offsetY = (size.height - 512f * s) / 2f

                translate(left = offsetX, top = offsetY) {
                    scale(scaleX = s, scaleY = s, pivot = Offset.Zero) {
                        // Empty dark logo base
                        drawPath(path = ringPath, color = LogoEmptyFill)
                        drawPath(path = kPath, color = LogoEmptyFill)
                        drawPath(path = arcPath, color = LogoEmptyFill)

                        // Liquid clipped inside the exact KLYRO logo paths
                        val liquidY = 540f - (540f - 25f) * eased

                        buildWave(
                            target = waveBackPath,
                            time = elapsedSec,
                            amplitude = 16f,
                            wavelength = 75f,
                            phase = -3f,
                            baseY = liquidY
                        )
                        buildWave(
                            target = waveFrontPath,
                            time = elapsedSec,
                            amplitude = 12f,
                            wavelength = 58f,
                            phase = 4f,
                            baseY = liquidY
                        )

                        clipPath(logoClipPath) {
                            drawPath(path = waveBackPath, color = WaveBackColor)
                            drawPath(path = waveFrontPath, color = WaveFrontColor)

                            SPLASH_BUBBLES.forEach { b ->
                                val rise = (elapsedSec * b.speed + b.phase) % 520f
                                val cy = liquidY + (580f - rise)
                                drawCircle(
                                    color = BubbleColor,
                                    radius = b.r,
                                    center = Offset(b.cx, cy)
                                )
                            }
                        }

                        // Subtle red logo outline
                        val stroke = Stroke(width = 4f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                        drawPath(path = ringPath, color = LogoOutline, style = stroke)
                        drawPath(path = kPath, color = LogoOutline, style = stroke)
                        drawPath(path = arcPath, color = LogoOutline, style = stroke)
                    }
                }
            }

            Spacer(Modifier.height(20.dp))

            Text(
                text = "$percent%",
                color = PercentColor,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 4.sp
            )
        }
    }
}

private fun buildWave(
    target: Path,
    time: Float,
    amplitude: Float,
    wavelength: Float,
    phase: Float,
    baseY: Float
) {
    target.reset()
    val startX = -40f
    val endX = 552f
    val step = 12f
    target.moveTo(startX, 620f)
    var x = startX
    while (x <= endX) {
        val y = baseY + sin((x / wavelength) + time * phase) * amplitude
        target.lineTo(x, y)
        x += step
    }
    target.lineTo(endX, 620f)
    target.close()
}
