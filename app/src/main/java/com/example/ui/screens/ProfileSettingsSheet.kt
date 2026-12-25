package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.ChatHelpers
import com.example.model.UserProfile
import com.example.model.VisualMode
import com.example.security.AppLockManager
import com.example.ui.components.ChatAvatar
import com.example.ui.theme.CrimsonContainer
import com.example.ui.theme.CrimsonPrimary
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

private val FIRESTORE_RULES_SNIPPET = """
rules_version = '2';
service cloud.firestore {
  match /databases/{database}/documents {
    match /users/{userId} {
      allow get, create, update: if request.auth != null && request.auth.uid == userId;
    }
    match /directory/{username} {
      allow get: if request.auth != null;
      allow create, update, delete: if request.auth != null;
    }
    match /conversations/{conversationId} {
      allow get: if request.auth != null &&
        (resource == null || request.auth.uid in resource.data.participantUids);
      allow list: if request.auth != null &&
        request.auth.uid in resource.data.participantUids;
      allow create, update: if request.auth != null;
      match /messages/{messageId} {
        allow get, list: if request.auth != null &&
          request.auth.uid in resource.data.participantUids;
        allow create: if request.auth != null &&
          request.resource.data.senderId == request.auth.uid;
        allow delete: if request.auth != null &&
          resource.data.senderId == request.auth.uid;
      }
    }
    match /presence/{userId} {
      allow get: if request.auth != null;
      allow create, update: if request.auth != null && request.auth.uid == userId;
    }
  }
}
""".trimIndent()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileSettingsSheet(
    profile: UserProfile,
    visualMode: VisualMode,
    appLockEnabled: Boolean,
    backgroundAlertsEnabled: Boolean,
    isSaving: Boolean,
    errorMessage: String?,
    onDismiss: () -> Unit,
    onSaveProfile: (displayName: String, username: String) -> Unit,
    onUploadPhoto: (Uri) -> Unit,
    onRemovePhoto: () -> Unit,
    onVisualModeChange: (VisualMode) -> Unit,
    onToggleAppLock: (Boolean) -> Unit,
    onToggleBackgroundAlerts: (Boolean) -> Unit,
    onCopiedNotice: (String) -> Unit,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var displayName by remember(profile.userId, profile.displayName) { mutableStateOf(profile.displayName) }
    var username by remember(profile.userId, profile.username) { mutableStateOf(profile.username) }
    var showRulesSnippet by remember { mutableStateOf(false) }

    val avatarPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onUploadPhoto(uri)
        }
    }

    val avatarFallbackPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            onUploadPhoto(uri)
        }
    }

    val normalized = ChatHelpers.normalizeUsername(username)
    val valid = ChatHelpers.isValidUsername(normalized) && displayName.isNotBlank()
    val hasChanges = displayName.trim() != profile.displayName || normalized != profile.username

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ObsidianSurface,
        contentColor = TextPrimary
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp)
        ) {
            // Avatar + identity + Upload / Remove Photo
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                ChatAvatar(
                    initials = ChatHelpers.initialsFor(displayName),
                    photoUrl = profile.photoUrl,
                    size = 64.dp
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = profile.displayName,
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary
                    )
                    Text(
                        text = "@${profile.username}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = CrimsonSoft
                    )
                    profile.email?.takeIf { it.isNotBlank() }?.let { email ->
                        Text(
                            text = email,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(
                    onClick = {
                        AppLockManager.suppressNextBackgroundLock = true
                        runCatching {
                            avatarPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }.onFailure {
                            runCatching {
                                avatarFallbackPicker.launch("image/*")
                            }.onFailure {
                                AppLockManager.suppressNextBackgroundLock = false
                                onCopiedNotice("Could not open photo picker on this device.")
                            }
                        }
                    },
                    enabled = !isSaving,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f).height(48.dp).testTag("upload_profile_photo_btn")
                ) {
                    Icon(Icons.Rounded.PhotoCamera, contentDescription = null, tint = CrimsonSoft, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text(if (profile.photoUrl.isNullOrBlank()) "Upload Photo" else "Change Photo", color = TextPrimary)
                }
                if (!profile.photoUrl.isNullOrBlank()) {
                    TextButton(
                        onClick = onRemovePhoto,
                        enabled = !isSaving,
                        modifier = Modifier.height(48.dp).testTag("remove_profile_photo_btn")
                    ) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = CrimsonSoft, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(4.dp))
                        Text("Remove", color = CrimsonSoft)
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(SuccessGreen.copy(alpha = 0.1f))
                    .border(1.dp, SuccessGreen.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Icon(Icons.Rounded.CloudDone, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(18.dp))
                Text(
                    text = "Cloud Firestore real-time sync active · 100% Free",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextPrimary
                )
            }

            HorizontalDivider(color = ObsidianBorder)

            Text(
                text = "Edit Profile",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = TextPrimary
            )
            OutlinedTextField(
                value = displayName,
                onValueChange = { if (it.length <= 50) displayName = it },
                label = { Text("Display Name") },
                singleLine = true,
                colors = wyzeTextFieldColors(),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().testTag("settings_display_name")
            )
            OutlinedTextField(
                value = username,
                onValueChange = { input ->
                    username = input.lowercase().filter { it.isLetterOrDigit() || it == '_' }.take(24)
                },
                label = { Text("Username") },
                prefix = { Text("@", color = CrimsonPrimary) },
                singleLine = true,
                colors = wyzeTextFieldColors(),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().testTag("settings_username")
            )
            if (!errorMessage.isNullOrBlank()) {
                Text(errorMessage, style = MaterialTheme.typography.bodySmall, color = CrimsonSoft)
            }
            Button(
                onClick = { onSaveProfile(displayName, normalized) },
                enabled = valid && hasChanges && !isSaving,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary),
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("settings_save_profile_btn")
            ) {
                if (isSaving) {
                    CircularProgressIndicator(Modifier.size(18.dp), color = TextPrimary, strokeWidth = 2.dp)
                } else {
                    Text("Save Changes")
                }
            }

            HorizontalDivider(color = ObsidianBorder)

            Text(
                text = "Visual & Performance Mode",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = TextPrimary
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                VisualMode.entries.forEach { mode ->
                    val selected = visualMode == mode
                    val icon = when (mode) {
                        VisualMode.PERFORMANCE -> Icons.Rounded.Speed
                        VisualMode.BALANCED -> Icons.Rounded.Tune
                        VisualMode.APPEARANCE -> Icons.Rounded.AutoAwesome
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (selected) CrimsonContainer.copy(alpha = 0.7f) else ObsidianBorder.copy(alpha = 0.22f))
                            .border(1.dp, if (selected) CrimsonPrimary else ObsidianBorder, RoundedCornerShape(14.dp))
                            .clickable { onVisualModeChange(mode) }
                            .padding(horizontal = 12.dp, vertical = 12.dp)
                            .testTag("visual_mode_${mode.name.lowercase()}")
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = mode.label,
                            tint = if (selected) CrimsonPrimary else TextSecondary,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = mode.label,
                                style = MaterialTheme.typography.titleSmall,
                                color = if (selected) CrimsonSoft else TextPrimary
                            )
                            Text(
                                text = mode.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                        if (selected) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = CrimsonPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = ObsidianBorder)

            Text(
                text = "Security & Notifications",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = TextPrimary
            )

            // App Lock (Fingerprint / Phone Lock)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(ObsidianBorder.copy(alpha = 0.22f))
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(14.dp))
                    .clickable { onToggleAppLock(!appLockEnabled) }
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .testTag("toggle_app_lock_row")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Fingerprint,
                    contentDescription = "Fingerprint and phone lock",
                    tint = if (appLockEnabled) CrimsonPrimary else TextSecondary,
                    modifier = Modifier.size(22.dp)
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Fingerprint & Phone Lock",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary
                    )
                    Text(
                        text = "Lock KLYRO with fingerprint or your phone PIN / pattern / password",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
                Switch(
                    checked = appLockEnabled,
                    onCheckedChange = onToggleAppLock,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = TextPrimary,
                        checkedTrackColor = CrimsonPrimary
                    ),
                    modifier = Modifier.testTag("toggle_app_lock_switch")
                )
            }

            // Background Message Alerts
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(ObsidianBorder.copy(alpha = 0.22f))
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(14.dp))
                    .clickable { onToggleBackgroundAlerts(!backgroundAlertsEnabled) }
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .testTag("toggle_bg_alerts_row")
            ) {
                Icon(
                    imageVector = Icons.Rounded.NotificationsActive,
                    contentDescription = "Background message notifications",
                    tint = if (backgroundAlertsEnabled) CrimsonPrimary else TextSecondary,
                    modifier = Modifier.size(22.dp)
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Background Message Alerts",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary
                    )
                    Text(
                        text = "Keep running in background and show notifications for new messages",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
                Switch(
                    checked = backgroundAlertsEnabled,
                    onCheckedChange = onToggleBackgroundAlerts,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = TextPrimary,
                        checkedTrackColor = CrimsonPrimary
                    ),
                    modifier = Modifier.testTag("toggle_bg_alerts_switch")
                )
            }

            HorizontalDivider(color = ObsidianBorder)

            // Copyable Firestore Security Rules Reference
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(ObsidianBg.copy(alpha = 0.65f))
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(14.dp))
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showRulesSnippet = !showRulesSnippet }
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                        .testTag("toggle_firestore_rules_btn")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Rounded.Security, contentDescription = null, tint = CrimsonSoft, modifier = Modifier.size(18.dp))
                        Text(
                            text = "Firestore Security Rules Reference",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary
                        )
                    }
                    Icon(
                        imageVector = if (showRulesSnippet) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (showRulesSnippet) "Collapse rules" else "Expand rules",
                        tint = TextSecondary
                    )
                }
                AnimatedVisibility(visible = showRulesSnippet) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp)
                    ) {
                        Text(
                            text = "Your app uses strict authenticated participant rules. If you manage your own Firebase project, paste these rules in Firebase Console → Firestore Database → Rules.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                        Text(
                            text = FIRESTORE_RULES_SNIPPET,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                lineHeight = 15.sp
                            ),
                            color = TextPrimary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(ObsidianBg)
                                .border(1.dp, ObsidianBorder, RoundedCornerShape(10.dp))
                                .padding(10.dp)
                        )
                        OutlinedButton(
                            onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newPlainText("Firestore Rules", FIRESTORE_RULES_SNIPPET))
                                onCopiedNotice("Firestore rules copied to clipboard.")
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("copy_rules_btn")
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, tint = CrimsonSoft, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(8.dp))
                            Text("Copy Rules Snippet", color = TextPrimary)
                        }
                    }
                }
            }

            Spacer(Modifier.height(4.dp))

            OutlinedButton(
                onClick = onSignOut,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("sign_out_btn")
            ) {
                Icon(Icons.Rounded.Logout, contentDescription = null, tint = CrimsonSoft, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(8.dp))
                Text("Log Out", color = CrimsonSoft)
            }
        }
    }
}
