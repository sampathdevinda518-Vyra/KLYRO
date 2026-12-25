package com.example.ui.components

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
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExitToApp
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PersonRemove
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.media.MediaCompression
import com.example.model.DirectoryEntry
import com.example.model.GroupChat
import com.example.model.UserProfile
import com.example.security.AppLockManager
import com.example.ui.screens.wyzeTextFieldColors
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
fun GroupInfoDialog(
    group: GroupChat,
    me: UserProfile,
    onLookupUsername: suspend (String) -> Result<DirectoryEntry?>,
    onUpdateInfo: (name: String, photoUrl: String?) -> Unit,
    onAddMember: (DirectoryEntry) -> Unit,
    onRemoveMember: (memberUid: String, displayName: String) -> Unit,
    onLeaveGroup: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isAdmin = group.adminId == me.userId
    var groupName by remember(group.id, group.name) { mutableStateOf(group.name) }
    var pendingPhoto by remember(group.id) { mutableStateOf<String?>(null) }
    var addQuery by remember { mutableStateOf("") }
    var addNote by remember { mutableStateOf<String?>(null) }
    var showLeaveConfirm by remember { mutableStateOf(false) }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                MediaCompression.compressAvatarToDataUrl(context, uri)
                    .onSuccess { dataUrl ->
                        pendingPhoto = dataUrl
                        onUpdateInfo(groupName, dataUrl)
                    }
                    .onFailure { addNote = it.message ?: "Could not compress group photo." }
            }
        }
    }

    val members = remember(group.memberUids, group.members) { group.allMembersList() }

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
                Text(
                    text = "Group Info",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary
                )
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
                    modifier = Modifier.clickable(enabled = isAdmin) {
                        AppLockManager.suppressNextBackgroundLock = true
                        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                ) {
                    ChatAvatar(
                        initials = group.initials,
                        photoUrl = pendingPhoto ?: group.photoUrl,
                        size = 58.dp,
                        accent = true
                    )
                    if (isAdmin) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(CrimsonPrimary)
                        ) {
                            Icon(Icons.Rounded.PhotoCamera, contentDescription = "Change group photo", tint = Color.White, modifier = Modifier.size(13.dp))
                        }
                    }
                }
                if (isAdmin) {
                    OutlinedTextField(
                        value = groupName,
                        onValueChange = { if (it.length <= 60) groupName = it },
                        label = { Text("Group Name") },
                        singleLine = true,
                        colors = wyzeTextFieldColors(),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f).testTag("group_info_name_input")
                    )
                } else {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(group.name, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = TextPrimary)
                        Text("${members.size} members", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    }
                }
            }

            if (isAdmin && groupName.trim() != group.name && groupName.isNotBlank()) {
                Button(
                    onClick = { onUpdateInfo(groupName, pendingPhoto) },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Text("Save Group Name")
                }
            }

            if (isAdmin) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        value = addQuery,
                        onValueChange = {
                            addQuery = it.filter { ch -> ch != ' ' && ch != '\n' }.take(25)
                            addNote = null
                        },
                        placeholder = { Text("Add @username…", color = TextTertiary) },
                        singleLine = true,
                        colors = wyzeTextFieldColors(),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f).testTag("group_add_member_input")
                    )
                    IconButton(
                        onClick = {
                            val raw = addQuery.trim()
                            if (raw.isNotEmpty()) {
                                scope.launch {
                                    onLookupUsername(raw)
                                        .onSuccess { entry ->
                                            if (entry == null) addNote = "User @${raw.removePrefix("@")} not found."
                                            else {
                                                onAddMember(entry)
                                                addQuery = ""
                                                addNote = null
                                            }
                                        }
                                        .onFailure { addNote = it.message ?: "Lookup failed." }
                                }
                            }
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(CrimsonPrimary)
                            .testTag("group_add_member_btn")
                    ) {
                        Icon(Icons.Rounded.PersonAdd, contentDescription = "Add member", tint = Color.White)
                    }
                }
                addNote?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = CrimsonSoft)
                }
            }

            HorizontalDivider(color = ObsidianBorder.copy(alpha = 0.6f))
            Text(
                text = "Members (${members.size})",
                style = MaterialTheme.typography.labelLarge,
                color = TextSecondary
            )

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(vertical = 2.dp),
                modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp)
            ) {
                items(members, key = { it.userId }) { m ->
                    val memberIsAdmin = m.userId == group.adminId
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                    ) {
                        ChatAvatar(initials = m.initials, photoUrl = m.photoUrl, size = 38.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (m.userId == me.userId) "${m.displayName} (You)" else m.displayName,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = TextPrimary
                            )
                            Text(
                                text = if (memberIsAdmin) "@${m.username} · Admin" else "@${m.username}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (memberIsAdmin) SuccessGreen else TextTertiary
                            )
                        }
                        if (memberIsAdmin) {
                            Icon(Icons.Rounded.AdminPanelSettings, contentDescription = "Admin", tint = CrimsonSoft, modifier = Modifier.size(18.dp))
                        } else if (isAdmin) {
                            IconButton(
                                onClick = { onRemoveMember(m.userId, m.displayName) },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(Icons.Rounded.PersonRemove, contentDescription = "Remove ${m.displayName}", tint = CrimsonSoft, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }

            OutlinedButton(
                onClick = { showLeaveConfirm = true },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .border(1.dp, CrimsonPrimary.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                    .testTag("leave_group_btn")
            ) {
                Icon(Icons.Rounded.ExitToApp, contentDescription = null, tint = CrimsonSoft, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Leave Group", color = CrimsonSoft, fontWeight = FontWeight.SemiBold)
            }
        }
    }

    if (showLeaveConfirm) {
        AlertDialog(
            onDismissRequest = { showLeaveConfirm = false },
            containerColor = ObsidianSurface,
            title = { Text("Leave \"${group.name}\"?", color = TextPrimary) },
            text = { Text("You will stop receiving messages from this group.", color = TextSecondary) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showLeaveConfirm = false
                        onLeaveGroup()
                    }
                ) { Text("Leave", color = CrimsonPrimary, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(onClick = { showLeaveConfirm = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }
}
