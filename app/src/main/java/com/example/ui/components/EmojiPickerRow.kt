package com.example.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val quickEmojis = listOf(
    "😀", "😂", "🥰", "😍", "🤩", "😎", "🥳", "😊",
    "🙏", "🔥", "❤️", "💯", "👍", "👏", "🎉", "✨",
    "😭", "😅", "🤔", "😴", "🤯", "🤝", "✌️", "👌",
    "😎", "🚀", "🌟", "⚡", "🍕", "☕", "📸", "🎤"
).distinct()

@Composable
fun EmojiPickerPanel(
    onEmojiSelected: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val mode = LocalVisualMode.current
    val shape = RoundedCornerShape(18.dp)
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = modifier
            .fillMaxWidth()
            .height(172.dp)
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .wyzeGlassCard(mode, shape)
            .padding(6.dp)
    ) {
        items(quickEmojis) { emoji ->
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onEmojiSelected(emoji) }
            ) {
                Text(text = emoji, fontSize = 22.sp)
            }
        }
    }
}
