package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Circle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.model.ChatHelpers
import com.example.model.UserPresence
import com.example.model.ViewedUserProfile
import com.example.ui.theme.CrimsonContainer
import com.example.ui.theme.CrimsonPrimary
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary
import java.text.SimpleDateFormat
import java.util.Locale

import androidx.compose.foundation.BorderStroke

enum class ProfileFriendState {
    NONE,
    OUTGOING_PENDING,
    INCOMING_PENDING,
    ACCEPTED
}

@Composable
fun UserProfileDialog(
    profile: ViewedUserProfile,
    presence: UserPresence?,
    nowMs: Long,
    isSelf: Boolean,
    selfEmail: String? = null,
    friendState: ProfileFriendState = ProfileFriendState.ACCEPTED,
    onAddFriend: (() -> Unit)? = null,
    onConfirmFriend: (() -> Unit)? = null,
    onMessageClick: (() -> Unit)? = null,
    onPhotoClick: ((String) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val isOnline = ChatHelpers.isEffectivelyOnline(presence, nowMs)
    val presenceLabel = if (presence != null) {
        ChatHelpers.formatPresenceLabel(presence, nowMs)
    } else {
        "Offline"
    }
    val memberSince = profile.createdAt?.let {
        SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(it.toDate())
    }
    val copyUsername: () -> Unit = {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Username", "@${profile.username}"))
        Toast.makeText(context, "Copied @${profile.username}", Toast.LENGTH_SHORT).show()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = true)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .clip(RoundedCornerShape(26.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF231012), ObsidianSurface)
                    )
                )
                .border(1.dp, ObsidianBorder, RoundedCornerShape(26.dp))
                .padding(20.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = if (isSelf) "Your Profile" else "Profile",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = TextPrimary
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("profile_dialog_close_btn")
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close profile", tint = TextSecondary)
                }
            }

            Spacer(Modifier.height(8.dp))

            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(enabled = !profile.photoUrl.isNullOrBlank() && onPhotoClick != null) {
                        profile.photoUrl?.let { url -> onPhotoClick?.invoke(url) }
                    }
            ) {
                ChatAvatar(
                    initials = profile.initials,
                    photoUrl = profile.photoUrl,
                    size = 96.dp,
                    accent = true,
                    showOnlineDot = !isSelf,
                    isOnline = isOnline
                )
            }

            Spacer(Modifier.height(14.dp))

            Text(
                text = profile.displayName,
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                color = TextPrimary
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(onClick = copyUsername)
                    .padding(horizontal = 10.dp, vertical = 4.dp)
                    .testTag("profile_dialog_copy_username")
            ) {
                Text(
                    text = "@${profile.username}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = CrimsonSoft
                )
                Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = "Copy username",
                    tint = CrimsonSoft.copy(alpha = 0.85f),
                    modifier = Modifier.size(14.dp)
                )
            }

            Spacer(Modifier.height(10.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        if (isOnline) SuccessGreen.copy(alpha = 0.14f)
                        else Color.White.copy(alpha = 0.06f)
                    )
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Circle,
                    contentDescription = null,
                    tint = if (isOnline) SuccessGreen else TextTertiary,
                    modifier = Modifier.size(9.dp)
                )
                Text(
                    text = if (isSelf) "Active now" else presenceLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isOnline || isSelf) SuccessGreen else TextSecondary
                )
            }

            Spacer(Modifier.height(18.dp))

            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.Black.copy(alpha = 0.28f))
                    .border(1.dp, ObsidianBorder.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                    .padding(14.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = copyUsername)
                        .padding(vertical = 2.dp)
                ) {
                    Icon(Icons.Rounded.AlternateEmail, contentDescription = null, tint = CrimsonSoft, modifier = Modifier.size(18.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Username (tap to copy)", style = MaterialTheme.typography.labelSmall, color = TextTertiary)
                        Text("@${profile.username}", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                    }
                    Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy username", tint = TextTertiary, modifier = Modifier.size(16.dp))
                }
                if (isSelf && !selfEmail.isNullOrBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Rounded.Email, contentDescription = null, tint = CrimsonSoft, modifier = Modifier.size(18.dp))
                        Column {
                            Text("Email", style = MaterialTheme.typography.labelSmall, color = TextTertiary)
                            Text(selfEmail, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                        }
                    }
                }
                if (memberSince != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Rounded.CalendarMonth, contentDescription = null, tint = CrimsonSoft, modifier = Modifier.size(18.dp))
                        Column {
                            Text("Joined KLYRO", style = MaterialTheme.typography.labelSmall, color = TextTertiary)
                            Text(memberSince, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                        }
                    }
                }
            }

            if (!isSelf) {
                when (friendState) {
                    ProfileFriendState.NONE -> if (onAddFriend != null) {
                        Spacer(Modifier.height(14.dp))
                        OutlinedButton(
                            onClick = onAddFriend,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, CrimsonPrimary.copy(alpha = 0.7f)),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = CrimsonSoft
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("profile_dialog_add_friend_btn")
                        ) {
                            Icon(Icons.Rounded.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Add Friend", fontWeight = FontWeight.SemiBold)
                        }
                    }

                    ProfileFriendState.OUTGOING_PENDING -> {
                        Spacer(Modifier.height(14.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.White.copy(alpha = 0.06f))
                                .border(1.dp, ObsidianBorder, RoundedCornerShape(14.dp))
                                .testTag("profile_dialog_request_sent_badge")
                        ) {
                            Icon(Icons.Rounded.Schedule, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Request Sent", color = TextSecondary, style = MaterialTheme.typography.labelLarge)
                        }
                    }

                    ProfileFriendState.INCOMING_PENDING -> if (onConfirmFriend != null) {
                        Spacer(Modifier.height(14.dp))
                        Button(
                            onClick = onConfirmFriend,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("profile_dialog_confirm_friend_btn")
                        ) {
                            Icon(Icons.Rounded.PersonAdd, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Confirm Friend", color = Color.White, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    ProfileFriendState.ACCEPTED -> Unit
                }
            }

            if (!isSelf && onMessageClick != null) {
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = {
                        onDismiss()
                        onMessageClick()
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("profile_dialog_message_btn")
                ) {
                    Icon(Icons.Rounded.ChatBubble, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Send Message", fontWeight = FontWeight.SemiBold)
                }
            } else if (isSelf) {
                Spacer(Modifier.height(14.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(CrimsonContainer.copy(alpha = 0.35f))
                        .padding(10.dp)
                ) {
                    Text(
                        text = "Tip: Update your name, username, or photo anytime in Settings.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }
        }
    }
}
