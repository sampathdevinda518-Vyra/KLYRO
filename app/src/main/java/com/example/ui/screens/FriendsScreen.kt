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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PersonRemove
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.model.ChatHelpers
import com.example.model.DirectoryEntry
import com.example.model.Friendship
import com.example.model.UserPresence
import com.example.model.UserProfile
import com.example.ui.components.ChatAvatar
import com.example.ui.components.LocalVisualMode
import com.example.ui.components.wyzeGlassCard
import com.example.ui.theme.CrimsonContainer
import com.example.ui.theme.CrimsonPrimary
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary
import kotlinx.coroutines.launch

@Composable
fun FriendsScreenDialog(
    me: UserProfile,
    friendships: List<Friendship>,
    peerPresenceMap: Map<String, UserPresence>,
    nowMs: Long,
    onLookupUsername: suspend (String) -> Result<DirectoryEntry?>,
    onSendRequest: (DirectoryEntry) -> Unit,
    onAcceptRequest: (String) -> Unit,
    onDeclineOrRemove: (String, String) -> Unit,
    onOpenChat: (DirectoryEntry) -> Unit,
    onDismiss: () -> Unit
) {
    val visualMode = LocalVisualMode.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var foundEntry by remember { mutableStateOf<DirectoryEntry?>(null) }
    var searchNote by remember { mutableStateOf<String?>(null) }

    val mutualFriends = remember(friendships, me.userId) {
        friendships.filter { it.isAccepted }
    }
    val incoming = remember(friendships, me.userId) {
        friendships.filter { it.isIncomingFor(me.userId) }
    }
    val outgoing = remember(friendships, me.userId) {
        friendships.filter { it.isOutgoingFor(me.userId) }
    }

    val doSearch: () -> Unit = {
        val raw = query.trim()
        if (raw.isNotEmpty()) {
            scope.launch {
                searching = true
                foundEntry = null
                searchNote = null
                onLookupUsername(raw)
                    .onSuccess { entry ->
                        if (entry == null) searchNote = "No user found for @${raw.removePrefix("@")}."
                        else foundEntry = entry
                    }
                    .onFailure { searchNote = it.message ?: "Lookup failed." }
                searching = false
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(ObsidianBg)
                .statusBarsPadding()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ObsidianSurface)
                    .padding(horizontal = 8.dp, vertical = 10.dp)
            ) {
                IconButton(onClick = onDismiss, modifier = Modifier.testTag("friends_back_btn")) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = TextPrimary)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Friends & Requests",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary
                    )
                    Text(
                        text = "Mutual friends can see each other's 24h stories",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = {
                        query = it.filter { ch -> ch != ' ' && ch != '\n' }.take(25)
                        if (query.isBlank()) {
                            foundEntry = null
                            searchNote = null
                        }
                    },
                    placeholder = { Text("Add friend by exact @username…", color = TextTertiary) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = TextSecondary) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(
                                onClick = doSearch,
                                modifier = Modifier.testTag("friends_search_btn")
                            ) {
                                if (searching) {
                                    CircularProgressIndicator(Modifier.size(18.dp), color = CrimsonPrimary, strokeWidth = 2.dp)
                                } else {
                                    Icon(Icons.Rounded.PersonAdd, contentDescription = "Search user", tint = CrimsonPrimary)
                                }
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(999.dp),
                    colors = wyzeTextFieldColors(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { doSearch() }),
                    modifier = Modifier.fillMaxWidth().testTag("friends_search_input")
                )

                searchNote?.let { note ->
                    Text(note, style = MaterialTheme.typography.bodySmall, color = CrimsonSoft)
                }

                foundEntry?.let { entry ->
                    val existing = friendships.firstOrNull { it.peerUid(me.userId) == entry.userId }
                    val shape = RoundedCornerShape(18.dp)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shape)
                            .wyzeGlassCard(visualMode, shape)
                            .padding(12.dp)
                    ) {
                        ChatAvatar(initials = entry.avatarInitials, photoUrl = entry.photoUrl, size = 44.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(entry.displayName, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            Text("@${entry.username}", style = MaterialTheme.typography.bodySmall, color = CrimsonSoft)
                        }
                        when {
                            entry.userId == me.userId -> Text("You", color = TextTertiary, style = MaterialTheme.typography.labelMedium)
                            existing?.isAccepted == true -> Text("Friends", color = SuccessGreen, style = MaterialTheme.typography.labelMedium)
                            existing?.isIncomingFor(me.userId) == true -> Button(
                                onClick = {
                                    onAcceptRequest(existing.id)
                                    foundEntry = null
                                    query = ""
                                },
                                shape = RoundedCornerShape(99.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen),
                                modifier = Modifier.height(48.dp)
                            ) { Text("Accept") }
                            existing?.isOutgoingFor(me.userId) == true -> Text("Pending", color = TextSecondary, style = MaterialTheme.typography.labelMedium)
                            else -> Button(
                                onClick = {
                                    onSendRequest(entry)
                                    foundEntry = null
                                    query = ""
                                },
                                shape = RoundedCornerShape(99.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary),
                                modifier = Modifier.height(48.dp).testTag("friends_send_request_btn")
                            ) { Text("Add") }
                        }
                    }
                }

                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    if (incoming.isNotEmpty()) {
                        item(key = "hdr_incoming") {
                            Text(
                                text = "Pending Requests (${incoming.size})",
                                style = MaterialTheme.typography.labelLarge,
                                color = CrimsonSoft,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                        items(incoming, key = { "in_${it.id}" }) { req ->
                            val shape = RoundedCornerShape(18.dp)
                            Column(
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(shape)
                                    .background(CrimsonContainer.copy(alpha = 0.25f))
                                    .border(1.dp, CrimsonPrimary.copy(alpha = 0.4f), shape)
                                    .padding(12.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    ChatAvatar(
                                        initials = req.peerInitials(me.userId),
                                        photoUrl = req.peerPhotoUrl(me.userId),
                                        size = 44.dp
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            req.peerDisplayName(me.userId),
                                            style = MaterialTheme.typography.titleSmall,
                                            color = TextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            "@${req.peerUsername(me.userId)} wants to be friends",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextSecondary
                                        )
                                    }
                                }
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Button(
                                        onClick = { onAcceptRequest(req.id) },
                                        shape = RoundedCornerShape(99.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen),
                                        contentPadding = PaddingValues(horizontal = 16.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("accept_friend_${req.id}")
                                    ) {
                                        Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Accept", color = Color.White, fontWeight = FontWeight.SemiBold)
                                    }
                                    OutlinedButton(
                                        onClick = { onDeclineOrRemove(req.id, "Request rejected.") },
                                        shape = RoundedCornerShape(99.dp),
                                        contentPadding = PaddingValues(horizontal = 16.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("decline_friend_${req.id}")
                                    ) {
                                        Icon(Icons.Rounded.Close, contentDescription = null, tint = CrimsonSoft, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Reject", color = CrimsonSoft, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    }

                    if (outgoing.isNotEmpty()) {
                        item(key = "hdr_outgoing") {
                            Text(
                                text = "Sent Requests (${outgoing.size})",
                                style = MaterialTheme.typography.labelLarge,
                                color = TextSecondary,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                        }
                        items(outgoing, key = { "out_${it.id}" }) { req ->
                            val shape = RoundedCornerShape(18.dp)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(shape)
                                    .wyzeGlassCard(visualMode, shape)
                                    .padding(12.dp)
                            ) {
                                ChatAvatar(
                                    initials = req.peerInitials(me.userId),
                                    photoUrl = req.peerPhotoUrl(me.userId),
                                    size = 42.dp
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(req.peerDisplayName(me.userId), style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                    Text("Waiting for @${req.peerUsername(me.userId)} to accept", style = MaterialTheme.typography.bodySmall, color = TextTertiary)
                                }
                                OutlinedButton(
                                    onClick = { onDeclineOrRemove(req.id, "Request cancelled.") },
                                    shape = RoundedCornerShape(99.dp),
                                    modifier = Modifier.height(48.dp)
                                ) {
                                    Text("Cancel", color = CrimsonSoft)
                                }
                            }
                        }
                    }

                    item(key = "hdr_mutual") {
                        Text(
                            text = "Mutual Friends (${mutualFriends.size})",
                            style = MaterialTheme.typography.labelLarge,
                            color = TextSecondary,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }

                    if (mutualFriends.isEmpty()) {
                        item(key = "empty_friends") {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(Color.White.copy(alpha = 0.03f))
                                    .border(1.dp, ObsidianBorder.copy(alpha = 0.6f), RoundedCornerShape(18.dp))
                                    .padding(24.dp)
                            ) {
                                Text(
                                    text = "No mutual friends yet. Add someone by @username above — stories stay private until both accept.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                        }
                    } else {
                        items(mutualFriends, key = { "fr_${it.id}" }) { fr ->
                            val peerUid = fr.peerUid(me.userId)
                            val peerPresence = peerPresenceMap[peerUid]
                            val online = ChatHelpers.isEffectivelyOnline(peerPresence, nowMs)
                            val shape = RoundedCornerShape(18.dp)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(shape)
                                    .wyzeGlassCard(visualMode, shape)
                                    .padding(12.dp)
                            ) {
                                ChatAvatar(
                                    initials = fr.peerInitials(me.userId),
                                    photoUrl = fr.peerPhotoUrl(me.userId),
                                    size = 46.dp,
                                    showOnlineDot = true,
                                    isOnline = online
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(fr.peerDisplayName(me.userId), style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                    Text(
                                        text = if (online) "Online · Mutual friend" else "@${fr.peerUsername(me.userId)} · Mutual friend",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (online) SuccessGreen else TextSecondary
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        onOpenChat(
                                            DirectoryEntry(
                                                docId = fr.peerUsername(me.userId),
                                                userId = peerUid,
                                                username = fr.peerUsername(me.userId),
                                                displayName = fr.peerDisplayName(me.userId),
                                                photoUrl = fr.peerPhotoUrl(me.userId),
                                                avatarInitials = fr.peerInitials(me.userId)
                                            )
                                        )
                                        onDismiss()
                                    },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(Icons.Rounded.ChatBubbleOutline, contentDescription = "Message friend", tint = CrimsonSoft)
                                }
                                IconButton(
                                    onClick = { onDeclineOrRemove(fr.id, "Removed from friends.") },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(Icons.Rounded.PersonRemove, contentDescription = "Remove friend", tint = TextTertiary)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
