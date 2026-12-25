package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.ChatHelpers
import com.example.ui.components.ChatAvatar
import com.example.ui.components.LocalVisualMode
import com.example.ui.components.wyzeGlassCard
import com.example.ui.theme.CrimsonPrimary
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun OnboardingScreen(
    uid: String,
    initialDisplayName: String?,
    email: String?,
    isSaving: Boolean,
    errorMessage: String?,
    onSave: (username: String, displayName: String) -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    val visualMode = LocalVisualMode.current
    var displayName by remember(uid) {
        mutableStateOf(initialDisplayName?.takeIf { it.isNotBlank() } ?: email?.substringBefore("@") ?: "")
    }
    var username by remember(uid) {
        mutableStateOf(ChatHelpers.suggestUsername(initialDisplayName, email, uid))
    }
    val normalized = ChatHelpers.normalizeUsername(username)
    val validUsername = ChatHelpers.isValidUsername(normalized)

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .imePadding()
            .padding(24.dp)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 420.dp)
                .wyzeGlassCard(visualMode, RoundedCornerShape(26.dp))
                .padding(24.dp)
        ) {
            ChatAvatar(initials = ChatHelpers.initialsFor(displayName), size = 64.dp)
            Text(
                text = "Set up your profile",
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                color = TextPrimary
            )
            Text(
                text = "Choose a unique @username so friends can find and message you.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )

            OutlinedTextField(
                value = displayName,
                onValueChange = { if (it.length <= 50) displayName = it },
                label = { Text("Display Name") },
                singleLine = true,
                colors = wyzeTextFieldColors(),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().testTag("onboarding_display_name")
            )

            OutlinedTextField(
                value = username,
                onValueChange = { input ->
                    username = input.lowercase().filter { it.isLetterOrDigit() || it == '_' }.take(24)
                },
                label = { Text("Unique username") },
                prefix = { Text("@", color = CrimsonPrimary) },
                supportingText = {
                    Text(
                        text = if (validUsername) "Looks good: @$normalized" else "3–24 lowercase letters, digits, or _",
                        color = if (validUsername) TextSecondary else CrimsonSoft
                    )
                },
                singleLine = true,
                colors = wyzeTextFieldColors(),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().testTag("onboarding_username")
            )

            if (!errorMessage.isNullOrBlank()) {
                Text(
                    text = errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = CrimsonSoft
                )
            }

            Button(
                onClick = { onSave(normalized, displayName) },
                enabled = !isSaving && validUsername && displayName.isNotBlank(),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary),
                modifier = Modifier.fillMaxWidth().height(52.dp).testTag("onboarding_save_btn")
            ) {
                if (isSaving) {
                    CircularProgressIndicator(Modifier.size(20.dp), color = TextPrimary, strokeWidth = 2.dp)
                } else {
                    Text("Start Messaging")
                }
            }

            TextButton(onClick = onSignOut) {
                Text("Use a different account", color = TextSecondary)
            }
        }
    }
}

@Composable
fun wyzeTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = CrimsonPrimary,
    unfocusedBorderColor = ObsidianBorder,
    focusedLabelColor = CrimsonSoft,
    unfocusedLabelColor = TextSecondary,
    focusedTextColor = TextPrimary,
    unfocusedTextColor = TextPrimary,
    cursorColor = CrimsonPrimary
)
