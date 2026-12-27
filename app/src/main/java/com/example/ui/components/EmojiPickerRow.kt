package com.example.ui.components

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.InsertEmoticon
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.CrimsonPrimary
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary

private const val RECENT_PREFS = "klyro_emoji_prefs"
private const val RECENT_KEY = "recent_emojis"
private const val MAX_RECENTS = 32

private data class EmojiCategory(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val emojis: List<String>
)

private val EMOJI_CATEGORIES = listOf(
    EmojiCategory(
        id = "recent",
        label = "Recent",
        icon = Icons.Rounded.Schedule,
        emojis = emptyList()
    ),
    EmojiCategory(
        id = "smileys",
        label = "Smileys & People",
        icon = Icons.Rounded.InsertEmoticon,
        emojis = listOf(
            "😀", "😃", "😄", "😁", "😆", "😅", "😂", "🤣", "🥲", "☺️", "😊", "😇", "🙂", "🙃", "😉", "😌",
            "😍", "🥰", "😘", "😗", "😙", "😚", "😋", "😛", "😝", "😜", "🤪", "🤨", "🧐", "🤓", "😎", "🥸",
            "🤩", "🥳", "😏", "😒", "😞", "😔", "😟", "😕", "🙁", "☹️", "😣", "😖", "😫", "😩", "🥺", "😢",
            "😭", "😤", "😠", "😡", "🤬", "🤯", "😳", "🥵", "🥶", "😱", "😨", "😰", "😥", "😓", "🤗", "🤔",
            "🤭", "🤫", "🤥", "😶", "😐", "😑", "😬", "🙄", "😯", "😦", "😧", "😮", "😲", "🥱", "😴", "🤤",
            "😪", "😵", "🤐", "🥴", "🤢", "🤮", "🤧", "😷", "🤒", "🤕", "🤑", "🤠", "😈", "👿", "👻", "💀",
            "☠️", "👽", "🤖", "💩", "😺", "😸", "😹", "😻", "👍", "👎", "👏", "🙌", "👐", "🤲", "🤝", "🙏",
            "✍️", "💅", "💪", "✌️", "🤞", "🤟", "🤘", "👌", "🤌", "🤏", "👈", "👉", "👆", "👇", "☝️", "✋",
            "👋", "🤙", "👀", "❤️", "🧡", "💛", "💚", "💙", "💜", "🖤", "🤍", "🤎", "💔", "❣️", "💕", "💖"
        )
    ),
    EmojiCategory(
        id = "animals",
        label = "Animals & Nature",
        icon = Icons.Rounded.Pets,
        emojis = listOf(
            "🐶", "🐱", "🐭", "🐹", "🐰", "🦊", "🐻", "🐼", "🐨", "🐯", "🦁", "🐮", "🐷", "🐸", "🐵", "🙈",
            "🙉", "🙊", "🐔", "🐧", "🐦", "🐤", "🦆", "🦅", "🦉", "🦇", "🐺", "🐗", "🐴", "🦄", "🐝", "🐛",
            "🦋", "🐌", "🐞", "🐜", "🐢", "🐍", "🦎", "🦖", "🦕", "🐙", "🦑", "🦐", "🦀", "🐡", "🐠", "🐟",
            "🐬", "🐳", "🐋", "🦈", "🐊", "🐅", "🐆", "🦓", "🦍", "🐘", "🦛", "🦏", "🐪", "🦒", "🦘", "🐎",
            "🌸", "🌺", "🌻", "🌹", "🥀", "🌷", "🌼", "💐", "🌱", "🌲", "🌳", "🌴", "🌵", "🍀", "🍁", "🍂",
            "🍃", "🌍", "🌙", "⭐", "🌟", "✨", "⚡", "🔥", "💥", "☀️", "🌈", "☁️", "🌧️", "⛈️", "❄️", "💧"
        )
    ),
    EmojiCategory(
        id = "food",
        label = "Food & Drink",
        icon = Icons.Rounded.Restaurant,
        emojis = listOf(
            "🍏", "🍎", "🍐", "🍊", "🍋", "🍌", "🍉", "🍇", "🍓", "🫐", "🍈", "🍒", "🍑", "🥭", "🍍", "🥥",
            "🥝", "🍅", "🥑", "🥦", "🥬", "🥒", "🌶️", "🌽", "🥕", "🧄", "🧅", "🥔", "🍞", "🥐", "🥖", "🧀",
            "🥚", "🍳", "🥞", "🧇", "🥓", "🥩", "🍗", "🍖", "🌭", "🍔", "🍟", "🍕", "🥪", "🌮", "🌯", "🥗",
            "🍝", "🍜", "🍲", "🍛", "🍣", "🍱", "🥟", "🍤", "🍚", "🍦", "🍧", "🍨", "🍩", "🍪", "🎂", "🍰",
            "🧁", "🍫", "🍬", "🍭", "☕", "🍵", "🧃", "🥤", "🧋", "🍺", "🍻", "🥂", "🍷", "🍸", "🍹", "🍾"
        )
    ),
    EmojiCategory(
        id = "activity",
        label = "Activity",
        icon = Icons.Rounded.SportsSoccer,
        emojis = listOf(
            "⚽", "🏀", "🏈", "⚾", "🥎", "🎾", "🏐", "🏉", "🥏", "🎱", "🪀", "🏓", "🏸", "🏒", "🏑", "🥍",
            "🏏", "🪃", "🥅", "⛳", "🪁", "🏹", "🎣", "🤿", "🥊", "🥋", "🎽", "🛹", "🛼", "🛷", "⛸️", "🎿",
            "🏋️", "🤸", "🏊", "🚴", "🏆", "🥇", "🥈", "🥉", "🏅", "🎖️", "🎫", "🎭", "🎨", "🎬", "🎤", "🎧",
            "🎼", "🎹", "🥁", "🎷", "🎺", "🎸", "🎻", "🎲", "♟️", "🎯", "🎳", "🎮", "🎰", "🧩", "🎉", "🎊"
        )
    ),
    EmojiCategory(
        id = "travel",
        label = "Travel & Places",
        icon = Icons.Rounded.Flight,
        emojis = listOf(
            "🚗", "🚕", "🚙", "🚌", "🚎", "🏎️", "🚓", "🚑", "🚒", "🚐", "🛻", "🚚", "🚛", "🚜", "🏍️", "🛵",
            "🚲", "🛴", "🚂", "🚆", "🚇", "Tram", "✈️", "🛫", "🛬", "🚀", "🛸", "🚁", "🛶", "⛵", "🚤", "🚢",
            "🏠", "🏡", "🏢", "🏣", "🏥", "🏦", "🏨", "🏪", "🏫", "🏛️", "⛪", "🕌", "🛕", "⛩️", "🗼", "🗽",
            "🗿", "🏝️", "🏖️", "🏜️", "🌋", "⛰️", "🏔️", "🏕️", "🌆", "🌇", "🌉", "🌌", "🌠", "🎇", "🎆", "🗺️"
        ).filter { it != "Tram" }
    ),
    EmojiCategory(
        id = "objects",
        label = "Objects",
        icon = Icons.Rounded.Lightbulb,
        emojis = listOf(
            "⌚", "📱", "💻", "⌨️", "🖥️", "🖨️", "🖱️", "🕹️", "💾", "💿", "📸", "📷", "📹", "🎥", "📞", "☎️",
            "📺", "📻", "🧭", "⏱️", "⏰", "🔋", "🔌", "💡", "🔦", "🕯️", "💸", "💵", "💰", "💳", "💎", "⚖️",
            "🔧", "🔨", "⚒️", "🛠️", "🔩", "⚙️", "🔒", "🔓", "🔑", "🗝️", "🔨", "🎁", "🎈", "🎀", "📦", "📫",
            "📝", "✏️", "✒️", "📌", "📍", "📎", "✂️", "📚", "📖", "🔍", "🔎", "📅", "📊", "📈", "📉", "🔔"
        )
    ),
    EmojiCategory(
        id = "symbols",
        label = "Symbols & Shapes",
        icon = Icons.Rounded.Tag,
        emojis = listOf(
            "❤️", "💔", "💯", "💢", "💥", "💫", "💦", "💨", "✅", "☑️", "✔️", "❌", "❎", "➕", "➖", "✖️",
            "➗", "‼️", "⁉️", "❓", "❔", "❕", "❗", "⚠️", "🚫", "⛔", "♻️", "✳️", "✴️", "❇️", "🔱", "🔰",
            "🔴", "🟠", "🟡", "🟢", "🔵", "🟣", "⚫", "⚪", "🟤", "🔺", "🔻", "🔸", "🔹", "🔶", "🔷", "▪️",
            "▶️", "⏸️", "⏹️", "⏺️", "⏭️", "⏮️", "🔀", "🔁", "🔂", "🎵", "🎶", "➕", "♾️", "💲", "™️", "©️"
        )
    ),
    EmojiCategory(
        id = "flags",
        label = "Flags",
        icon = Icons.Rounded.Flag,
        emojis = listOf(
            "🇱🇰", "🇮🇳", "🇺🇸", "🇬🇧", "🇨🇦", "🇦🇺", "🇳🇿", "🇸🇬", "🇲🇾", "🇯🇵", "🇰🇷", "🇨🇳", "🇹🇭", "🇻🇳", "🇮🇩", "🇵🇭",
            "🇵🇰", "🇧🇩", "🇳🇵", "🇲🇻", "🇦🇪", "🇸🇦", "🇶🇦", "🇰🇼", "🇴🇲", "🇧🇭", "🇮🇱", "🇹🇷", "🇪🇬", "🇿🇦", "🇳🇬", "🇰🇪",
            "🇩🇪", "🇫🇷", "🇮🇹", "🇪🇸", "🇵🇹", "🇳🇱", "🇧🇪", "🇨🇭", "🇦🇹", "🇸🇪", "🇳🇴", "🇩🇰", "🇫🇮", "🇮🇪", "🇵🇱", "🇺🇦",
            "🇷🇺", "🇬🇷", "🇧🇷", "🇦🇷", "🇲🇽", "🇨🇱", "🇨🇴", "🇵🇪", "🏁", "🚩", "🏳️", "🏴", "🏳️‍🌈", "🏴‍☠️", "🇺🇳", "🇪🇺"
        )
    )
)

