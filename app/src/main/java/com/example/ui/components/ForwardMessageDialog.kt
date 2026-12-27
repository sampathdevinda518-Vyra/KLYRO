package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Forward
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.model.Conversation
import com.example.model.GroupChat
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceElevated
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun ForwardMessageDialog(
    myUid: String,
    conversations: List<Conversation>,
    groups: List<GroupChat>,
    previewLabel: String,
    onSelectDM: (Conversation) -> Unit,
    onSelectGroup: (GroupChat) -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(ObsidianSurface)
                .border(1.dp, ObsidianBorder, RoundedCornerShape(22.dp))
                .padding(16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.Forward, contentDescription = null, tint = CrimsonSoft, modifier = Modifier.size(20.dp))
                    Text(
                        text = "Forward to…",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close", tint = TextSecondary)
                }
            }
            Text(
                text = previewLabel,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(10.dp))
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.heightIn(max = 320.dp)
            ) {
                items(conversations, key = { "dm_${it.id}" }) { conv ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(ObsidianSurfaceElevated.copy(alpha = 0.7f))
                            .clickable {
                                onSelectDM(conv)
                                onDismiss()
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        ChatAvatar(
                            initials = conv.peerInitials(myUid),
                            photoUrl = conv.peerPhotoUrl(myUid),
                            size = 38.dp
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(conv.peerDisplayName(myUid), style = MaterialTheme.typography.bodyMedium, color = TextPrimary, maxLines = 1)
                            Text("@${conv.peerUsername(myUid)}", style = MaterialTheme.typography.labelSmall, color = CrimsonSoft, maxLines = 1)
                        }
                    }
                }
                items(groups, key = { "grp_${it.id}" }) { grp ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(ObsidianSurfaceElevated.copy(alpha = 0.7f))
                            .clickable {
                                onSelectGroup(grp)
                                onDismiss()
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        ChatAvatar(
                            initials = grp.initials,
                            photoUrl = grp.photoUrl,
                            size = 38.dp,
                            accent = false
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(grp.name, style = MaterialTheme.typography.bodyMedium, color = TextPrimary, maxLines = 1)
                            Text("Group · ${grp.memberUids.size} members", style = MaterialTheme.typography.labelSmall, color = TextSecondary, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}
