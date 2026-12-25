package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.ChatHelpers
import com.example.model.StoryGroup
import com.example.model.StoryMediaType
import com.example.model.UserProfile
import com.example.ui.components.ChatAvatar
import com.example.ui.components.LocalVisualMode
import com.example.ui.components.wyzeGlassCard
import com.example.ui.theme.CrimsonContainer
import com.example.ui.theme.CrimsonDeep
import com.example.ui.theme.CrimsonPrimary
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary

@Composable
fun StoryTabScreen(
    me: UserProfile,
    storyGroups: List<StoryGroup>,
    nowMs: Long,
    onAddStory: () -> Unit,
    onOpenStoryGroup: (StoryGroup) -> Unit,
    modifier: Modifier = Modifier
) {
    val visualMode = LocalVisualMode.current
    val myGroup = storyGroups.firstOrNull { it.authorId == me.userId }
    val otherGroups = storyGroups.filter { it.authorId != me.userId }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        // Header
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 14.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Story",
                    style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary
                )
                Text(
                    text = "Mutual friends only · Manage friends in Profile",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
            Button(
                onClick = onAddStory,
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("story_tab_add_btn")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Add Story", style = MaterialTheme.typography.labelLarge)
            }
        }

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 24.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            // My Story hero card
            item(key = "my_story_card") {
                val cardShape = RoundedCornerShape(22.dp)
                Column(
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(cardShape)
                        .wyzeGlassCard(visualMode, cardShape)
                        .clickable {
                            if (myGroup != null) onOpenStoryGroup(myGroup) else onAddStory()
                        }
                        .padding(16.dp)
                        .testTag("my_story_card")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Box(contentAlignment = Alignment.BottomEnd) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(CircleShape)
                                    .border(
                                        width = 2.5.dp,
                                        brush = if (myGroup != null) {
                                            Brush.linearGradient(listOf(CrimsonPrimary, Color(0xFFF97316)))
                                        } else {
                                            Brush.linearGradient(listOf(ObsidianBorder, ObsidianBorder))
                                        },
                                        shape = CircleShape
                                    )
                                    .padding(3.dp)
                            ) {
                                ChatAvatar(
                                    initials = me.avatarInitials,
                                    photoUrl = me.photoUrl,
                                    size = 54.dp,
                                    accent = myGroup != null
                                )
                            }
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(CrimsonPrimary)
                                    .border(2.dp, ObsidianBg, CircleShape)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = "Add story",
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "My Story",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = TextPrimary
                            )
                            if (myGroup != null) {
                                val count = myGroup.stories.size
                                val totalViews = myGroup.stories.sumOf { s -> s.viewerUids.count { it != me.userId } }
                                val latest = myGroup.stories.lastOrNull()
                                Text(
                                    text = "$count active · ${ChatHelpers.formatTime(latest?.createdAt)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CrimsonSoft
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(Icons.Rounded.Visibility, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(13.dp))
                                    Text(
                                        text = "$totalViews views · Tap to view",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondary
                                    )
                                }
                            } else {
                                Text(
                                    text = "Share a text, photo, or video for 24 hours",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        QuickStoryChip(Icons.Rounded.TextFields, "Text", onAddStory, Modifier.weight(1f))
                        QuickStoryChip(Icons.Rounded.PhotoLibrary, "Photo", onAddStory, Modifier.weight(1f))
                        QuickStoryChip(Icons.Rounded.Videocam, "Video", onAddStory, Modifier.weight(1f))
                    }
                }
            }

            item(key = "recent_header") {
                Text(
                    text = if (otherGroups.isEmpty()) "Friends' Stories" else "Recent Updates (${otherGroups.size})",
                    style = MaterialTheme.typography.labelLarge,
                    color = TextSecondary,
                    modifier = Modifier.padding(top = 6.dp, start = 4.dp)
                )
            }

            if (otherGroups.isEmpty()) {
                item(key = "empty_stories") {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(22.dp))
                            .background(Color.White.copy(alpha = 0.025f))
                            .border(1.dp, ObsidianBorder.copy(alpha = 0.6f), RoundedCornerShape(22.dp))
                            .padding(horizontal = 24.dp, vertical = 40.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(60.dp)
                                .clip(CircleShape)
                                .background(CrimsonContainer.copy(alpha = 0.5f))
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = CrimsonSoft,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "No friend stories yet",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = TextPrimary
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Post your own 24h story above or check back when friends share updates.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
            } else {
                items(otherGroups, key = { it.authorId }) { group ->
                    val latest = group.stories.lastOrNull()
                    val remainingHrs = latest?.expiresAt?.toDate()?.time?.let { exp ->
                        (((exp - nowMs) / 3_600_000L) + 1L).coerceIn(1L, 24L)
                    } ?: 24L
                    val typeLabel = when (latest?.storyMediaType) {
                        StoryMediaType.IMAGE -> "Photo story"
                        StoryMediaType.VIDEO -> "Video story"
                        else -> "Text story"
                    }
                    val shape = RoundedCornerShape(20.dp)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shape)
                            .wyzeGlassCard(visualMode, shape)
                            .clickable { onOpenStoryGroup(group) }
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                            .testTag("story_list_item_${group.authorId}")
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(58.dp)
                                .clip(CircleShape)
                                .border(
                                    width = 2.5.dp,
                                    brush = if (group.hasUnviewed) {
                                        Brush.linearGradient(listOf(CrimsonPrimary, Color(0xFFFB7185), Color(0xFFF97316)))
                                    } else {
                                        Brush.linearGradient(listOf(ObsidianBorder, ObsidianBorder))
                                    },
                                    shape = CircleShape
                                )
                                .padding(3.dp)
                        ) {
                            ChatAvatar(
                                initials = group.authorInitials,
                                photoUrl = group.authorPhotoUrl,
                                size = 48.dp,
                                accent = group.hasUnviewed
                            )
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = group.authorDisplayName,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = if (group.hasUnviewed) TextPrimary else TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${group.stories.size} · $typeLabel · ${ChatHelpers.formatTime(latest?.createdAt)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (group.hasUnviewed) CrimsonDeep.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.06f))
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Schedule,
                                contentDescription = null,
                                tint = if (group.hasUnviewed) CrimsonSoft else TextTertiary,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = "${remainingHrs}h",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (group.hasUnviewed) CrimsonSoft else TextTertiary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickStoryChip(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(CrimsonContainer.copy(alpha = 0.45f))
            .border(1.dp, CrimsonPrimary.copy(alpha = 0.3f), RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp)
    ) {
        Icon(icon, contentDescription = null, tint = CrimsonSoft, modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = TextPrimary,
            maxLines = 1
        )
    }
}