private fun loadRecentEmojis(context: Context): List<String> {
    val raw = context.getSharedPreferences(RECENT_PREFS, Context.MODE_PRIVATE)
        .getString(RECENT_KEY, "")
        .orEmpty()
    if (raw.isBlank()) return listOf("😂", "❤️", "👍", "🔥", "😍", "🙏", "😊", "🎉")
    return raw.split("|").filter { it.isNotBlank() }.take(MAX_RECENTS)
}

private fun saveRecentEmoji(context: Context, emoji: String): List<String> {
    val next = (listOf(emoji) + loadRecentEmojis(context).filter { it != emoji }).take(MAX_RECENTS)
    context.getSharedPreferences(RECENT_PREFS, Context.MODE_PRIVATE)
        .edit()
        .putString(RECENT_KEY, next.joinToString("|"))
        .apply()
    return next
}

@Composable
fun EmojiPickerPanel(
    onEmojiSelected: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val mode = LocalVisualMode.current
    val shape = RoundedCornerShape(18.dp)
    var recents by remember { mutableStateOf(loadRecentEmojis(context)) }
    var selectedTab by remember { mutableIntStateOf(if (recents.isNotEmpty()) 0 else 1) }

    val activeCategory = EMOJI_CATEGORIES[selectedTab]
    val activeEmojis = if (activeCategory.id == "recent") recents else activeCategory.emojis

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .wyzeGlassCard(mode, shape)
            .padding(top = 6.dp, start = 6.dp, end = 6.dp, bottom = 4.dp)
    ) {
        // Category tab strip matching Windows Material Rounded icons
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp, vertical = 2.dp)
        ) {
            EMOJI_CATEGORIES.forEachIndexed { idx, cat ->
                val active = idx == selectedTab
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .height(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (active) CrimsonPrimary.copy(alpha = 0.22f) else Color.Transparent)
                        .clickable { selectedTab = idx }
                ) {
                    Icon(
                        imageVector = cat.icon,
                        contentDescription = cat.label,
                        tint = if (active) CrimsonPrimary else TextTertiary,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }

        HorizontalDivider(
            color = ObsidianBorder.copy(alpha = 0.45f),
            modifier = Modifier.padding(vertical = 4.dp)
        )

        Text(
            text = activeCategory.label,
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        )

        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 44.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(178.dp)
        ) {
            items(activeEmojis) { emoji ->
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            recents = saveRecentEmoji(context, emoji)
                            onEmojiSelected(emoji)
                        }
                ) {
                    Text(text = emoji, fontSize = 23.sp)
                }
            }
        }
    }
}
