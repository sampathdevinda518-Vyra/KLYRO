package com.example.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.media.FreeCloudImageService
import com.example.media.MediaCompression
import com.example.ui.theme.CrimsonContainer
import com.example.ui.theme.CrimsonDeep
import com.example.ui.theme.CrimsonPrimary
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianSurfaceHighest
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextPrimary

@Composable
fun ChatAvatar(
    initials: String,
    photoUrl: String? = null,
    size: Dp = 46.dp,
    accent: Boolean = true,
    showOnlineDot: Boolean = false,
    isOnline: Boolean = false,
    modifier: Modifier = Modifier
) {
    val bg = if (accent) {
        Brush.linearGradient(listOf(CrimsonPrimary.copy(alpha = 0.85f), CrimsonContainer))
    } else {
        Brush.linearGradient(listOf(ObsidianSurfaceHighest, CrimsonContainer.copy(alpha = 0.5f)))
    }
    val bitmap by produceState<ImageBitmap?>(initialValue = null, key1 = photoUrl) {
        val raw = photoUrl?.trim().orEmpty()
        if (raw.isEmpty()) {
            value = null
            return@produceState
        }
        val cacheKey = "avatar_${raw.hashCode()}"
        value = if (raw.startsWith("https://") || raw.startsWith("http://")) {
            FreeCloudImageService.loadRemoteBitmap(cacheKey, raw)
        } else {
            MediaCompression.decodeImageBitmap(cacheKey, raw)
        }
    }

    Box(modifier = modifier.size(size)) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(bg)
                .border(
                    width = 1.dp,
                    color = if (accent) CrimsonDeep.copy(alpha = 0.7f) else CrimsonPrimary.copy(alpha = 0.2f),
                    shape = CircleShape
                )
        ) {
            val loaded = bitmap
            if (loaded != null) {
                Image(
                    bitmap = loaded,
                    contentDescription = "Profile photo",
                    contentScale = ContentScale.Crop,
                    filterQuality = FilterQuality.High,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Text(
                    text = initials.take(2).uppercase(),
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = (size.value * 0.34f).sp
                    ),
                    color = TextPrimary,
                    maxLines = 1
                )
            }
        }
        if (showOnlineDot) {
            val dotSize = (size * 0.28f).coerceIn(10.dp, 14.dp)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 1.dp, y = 1.dp)
                    .size(dotSize)
                    .clip(CircleShape)
                    .background(if (isOnline) SuccessGreen else Color(0xFF6B7280))
                    .border(2.dp, ObsidianBg, CircleShape)
            )
        }
    }
}
