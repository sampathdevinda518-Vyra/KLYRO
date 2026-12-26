package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.model.ChatHelpers
import com.example.model.UserProfile
import com.example.model.VisualMode
import com.example.security.AppLockManager
import com.example.ui.components.ChatAvatar
import com.example.update.AppUpdateManager
import com.example.update.AppUpdateState
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.launch
import com.example.ui.theme.CrimsonContainer
import com.example.ui.theme.CrimsonDeep
import com.example.ui.theme.CrimsonPrimary
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurfaceElevated
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary

private val ABOUT_RULES_SNIPPET = """
rules_version = '2';
service cloud.firestore {
  match /databases/{database}/documents {
    match /users/{userId} {
      allow get, create, update: if request.auth != null && request.auth.uid == userId;
    }
    match /stories/{storyId} {
      allow read: if request.auth != null;
      allow create, update, delete: if request.auth != null;
    }
    match /conversations/{conversationId} {
      allow get, list: if request.auth != null &&
        request.auth.uid in resource.data.participantUids;
      allow create, update: if request.auth != null;
    }
  }
}
""".trimIndent()

@Composable
fun SettingsTabScreen(
    profile: UserProfile,
    visualMode: VisualMode,
    appLockEnabled: Boolean,
    backgroundAlertsEnabled: Boolean,
    messageSoundEnabled: Boolean,
    callRingtoneEnabled: Boolean,
    pendingFriendRequestsCount: Int = 0,
    isSaving: Boolean,
    errorMessage: String?,
    onSaveProfile: (displayName: String, username: String) -> Unit,
    onUploadPhoto: (Uri) -> Unit,
    onRemovePhoto: () -> Unit,
    onOpenProfileScreen: () -> Unit,
    onVisualModeChange: (VisualMode) -> Unit,
    onToggleAppLock: (Boolean) -> Unit,
    onToggleBackgroundAlerts: (Boolean) -> Unit,
    onToggleMessageSound: (Boolean) -> Unit,
    onToggleCallRingtone: (Boolean) -> Unit,
    onPreviewMessageTone: () -> Unit,
    onPreviewCallRingtone: () -> Unit,
    onCopiedNotice: (String) -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showEditProfile by remember { mutableStateOf(false) }
    var showSoundSettings by remember { mutableStateOf(true) }
    var showVisualModes by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var showUpdates by remember { mutableStateOf(false) }
    var updateState by remember { mutableStateOf<AppUpdateState>(AppUpdateState.Idle) }
    val currentAppVersion = remember { AppUpdateManager.currentVersionName() }
    var displayName by remember(profile.userId, profile.displayName) { mutableStateOf(profile.displayName) }
    var username by remember(profile.userId, profile.username) { mutableStateOf(profile.username) }

    val avatarPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri -> if (uri != null) onUploadPhoto(uri) }

    val avatarFallbackPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri -> if (uri != null) onUploadPhoto(uri) }

    val normalized = ChatHelpers.normalizeUsername(username)
    val valid = ChatHelpers.isValidUsername(normalized) && displayName.isNotBlank()
    val hasChanges = displayName.trim() != profile.displayName || normalized != profile.username
    val userEmail = remember(profile.email) {
        profile.email?.takeIf { it.isNotBlank() } ?: Firebase.auth.currentUser?.email
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 18.dp)
    ) {
        // Large glowing crimson-ring avatar matching the neon red concept
        Box(contentAlignment = Alignment.BottomEnd) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(116.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            listOf(CrimsonPrimary.copy(alpha = 0.38f), Color.Transparent)
                        )
                    )
                    .border(
                        width = 3.dp,
                        brush = Brush.linearGradient(listOf(CrimsonPrimary, CrimsonDeep, CrimsonSoft)),
                        shape = CircleShape
                    )
                    .padding(6.dp)
                    .clickable { showEditProfile = !showEditProfile }
            ) {
                ChatAvatar(
                    initials = profile.avatarInitials,
                    photoUrl = profile.photoUrl,
                    size = 98.dp,
                    accent = true
                )
            }
            Box(
                modifier = Modifier
                    .padding(end = 6.dp, bottom = 6.dp)
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(SuccessGreen)
                    .border(3.dp, ObsidianBg, CircleShape)
            )
        }

        Spacer(Modifier.height(14.dp))

        Text(
            text = profile.displayName,
            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
            color = TextPrimary
        )
        Text(
            text = "@${profile.username}",
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary
        )
        if (!userEmail.isNullOrBlank()) {
            Spacer(Modifier.height(4.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Email,
                    contentDescription = null,
                    tint = CrimsonSoft,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = userEmail,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
        }

        Spacer(Modifier.height(22.dp))

        // Rounded dark menu card matching the mockup
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(ObsidianSurfaceElevated.copy(alpha = 0.88f))
                .border(1.dp, ObsidianBorder.copy(alpha = 0.8f), RoundedCornerShape(24.dp))
        ) {
            // 1. My Profile (opens dedicated Profile screen)
            SettingsMenuRow(
                icon = Icons.Rounded.Person,
                title = "My Profile",
                subtitle = if (pendingFriendRequestsCount > 0) {
                    "Profile, friends ($pendingFriendRequestsCount new request${if (pendingFriendRequestsCount == 1) "" else "s"})"
                } else {
                    "Edit name, photo & manage story friends"
                },
                trailing = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (pendingFriendRequestsCount > 0) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(CrimsonPrimary)
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = if (pendingFriendRequestsCount > 99) "99+" else "$pendingFriendRequestsCount",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = Color.White
                                )
                            }
                        }
                        Icon(
                            imageVector = Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = TextSecondary
                        )
                    }
                },
                onClick = onOpenProfileScreen,
                testTag = "settings_my_profile_row"
            )
            AnimatedVisibility(visible = showEditProfile) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 16.dp)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                AppLockManager.suppressNextBackgroundLock = true
                                runCatching {
                                    avatarPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                }.onFailure {
                                    runCatching { avatarFallbackPicker.launch("image/*") }
                                        .onFailure {
                                            AppLockManager.suppressNextBackgroundLock = false
                                            onCopiedNotice("Could not open photo picker.")
                                        }
                                }
                            },
                            enabled = !isSaving,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f).height(48.dp)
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
                }
            }

            HorizontalDivider(color = ObsidianBorder.copy(alpha = 0.55f), modifier = Modifier.padding(horizontal = 16.dp))

            // 2. Notifications (only alerts on incoming messages — never ongoing)
            SettingsMenuRow(
                icon = Icons.Rounded.Notifications,
                title = "Notifications",
                subtitle = if (backgroundAlertsEnabled) "New message alerts only" else "Alerts muted",
                trailing = {
                    Switch(
                        checked = backgroundAlertsEnabled,
                        onCheckedChange = onToggleBackgroundAlerts,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = TextPrimary,
                            checkedTrackColor = CrimsonPrimary
                        ),
                        modifier = Modifier.testTag("toggle_bg_alerts_switch")
                    )
                },
                onClick = { onToggleBackgroundAlerts(!backgroundAlertsEnabled) },
                testTag = "toggle_bg_alerts_row"
            )

            HorizontalDivider(color = ObsidianBorder.copy(alpha = 0.55f), modifier = Modifier.padding(horizontal = 16.dp))

            // 2b. Sound Settings (Unique synthesized KLYRO message tone & call ringtone)
            SettingsMenuRow(
                icon = Icons.Rounded.MusicNote,
                title = "Sounds & Ringtones",
                subtitle = "Preview & toggle unique KLYRO tones",
                trailing = {
                    Icon(
                        imageVector = if (showSoundSettings) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = TextSecondary
                    )
                },
                onClick = { showSoundSettings = !showSoundSettings },
                testTag = "settings_sounds_row"
            )
            AnimatedVisibility(visible = showSoundSettings) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 14.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Message Tone", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            Text("Original 3-note chime", style = MaterialTheme.typography.labelSmall, color = TextTertiary)
                        }
                        OutlinedButton(
                            onClick = onPreviewMessageTone,
                            shape = RoundedCornerShape(99.dp),
                            modifier = Modifier.height(48.dp).testTag("preview_message_tone_btn")
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = CrimsonSoft, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(2.dp))
                            Text("Play", color = TextPrimary)
                        }
                        Switch(
                            checked = messageSoundEnabled,
                            onCheckedChange = onToggleMessageSound,
                            colors = SwitchDefaults.colors(checkedThumbColor = TextPrimary, checkedTrackColor = CrimsonPrimary),
                            modifier = Modifier.testTag("toggle_message_sound_switch")
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Call Ringtone", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            Text("Original looping arpeggio", style = MaterialTheme.typography.labelSmall, color = TextTertiary)
                        }
                        OutlinedButton(
                            onClick = onPreviewCallRingtone,
                            shape = RoundedCornerShape(99.dp),
                            modifier = Modifier.height(48.dp).testTag("preview_call_ringtone_btn")
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = CrimsonSoft, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(2.dp))
                            Text("Play", color = TextPrimary)
                        }
                        Switch(
                            checked = callRingtoneEnabled,
                            onCheckedChange = onToggleCallRingtone,
                            colors = SwitchDefaults.colors(checkedThumbColor = TextPrimary, checkedTrackColor = CrimsonPrimary),
                            modifier = Modifier.testTag("toggle_call_ringtone_switch")
                        )
                    }
                }
            }

            HorizontalDivider(color = ObsidianBorder.copy(alpha = 0.55f), modifier = Modifier.padding(horizontal = 16.dp))

            // 3. Privacy & Security (App Lock)
            SettingsMenuRow(
                icon = Icons.Rounded.Security,
                title = "Privacy & Security",
                subtitle = if (appLockEnabled) "Fingerprint / phone lock ON" else "App lock off",
                trailing = {
                    Switch(
                        checked = appLockEnabled,
                        onCheckedChange = onToggleAppLock,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = TextPrimary,
                            checkedTrackColor = CrimsonPrimary
                        ),
                        modifier = Modifier.testTag("toggle_app_lock_switch")
                    )
                },
                onClick = { onToggleAppLock(!appLockEnabled) },
                testTag = "toggle_app_lock_row"
            )

            HorizontalDivider(color = ObsidianBorder.copy(alpha = 0.55f), modifier = Modifier.padding(horizontal = 16.dp))

            // 4. Visual Mode
            SettingsMenuRow(
                icon = Icons.Rounded.AutoAwesome,
                title = "Appearance & Speed",
                subtitle = visualMode.label,
                trailing = {
                    Icon(
                        imageVector = if (showVisualModes) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = TextSecondary
                    )
                },
                onClick = { showVisualModes = !showVisualModes },
                testTag = "settings_visual_mode_row"
            )
            AnimatedVisibility(visible = showVisualModes) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp)
                ) {
                    VisualMode.entries.forEach { mode ->
                        val selected = visualMode == mode
                        val modeIcon = when (mode) {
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
                                .background(if (selected) CrimsonContainer.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.03f))
                                .border(1.dp, if (selected) CrimsonPrimary else ObsidianBorder, RoundedCornerShape(14.dp))
                                .clickable { onVisualModeChange(mode) }
                                .padding(horizontal = 12.dp, vertical = 12.dp)
                                .testTag("visual_mode_${mode.name.lowercase()}")
                        ) {
                            Icon(modeIcon, contentDescription = null, tint = if (selected) CrimsonPrimary else TextSecondary, modifier = Modifier.size(20.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(mode.label, style = MaterialTheme.typography.titleSmall, color = if (selected) CrimsonSoft else TextPrimary)
                                Text(mode.description, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                            }
                            if (selected) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = CrimsonPrimary, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = ObsidianBorder.copy(alpha = 0.55f), modifier = Modifier.padding(horizontal = 16.dp))

            // 5. About KLYRO
            SettingsMenuRow(
                icon = Icons.Rounded.Info,
                title = "About KLYRO",
                subtitle = "Zero ads · Real-time cloud sync",
                trailing = {
                    Icon(
                        imageVector = if (showAbout) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = TextSecondary
                    )
                },
                onClick = { showAbout = !showAbout },
                testTag = "settings_about_row"
            )
            AnimatedVisibility(visible = showAbout) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 16.dp)
                ) {
                    if (showAbout) {
                        KlyroAboutVideoCard(
                            modifier = Modifier
                                .fillMaxWidth(0.92f)
                                .aspectRatio(1280f / 546f)
                        )
                    }
                    Text(
                        text = "KLYRO is synced across Android & Windows via Cloud Firestore. Messages, photos, videos, voice notes, and 24-hour mutual-friend stories are free with zero ads.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Text(
                        text = ABOUT_RULES_SNIPPET,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.5.sp,
                            lineHeight = 14.sp
                        ),
                        color = TextTertiary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(ObsidianBg)
                            .border(1.dp, ObsidianBorder, RoundedCornerShape(12.dp))
                            .padding(10.dp)
                    )
                    OutlinedButton(
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("Firestore Rules", ABOUT_RULES_SNIPPET))
                            onCopiedNotice("Firestore rules copied.")
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, tint = CrimsonSoft, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Copy Rules Snippet", color = TextPrimary)
                    }
                }
            }

            HorizontalDivider(color = ObsidianBorder.copy(alpha = 0.55f), modifier = Modifier.padding(horizontal = 16.dp))

            // 6. App Updates (In-app APK download & install from GitHub Releases)
            val updateSubtitle = when (val st = updateState) {
                is AppUpdateState.Idle -> "Version $currentAppVersion · Tap to check"
                is AppUpdateState.Checking -> "Checking for updates..."
                is AppUpdateState.UpToDate -> "Up to date (v${st.currentVersion})"
                is AppUpdateState.UpdateAvailable -> "v${st.latestVersion} available!"
                is AppUpdateState.Downloading -> "Downloading v${st.latestVersion} (${st.progressPercent}%)"
                is AppUpdateState.ReadyToInstall -> "v${st.latestVersion} downloaded · Ready to install"
                is AppUpdateState.NotConfigured -> "v$currentAppVersion · Connect GitHub repo"
                is AppUpdateState.Error -> st.message
            }
            SettingsMenuRow(
                icon = Icons.Rounded.SystemUpdate,
                title = "App Updates",
                subtitle = updateSubtitle,
                trailing = {
                    if (updateState is AppUpdateState.Checking || updateState is AppUpdateState.Downloading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = CrimsonPrimary,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = if (showUpdates) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = if (
                                updateState is AppUpdateState.UpdateAvailable ||
                                updateState is AppUpdateState.ReadyToInstall
                            ) SuccessGreen else TextSecondary
                        )
                    }
                },
                onClick = {
                    if (!showUpdates) {
                        showUpdates = true
                        if (updateState is AppUpdateState.Idle || updateState is AppUpdateState.Error) {
                            updateState = AppUpdateState.Checking
                            scope.launch {
                                updateState = AppUpdateManager.checkForUpdates(context)
                            }
                        }
                    } else {
                        showUpdates = false
                    }
                },
                testTag = "settings_updates_row"
            )
            AnimatedVisibility(visible = showUpdates) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 16.dp)
                ) {
                    when (val st = updateState) {
                        is AppUpdateState.UpdateAvailable -> {
                            Text(
                                text = "New version v${st.latestVersion} is ready (current: v${st.currentVersion}).",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = SuccessGreen
                            )
                            Text(
                                text = st.releaseNotes,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                            Button(
                                onClick = {
                                    updateState = AppUpdateState.Downloading(
                                        latestVersion = st.latestVersion,
                                        progressPercent = 0,
                                        downloadedMb = "0.0 MB",
                                        totalMb = "…"
                                    )
                                    scope.launch {
                                        val res = AppUpdateManager.downloadApk(
                                            context = context,
                                            downloadUrl = st.downloadUrl,
                                            latestVersion = st.latestVersion
                                        ) { pct, dlMb, totMb ->
                                            updateState = AppUpdateState.Downloading(
                                                latestVersion = st.latestVersion,
                                                progressPercent = pct,
                                                downloadedMb = dlMb,
                                                totalMb = totMb
                                            )
                                        }
                                        res.onSuccess { file ->
                                            AppLockManager.suppressNextBackgroundLock = true
                                            val launched = AppUpdateManager.installApk(context, file.absolutePath)
                                            updateState = AppUpdateState.ReadyToInstall(
                                                latestVersion = st.latestVersion,
                                                apkPath = file.absolutePath,
                                                needsInstallPermission = !launched
                                            )
                                            if (!launched) {
                                                onCopiedNotice("Allow 'Install unknown apps' for KLYRO, then tap Install Update.")
                                            }
                                        }.onFailure { err ->
                                            updateState = AppUpdateState.Error(
                                                err.localizedMessage ?: "Failed to download update inside app."
                                            )
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("android_update_install_btn")
                            ) {
                                Icon(Icons.Rounded.SystemUpdate, contentDescription = null, tint = Color.Black, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "Download & Install (v${st.latestVersion})",
                                    color = Color.Black,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        is AppUpdateState.Downloading -> {
                            Text(
                                text = "Downloading KLYRO v${st.latestVersion} inside app…",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = TextPrimary
                            )
                            LinearProgressIndicator(
                                progress = { (st.progressPercent / 100f).coerceIn(0f, 1f) },
                                color = SuccessGreen,
                                trackColor = ObsidianBorder,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(99.dp))
                            )
                            Text(
                                text = "${st.progressPercent}% · ${st.downloadedMb} / ${st.totalMb}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }

                        is AppUpdateState.ReadyToInstall -> {
                            Text(
                                text = if (st.needsInstallPermission) {
                                    "Allow 'Install unknown apps' for KLYRO in Settings, then tap Install Update below."
                                } else {
                                    "KLYRO v${st.latestVersion} downloaded and ready to install!"
                                },
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                color = SuccessGreen
                            )
                            Button(
                                onClick = {
                                    AppLockManager.suppressNextBackgroundLock = true
                                    val launched = AppUpdateManager.installApk(context, st.apkPath)
                                    updateState = st.copy(needsInstallPermission = !launched)
                                    if (!launched) {
                                        onCopiedNotice("Please allow KLYRO to install updates from this app.")
                                    }
                                },
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("android_update_install_ready_btn")
                            ) {
                                Icon(Icons.Rounded.SystemUpdate, contentDescription = null, tint = Color.Black, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "Install Update (v${st.latestVersion})",
                                    color = Color.Black,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        is AppUpdateState.NotConfigured -> {
                            Text(
                                text = "Free auto-updates use GitHub Releases. Connect your GitHub repo in AppUpdateManager.kt.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }

                        is AppUpdateState.UpToDate -> {
                            Text(
                                text = "You are running the latest Android version of KLYRO (v${st.currentVersion}).",
                                style = MaterialTheme.typography.bodySmall,
                                color = SuccessGreen
                            )
                        }

                        is AppUpdateState.Error -> {
                            Text(
                                text = st.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = CrimsonSoft
                            )
                        }

                        else -> Unit
                    }

                    OutlinedButton(
                        onClick = {
                            if (updateState !is AppUpdateState.Checking && updateState !is AppUpdateState.Downloading) {
                                updateState = AppUpdateState.Checking
                                scope.launch {
                                    updateState = AppUpdateManager.checkForUpdates(context)
                                }
                            }
                        },
                        enabled = updateState !is AppUpdateState.Checking && updateState !is AppUpdateState.Downloading,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("android_check_updates_btn")
                    ) {
                        if (updateState is AppUpdateState.Checking) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                color = CrimsonSoft,
                                strokeWidth = 2.dp
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Checking...", color = TextPrimary)
                        } else {
                            Icon(Icons.Rounded.SystemUpdate, contentDescription = null, tint = CrimsonSoft, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Check for Updates", color = TextPrimary)
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(22.dp))

        // Outlined Log Out button matching mockup Screen 3
        OutlinedButton(
            onClick = onSignOut,
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .border(1.dp, CrimsonPrimary.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
                .testTag("sign_out_btn")
        ) {
            Icon(Icons.Rounded.Logout, contentDescription = null, tint = CrimsonPrimary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text(
                text = "Log Out",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = CrimsonSoft
            )
        }

        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun SettingsMenuRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    trailing: @Composable () -> Unit,
    onClick: () -> Unit,
    testTag: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 14.dp)
            .testTag(testTag)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(CrimsonContainer.copy(alpha = 0.45f))
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = CrimsonPrimary,
                modifier = Modifier.size(20.dp)
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                color = TextPrimary
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = TextTertiary
            )
        }
        trailing()
    }
}

@Composable
private fun KlyroAboutVideoCard(
    modifier: Modifier = Modifier
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var videoViewRef by remember { mutableStateOf<VideoView?>(null) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    videoViewRef?.let { vv ->
                        if (!vv.isPlaying) {
                            runCatching { vv.start() }
                        }
                    }
                }
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    runCatching { videoViewRef?.pause() }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            runCatching { videoViewRef?.stopPlayback() }
            videoViewRef = null
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color.Black)
            .border(1.dp, ObsidianBorder.copy(alpha = 0.85f), RoundedCornerShape(16.dp))
            .testTag("about_video_player")
    ) {
        AndroidView(
            factory = { ctx ->
                VideoView(ctx).apply {
                    isEnabled = false
                    isClickable = false
                    isFocusable = false
                    isFocusableInTouchMode = false
                    setMediaController(null)
                    setOnTouchListener { _, _ -> true }
                    val uri = Uri.parse("android.resource://${ctx.packageName}/${R.raw.klyro_about_video}")
                    setVideoURI(uri)
                    setOnPreparedListener { mp: MediaPlayer ->
                        mp.isLooping = true
                        start()
                    }
                    setOnCompletionListener { mp ->
                        mp.isLooping = true
                        runCatching { start() }
                    }
                    setOnErrorListener { _, _, _ -> true }
                    videoViewRef = this
                }
            },
            onRelease = { vv ->
                runCatching { vv.stopPlayback() }
                if (videoViewRef === vv) videoViewRef = null
            },
            modifier = Modifier.fillMaxSize()
        )
    }
}

