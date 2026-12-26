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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallMade
import androidx.compose.material.icons.rounded.CallMissed
import androidx.compose.material.icons.rounded.CallReceived
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.CallLogEntry
import com.example.model.ChatHelpers
import com.example.model.UserProfile
import com.example.model.ViewedUserProfile
import com.example.ui.components.ChatAvatar
import com.example.ui.components.LocalVisualMode
import com.example.ui.components.wyzeGlassCard
import com.example.ui.theme.CrimsonContainer
import com.example.ui.theme.CrimsonPrimary
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private fun callDateGroupLabel(date: Date?): String {
    if (date == null) return "Earlier"
    val cal = Calendar.getInstance().apply { time = date }
    val today = Calendar.getInstance()
    val yesterday = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
    return when {
        cal.get(Calendar.YEAR) == today.get(Calendar.YEAR) &&
            cal.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR) -> "Today"
        cal.get(Calendar.YEAR) == yesterday.get(Calendar.YEAR) &&
            cal.get(Calendar.DAY_OF_YEAR) == yesterday.get(Calendar.DAY_OF_YEAR) -> "Yesterday"
        else -> SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(date)
    }
}

@Composable
fun CallsTabScreen(
    me: UserProfile,
    callLogs: List<CallLogEntry>,
    onCallBack: (CallLogEntry) -> Unit,
    onDeleteLog: (String) -> Unit,
    onViewProfile: (ViewedUserProfile) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val visualMode = LocalVisualMode.current
    val groupedLogs = remember(callLogs) {
        val buckets = linkedMapOf<String, MutableList<CallLogEntry>>()
        callLogs.sortedByDescending { it.createdAt?.toDate()?.time ?: 0L }.forEach { log ->
            val label = callDateGroupLabel(log.createdAt?.toDate())
            buckets.getOrPut(label) { mutableListOf() }.add(log)
        }
        buckets.entries.toList()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Text(
            text = "Calls",
            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
            color = TextPrimary
        )
        Text(
            text = "Grouped by date · Tap an avatar for profile",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
            modifier = Modifier.padding(bottom = 14.dp)
        )

        if (callLogs.isEmpty()) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.fillMaxSize().padding(24.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(CrimsonContainer.copy(alpha = 0.45f))
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Call,
                        contentDescription = null,
                        tint = CrimsonSoft,
                        modifier = Modifier.size(30.dp)
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "No calls yet",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = TextPrimary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Tap the phone icon inside any chat to start a free voice call.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 24.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                groupedLogs.forEach { (dateLabel, entries) ->
                    item(key = "header_$dateLabel") {
                        Text(
                            text = dateLabel.uppercase(Locale.getDefault()),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = CrimsonSoft,
                            modifier = Modifier.padding(start = 6.dp, top = 8.dp, bottom = 2.dp)
                        )
                    }
                    items(entries, key = { it.id }) { log ->
                        val isOutgoing = log.isOutgoing(me.userId)
                        val isMissed = log.isMissedFor(me.userId)
                        val peerUid = log.peerUid(me.userId)
                        val peerUsername = log.peerUsername(me.userId)
                        val peerName = log.peerDisplayName(me.userId).ifBlank { "@$peerUsername" }
                        val peerInitials = log.peerInitials(me.userId).ifBlank { "KL" }
                        val peerPhoto = log.peerPhotoUrl(me.userId)
                        val shape = RoundedCornerShape(20.dp)

                        val directionLabel = when {
                            isMissed -> "Missed"
                            isOutgoing && log.status == "MISSED" -> "Outgoing · No answer"
                            isOutgoing -> "Outgoing"
                            else -> "Incoming"
                        }
                        val statusColor = when {
                            isMissed -> CrimsonPrimary
                            isOutgoing -> TextSecondary
                            else -> SuccessGreen
                        }
                        val durationText = if (log.durationSec > 0L) {
                            " · ${ChatHelpers.formatDuration(log.durationSec * 1000L)}"
                        } else ""
                        val timeOnly = log.createdAt?.toDate()?.let {
                            SimpleDateFormat("HH:mm", Locale.getDefault()).format(it)
                        } ?: ""

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(shape)
                                .wyzeGlassCard(visualMode, shape)
                                .clickable { onCallBack(log) }
                                .padding(horizontal = 13.dp, vertical = 11.dp)
                                .testTag("call_log_item_${log.id}")
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable {
                                        onViewProfile(
                                            ViewedUserProfile(
                                                userId = peerUid,
                                                username = peerUsername,
                                                displayName = peerName,
                                                initials = peerInitials,
                                                photoUrl = peerPhoto
                                            )
                                        )
                                    }
                            ) {
                                ChatAvatar(
                                    initials = peerInitials,
                                    photoUrl = peerPhoto,
                                    size = 48.dp,
                                    accent = isMissed
                                )
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = peerName,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (isMissed) CrimsonSoft else TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(
                                        imageVector = when {
                                            isMissed -> Icons.Rounded.CallMissed
                                            isOutgoing -> Icons.Rounded.CallMade
                                            else -> Icons.Rounded.CallReceived
                                        },
                                        contentDescription = directionLabel,
                                        tint = statusColor,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = "$directionLabel$durationText · $timeOnly",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isMissed) CrimsonPrimary else TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            IconButton(
                                onClick = { onCallBack(log) },
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(CrimsonPrimary.copy(alpha = 0.14f))
                                    .border(1.dp, CrimsonPrimary.copy(alpha = 0.25f), CircleShape)
                                    .testTag("call_log_callback_${log.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Call,
                                    contentDescription = "Call back $peerName",
                                    tint = CrimsonSoft,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            IconButton(
                                onClick = { onDeleteLog(log.id) },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Remove call log",
                                    tint = TextTertiary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
