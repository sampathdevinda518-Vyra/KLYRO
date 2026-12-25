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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.model.ChatHelpers
import com.example.model.UserProfile
import com.example.security.AppLockManager
import com.example.ui.components.ChatAvatar
import com.example.ui.theme.CrimsonDeep
import com.example.ui.theme.CrimsonPrimary
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceElevated
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary

@Composable
fun ProfileScreenDialog(
    profile: UserProfile,
    email: String?,
    mutualFriendsCount: Int,
    pendingFriendRequestsCount: Int,
    isSaving: Boolean,
    errorMessage: String?,
    onOpenFriends: () -> Unit,
    onSaveProfile: (displayName: String, username: String, onDone: () -> Unit) -> Unit,
    onUploadPhoto: (Uri) -> Unit,
    onRemovePhoto: () -> Unit,
    onNotice: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var displayName by remember(profile.userId, profile.displayName) { mutableStateOf(profile.displayName) }
    var username by remember(profile.userId, profile.username) { mutableStateOf(profile.username) }

    val avatarPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri -> if (uri != null) onUploadPhoto(uri) }

    val avatarFallback = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri -> if (uri != null) onUploadPhoto(uri) }

    val normalized = ChatHelpers.normalizeUsername(username)
    val valid = ChatHelpers.isValidUsername(normalized) && displayName.isNotBlank()
    val hasChanges = displayName.trim() != profile.displayName || normalized != profile.username

    val launchPicker: () -> Unit = {
        AppLockManager.suppressNextBackgroundLock = true
        runCatching {
            avatarPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }.onFailure {
            runCatching { avatarFallback.launch("image/*") }
                .onFailure {
                    AppLockManager.suppressNextBackgroundLock = false
                    onNotice("Could not open photo picker.")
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
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ObsidianSurface)
                    .padding(horizontal = 8.dp, vertical = 10.dp)
            ) {
                IconButton(onClick = onDismiss, modifier = Modifier.testTag("profile_back_btn")) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = TextPrimary)
                }
                Text(
                    text = "My Profile",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary
                )
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp)
            ) {
                Box(contentAlignment = Alignment.BottomEnd) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(126.dp)
                            .clip(CircleShape)
                            .border(
                                width = 3.dp,
                                brush = Brush.linearGradient(listOf(CrimsonPrimary, CrimsonDeep, CrimsonSoft)),
                                shape = CircleShape
                            )
                            .padding(6.dp)
                            .clickable { launchPicker() }
                    ) {
                        ChatAvatar(
                            initials = profile.avatarInitials,
                            photoUrl = profile.photoUrl,
                            size = 110.dp,
                            accent = true
                        )
                    }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(CrimsonPrimary)
                            .border(2.dp, ObsidianBg, CircleShape)
                            .clickable { launchPicker() }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PhotoCamera,
                            contentDescription = "Change profile photo",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = launchPicker,
                        enabled = !isSaving,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.height(48.dp)
                    ) {
                        Icon(Icons.Rounded.PhotoCamera, contentDescription = null, tint = CrimsonSoft, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (profile.photoUrl.isNullOrBlank()) "Add Photo" else "Change Photo", color = TextPrimary)
                    }
                    if (!profile.photoUrl.isNullOrBlank()) {
                        TextButton(
                            onClick = onRemovePhoto,
                            enabled = !isSaving,
                            modifier = Modifier.height(48.dp)
                        ) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = CrimsonSoft, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Remove", color = CrimsonSoft)
                        }
                    }
                }

                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(ObsidianSurfaceElevated)
                        .border(1.dp, ObsidianBorder, RoundedCornerShape(22.dp))
                        .padding(16.dp)
                ) {
                    if (!email.isNullOrBlank()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White.copy(alpha = 0.04f))
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Icon(Icons.Rounded.Email, contentDescription = null, tint = CrimsonSoft, modifier = Modifier.size(18.dp))
                            Column {
                                Text("Account Email (private)", style = MaterialTheme.typography.labelSmall, color = TextTertiary)
                                Text(email, style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                            }
                        }
                    }

                    OutlinedTextField(
                        value = displayName,
                        onValueChange = { if (it.length <= 50) displayName = it },
                        label = { Text("Display Name") },
                        singleLine = true,
                        colors = wyzeTextFieldColors(),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().testTag("profile_display_name_input")
                    )
                    OutlinedTextField(
                        value = username,
                        onValueChange = { input ->
                            username = input.lowercase().filter { it.isLetterOrDigit() || it == '_' }.take(24)
                        },
                        label = { Text("Username") },
                        prefix = { Text("@", color = CrimsonPrimary) },
                        supportingText = {
                            Text(
                                text = "3–24 lowercase letters, numbers, or underscores",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (ChatHelpers.isValidUsername(normalized)) SuccessGreen else TextTertiary
                            )
                        },
                        singleLine = true,
                        colors = wyzeTextFieldColors(),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().testTag("profile_username_input")
                    )
                    if (!errorMessage.isNullOrBlank()) {
                        Text(errorMessage, style = MaterialTheme.typography.bodySmall, color = CrimsonSoft)
                    }
                    Button(
                        onClick = { onSaveProfile(displayName, normalized, onDismiss) },
                        enabled = valid && hasChanges && !isSaving,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary),
                        modifier = Modifier.fillMaxWidth().height(50.dp).testTag("profile_save_btn")
                    ) {
                        if (isSaving) {
                            CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                        } else {
                            Text("Save Profile", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                // Dedicated Friends button inside Profile (controls who sees your 24h stories)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(ObsidianSurfaceElevated)
                        .border(1.dp, ObsidianBorder, RoundedCornerShape(20.dp))
                        .clickable(onClick = onOpenFriends)
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                        .testTag("profile_open_friends_btn")
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(CrimsonPrimary.copy(alpha = 0.16f))
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.People,
                            contentDescription = "Friends and story privacy",
                            tint = CrimsonSoft,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Friends & Requests",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = TextPrimary
                        )
                        Text(
                            text = if (mutualFriendsCount == 1) {
                                "1 mutual friend can view your stories"
                            } else {
                                "$mutualFriendsCount mutual friends can view your stories"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                    if (pendingFriendRequestsCount > 0) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(CrimsonPrimary)
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                                .testTag("profile_friends_pending_badge")
                        ) {
                            Text(
                                text = if (pendingFriendRequestsCount > 99) "99+" else "$pendingFriendRequestsCount",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = Color.White
                            )
                        }
                    }
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = TextTertiary
                    )
                }
            }
        }
    }
}
