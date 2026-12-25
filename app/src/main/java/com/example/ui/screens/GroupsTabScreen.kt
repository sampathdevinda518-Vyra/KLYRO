package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.media.MediaCompression
import com.example.model.ChatHelpers
import com.example.model.DirectoryEntry
import com.example.model.Friendship
import com.example.model.GroupChat
import com.example.model.MessageType
import com.example.model.UiState
import com.example.model.UserProfile
import com.example.security.AppLockManager
import com.example.ui.components.ChatAvatar
import com.example.ui.components.LocalVisualMode
import com.example.ui.components.wyzeGlassCard
import com.example.ui.theme.CrimsonContainer
import com.example.ui.theme.CrimsonPrimary
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary
import kotlinx.coroutines.launch

@Composable
fun GroupsTabScreen(
    me: UserProfile,
    groupsState: UiState<List<GroupChat>>,
    friendships: List<Friendship>,
    activeGroupId: String?,
    onOpenGroup: (String) -> Unit,
    onLookupUsername: suspend (String) -> Result<DirectoryEntry?>,
    onCreateGroup: (name: String, photoUrl: String?, members: List<DirectoryEntry>, onDone: (String) -> Unit) -> Unit,
    modifier: Modifier = Modifier
) {
    val visualMode = LocalVisualMode.current
    var showCreateDialog by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 14.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Groups",
                    style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary
                )
                Text(
                    text = "Private group chats kept separate from DMs",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
            Button(
                onClick = { showCreateDialog = true },
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                modifier = Modifier.height(48.dp).testTag("create_group_btn")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Create", style = MaterialTheme.typography.labelLarge)
            }
        }

        when (groupsState) {
            UiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = CrimsonPrimary)
            }

            is UiState.Error -> Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                Text(groupsState.message, style = MaterialTheme.typography.bodySmall, color = CrimsonSoft)
            }

            is UiState.Success -> {
                val groups = groupsState.data
                if (groups.isEmpty()) {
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
                            Icon(Icons.Rounded.Group, contentDescription = null, tint = CrimsonSoft, modifier = Modifier.size(30.dp))
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "No groups yet",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = TextPrimary
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Tap Create to start a group chat with friends.",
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
                        items(groups, key = { it.id }) { group ->
                            val selected = group.id == activeGroupId
                            val unread = group.unreadCountFor(me.userId)
                            val shape = RoundedCornerShape(20.dp)
                            val previewPrefix = when {
                                group.lastMessageType == MessageType.NONE.name -> ""
                                group.lastMessageSenderId == me.userId -> "You: "
                                group.lastMessageSenderName.isNotBlank() -> "${group.lastMessageSenderName.substringBefore(" ")}: "
                                else -> ""
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(shape)
                                    .then(
                                        if (selected) {
                                            Modifier
                                                .background(CrimsonContainer.copy(alpha = 0.62f), shape)
                                                .border(1.dp, CrimsonPrimary.copy(alpha = 0.58f), shape)
                                        } else {
                                            Modifier.wyzeGlassCard(visualMode, shape)
                                        }
                                    )
                                    .clickable { onOpenGroup(group.id) }
                                    .padding(horizontal = 13.dp, vertical = 12.dp)
                                    .testTag("group_item_${group.id}")
                            ) {
                                ChatAvatar(
                                    initials = group.initials,
                                    photoUrl = group.photoUrl,
                                    size = 50.dp,
                                    accent = selected || unread > 0
                                )
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = group.name,
                                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = TextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            text = ChatHelpers.formatTime(group.lastMessageAt),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (unread > 0) CrimsonSoft else TextTertiary
                                        )
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = "$previewPrefix${group.lastMessagePreview}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (unread > 0) TextPrimary else TextSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (unread > 0) {
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = Modifier
                                                    .clip(CircleShape)
                                                    .background(CrimsonPrimary)
                                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                                            ) {
                                                Text(
                                                    text = if (unread > 99) "99+" else "$unread",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                    color = Color.White
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        text = "${group.memberUids.size} members",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextTertiary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        CreateGroupDialog(
            me = me,
            mutualFriends = remember(friendships, me.userId) {
                friendships.filter { it.isAccepted }.map { fr ->
                    DirectoryEntry(
                        docId = fr.peerUsername(me.userId),
                        userId = fr.peerUid(me.userId),
                        username = fr.peerUsername(me.userId),
                        displayName = fr.peerDisplayName(me.userId),
                        photoUrl = fr.peerPhotoUrl(me.userId),
                        avatarInitials = fr.peerInitials(me.userId)
                    )
                }
            },
            onLookupUsername = onLookupUsername,
            onCreate = { name, photoUrl, members ->
                onCreateGroup(name, photoUrl, members) { groupId ->
                    showCreateDialog = false
                    onOpenGroup(groupId)
                }
            },
            onDismiss = { showCreateDialog = false }
        )
    }
}

@Composable
private fun CreateGroupDialog(
    me: UserProfile,
    mutualFriends: List<DirectoryEntry>,
    onLookupUsername: suspend (String) -> Result<DirectoryEntry?>,
    onCreate: (name: String, photoUrl: String?, members: List<DirectoryEntry>) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var photoUrl by remember { mutableStateOf<String?>(null) }
    var addQuery by remember { mutableStateOf("") }
    var note by remember { mutableStateOf<String?>(null) }
    val selected = remember { mutableStateListOf<DirectoryEntry>() }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                MediaCompression.compressAvatarToDataUrl(context, uri)
                    .onSuccess { photoUrl = it }
                    .onFailure { note = it.message ?: "Could not compress group photo." }
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(ObsidianSurface)
                .border(1.dp, ObsidianBorder, RoundedCornerShape(24.dp))
                .padding(18.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Create Group", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = TextPrimary)
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close", tint = TextSecondary)
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    contentAlignment = Alignment.BottomEnd,
                    modifier = Modifier.clickable {
                        AppLockManager.suppressNextBackgroundLock = true
                        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                ) {
                    ChatAvatar(
                        initials = if (name.isBlank()) "GR" else ChatHelpers.initialsFor(name),
                        photoUrl = photoUrl,
                        size = 54.dp,
                        accent = true
                    )
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.size(20.dp).clip(CircleShape).background(CrimsonPrimary)
                    ) {
                        Icon(Icons.Rounded.PhotoCamera, contentDescription = "Pick group photo", tint = Color.White, modifier = Modifier.size(12.dp))
                    }
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { if (it.length <= 60) name = it },
                    label = { Text("Group Name") },
                    singleLine = true,
                    colors = wyzeTextFieldColors(),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f).testTag("new_group_name_input")
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = addQuery,
                    onValueChange = {
                        addQuery = it.filter { ch -> ch != ' ' && ch != '\n' }.take(25)
                        note = null
                    },
                    placeholder = { Text("Add member by @username…", color = TextTertiary) },
                    singleLine = true,
                    colors = wyzeTextFieldColors(),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = {
                        val raw = addQuery.trim()
                        if (raw.isNotEmpty()) {
                            scope.launch {
                                onLookupUsername(raw)
                                    .onSuccess { entry ->
                                        when {
                                            entry == null -> note = "No user found for @${raw.removePrefix("@")}."
                                            entry.userId == me.userId -> note = "You're already in the group."
                                            selected.any { it.userId == entry.userId } -> note = "@${entry.username} already added."
                                            else -> {
                                                selected.add(entry)
                                                addQuery = ""
                                            }
                                        }
                                    }
                                    .onFailure { note = it.message ?: "Lookup failed." }
                            }
                        }
                    },
                    modifier = Modifier.size(48.dp).clip(CircleShape).background(CrimsonContainer)
                ) {
                    Icon(Icons.Rounded.PersonAdd, contentDescription = "Add user", tint = CrimsonSoft)
                }
            }
            note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = CrimsonSoft) }

            val candidateList = (mutualFriends + selected).distinctBy { it.userId }
            if (candidateList.isNotEmpty()) {
                Text("Members (${selected.size} selected)", style = MaterialTheme.typography.labelLarge, color = TextSecondary)
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(max = 200.dp)
                ) {
                    items(candidateList, key = { it.userId }) { entry ->
                        val picked = selected.any { it.userId == entry.userId }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (picked) CrimsonContainer.copy(alpha = 0.45f) else Color.Transparent)
                                .clickable {
                                    if (picked) selected.removeAll { it.userId == entry.userId }
                                    else selected.add(entry)
                                }
                                .padding(horizontal = 8.dp, vertical = 8.dp)
                        ) {
                            ChatAvatar(initials = entry.avatarInitials, photoUrl = entry.photoUrl, size = 36.dp)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(entry.displayName, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                                Text("@${entry.username}", style = MaterialTheme.typography.labelSmall, color = TextTertiary)
                            }
                            if (picked) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = "Selected", tint = SuccessGreen, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }
            }

            Button(
                onClick = { onCreate(name, photoUrl, selected.toList()) },
                enabled = name.isNotBlank(),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary),
                modifier = Modifier.fillMaxWidth().height(50.dp).testTag("confirm_create_group_btn")
            ) {
                Text("Create Group (${selected.size + 1} members)", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
