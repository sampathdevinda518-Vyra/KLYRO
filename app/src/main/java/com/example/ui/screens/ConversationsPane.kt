package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MarkChatUnread
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PersonSearch
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.ChatHelpers
import com.example.model.Conversation
import com.example.model.DirectoryEntry
import com.example.model.Friendship
import com.example.model.GroupChat
import com.example.model.MessageType
import com.example.model.UiState
import com.example.model.UserPresence
import com.example.model.UserProfile
import com.example.model.ViewedUserProfile
import com.example.ui.components.ChatAvatar
import com.example.ui.components.LocalVisualMode
import com.example.ui.components.wyzeGlassCard
import com.example.ui.state.LookupState
import com.example.ui.theme.CrimsonContainer
import com.example.ui.theme.CrimsonPrimary
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurfaceElevated
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary

private enum class ChatFilterTab { ALL, UNREAD, GROUPS }

@Composable
fun ConversationsPane(
    profile: UserProfile,
    conversationsState: UiState<List<Conversation>>,
    groupsState: UiState<List<GroupChat>>,
    friendships: List<Friendship>,
    peerPresenceMap: Map<String, UserPresence>,
    nowMs: Long,
    activeConversationId: String?,
    activeGroupId: String?,
    showGroupsSelected: Boolean,
    onShowGroupsSelectedChange: (Boolean) -> Unit,
    lookupQuery: String,
    lookupState: LookupState,
    onLookupQueryChange: (String) -> Unit,
    onLookupSubmit: () -> Unit,
    onStartChatWith: (DirectoryEntry) -> Unit,
    onOpenConversation: (String) -> Unit,
    onOpenGroup: (String) -> Unit,
    onLookupUsername: suspend (String) -> Result<DirectoryEntry?>,
    onCreateGroup: (name: String, photoUrl: String?, members: List<DirectoryEntry>, onDone: (String) -> Unit) -> Unit,
    onOpenMyProfile: () -> Unit,
    onViewProfile: (ViewedUserProfile) -> Unit,
    modifier: Modifier = Modifier
) {
    val visualMode = LocalVisualMode.current
    var showSearch by remember { mutableStateOf(false) }
    var showUnreadOnly by remember { mutableStateOf(false) }
    val activeFilter = when {
        showGroupsSelected -> ChatFilterTab.GROUPS
        showUnreadOnly -> ChatFilterTab.UNREAD
        else -> ChatFilterTab.ALL
    }
    val searchFocusRequester = remember { FocusRequester() }

    LaunchedEffect(showSearch) {
        if (showSearch) {
            runCatching { searchFocusRequester.requestFocus() }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            // Header: user profile avatar + display name on the left, Search icon only on the right corner
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp, vertical = 4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(11.dp),
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(onClick = onOpenMyProfile)
                        .padding(vertical = 2.dp, horizontal = 2.dp)
                        .testTag("open_profile_settings_btn")
                ) {
                    ChatAvatar(
                        initials = profile.avatarInitials,
                        photoUrl = profile.photoUrl,
                        size = 44.dp,
                        accent = true,
                        showOnlineDot = true,
                        isOnline = true
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = profile.displayName.ifBlank { "@${profile.username}" },
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "@${profile.username}",
                            style = MaterialTheme.typography.bodySmall,
                            color = CrimsonSoft,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(
                    onClick = { showSearch = !showSearch },
                    modifier = Modifier.size(48.dp).testTag("toggle_search_btn")
                ) {
                    Icon(
                        imageVector = if (showSearch) Icons.Rounded.Close else Icons.Rounded.Search,
                        contentDescription = if (showSearch) "Close search" else "Find @username",
                        tint = if (showSearch) CrimsonPrimary else TextPrimary,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            // Expandable exact @username search bar
            AnimatedVisibility(visible = showSearch || lookupQuery.isNotEmpty() || lookupState !is LookupState.Idle) {
                Column(modifier = Modifier.padding(top = 8.dp)) {
                    OutlinedTextField(
                        value = lookupQuery,
                        onValueChange = { onLookupQueryChange(it.filter { ch -> ch != ' ' && ch != '\n' }.take(25)) },
                        placeholder = { Text("Search exact @username…", color = TextTertiary) },
                        leadingIcon = {
                            Icon(Icons.Rounded.Search, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(20.dp))
                        },
                        trailingIcon = {
                            if (lookupQuery.isNotEmpty()) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(onClick = { onLookupQueryChange("") }) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Clear search", tint = TextSecondary, modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(
                                        onClick = onLookupSubmit,
                                        modifier = Modifier.testTag("username_search_btn")
                                    ) {
                                        Icon(Icons.Rounded.PersonSearch, contentDescription = "Find user", tint = CrimsonPrimary, modifier = Modifier.size(20.dp))
                                    }
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(999.dp),
                        colors = wyzeTextFieldColors(),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { onLookupSubmit() }),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(searchFocusRequester)
                            .testTag("username_search_input")
                    )

                    AnimatedVisibility(visible = lookupState !is LookupState.Idle) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp)
                                .wyzeGlassCard(visualMode, RoundedCornerShape(16.dp))
                                .padding(12.dp)
                        ) {
                            when (lookupState) {
                                LookupState.Idle -> Unit
                                LookupState.Searching -> Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    CircularProgressIndicator(Modifier.size(18.dp), color = CrimsonPrimary, strokeWidth = 2.dp)
                                    Text("Looking up @username…", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                }

                                is LookupState.Found -> {
                                    val entry = lookupState.entry
                                    val isSelf = entry.userId == profile.userId
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                onViewProfile(
                                                    ViewedUserProfile(
                                                        userId = entry.userId,
                                                        username = entry.username,
                                                        displayName = entry.displayName,
                                                        initials = entry.avatarInitials,
                                                        photoUrl = entry.photoUrl,
                                                        createdAt = entry.createdAt
                                                    )
                                                )
                                            }
                                    ) {
                                        ChatAvatar(initials = entry.avatarInitials, photoUrl = entry.photoUrl, size = 44.dp)
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(entry.displayName, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                            Text("@${entry.username}", style = MaterialTheme.typography.bodySmall, color = CrimsonSoft)
                                        }
                                        if (isSelf) {
                                            Text("You", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                                        } else {
                                            Button(
                                                onClick = {
                                                    onStartChatWith(entry)
                                                    showSearch = false
                                                },
                                                shape = RoundedCornerShape(999.dp),
                                                colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary),
                                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                                modifier = Modifier
                                                    .height(48.dp)
                                                    .testTag("start_chat_found_btn")
                                            ) {
                                                Text("Chat")
                                            }
                                        }
                                    }
                                }

                                is LookupState.NotFound -> Text(
                                    text = "No user found with @${lookupState.query}. Check the exact username.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )

                                is LookupState.Error -> Text(
                                    text = lookupState.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CrimsonSoft
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Pill filter row: [ All ] [ Unread ] [ Group ]
            val allGroups = (groupsState as? UiState.Success)?.data ?: emptyList()
            val allConversations = (conversationsState as? UiState.Success)?.data ?: emptyList()
            val dmUnreadChats = remember(allConversations, profile.userId) {
                allConversations.count { it.unreadCountFor(profile.userId) > 0 }
            }
            val groupUnreadTotal = remember(allGroups, profile.userId) {
                allGroups.sumOf { it.unreadCountFor(profile.userId) }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                FilterPill(
                    label = "All",
                    selected = activeFilter == ChatFilterTab.ALL,
                    leadingIcon = {},
                    onClick = {
                        showUnreadOnly = false
                        onShowGroupsSelectedChange(false)
                    },
                    testTag = "filter_all_chats"
                )
                FilterPill(
                    label = if (dmUnreadChats > 0) "Unread ($dmUnreadChats)" else "Unread",
                    selected = activeFilter == ChatFilterTab.UNREAD,
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.MarkChatUnread,
                            contentDescription = null,
                            tint = if (activeFilter == ChatFilterTab.UNREAD) Color.White else TextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    onClick = {
                        showUnreadOnly = true
                        onShowGroupsSelectedChange(false)
                    },
                    testTag = "filter_unread_chats"
                )
                FilterPill(
                    label = if (groupUnreadTotal > 0) "Group ($groupUnreadTotal)" else "Group",
                    selected = activeFilter == ChatFilterTab.GROUPS,
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Groups,
                            contentDescription = null,
                            tint = if (activeFilter == ChatFilterTab.GROUPS) Color.White else TextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    onClick = {
                        showUnreadOnly = false
                        onShowGroupsSelectedChange(true)
                    },
                    testTag = "filter_group_chats"
                )
            }

            Spacer(Modifier.height(10.dp))

            if (activeFilter == ChatFilterTab.GROUPS) {
                GroupsTabScreen(
                    me = profile,
                    groupsState = groupsState,
                    friendships = friendships,
                    activeGroupId = activeGroupId,
                    onOpenGroup = onOpenGroup,
                    onLookupUsername = onLookupUsername,
                    onCreateGroup = onCreateGroup,
                    modifier = Modifier.fillMaxSize()
                )
            } else when (conversationsState) {
                UiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = CrimsonPrimary, strokeWidth = 2.5.dp)
                }

                is UiState.Error -> Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                    Text(conversationsState.message, style = MaterialTheme.typography.bodySmall, color = CrimsonSoft)
                }

                is UiState.Success -> {
                    val displayed = remember(conversationsState.data, activeFilter, profile.userId) {
                        if (activeFilter == ChatFilterTab.UNREAD) {
                            conversationsState.data.filter { it.unreadCountFor(profile.userId) > 0 }
                        } else {
                            conversationsState.data
                        }
                    }

                    if (displayed.isEmpty()) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 24.dp)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(CircleShape)
                                    .background(CrimsonContainer.copy(alpha = 0.45f))
                            ) {
                                Icon(
                                    imageVector = if (activeFilter == ChatFilterTab.UNREAD) Icons.Rounded.MarkChatUnread else Icons.Rounded.ChatBubbleOutline,
                                    contentDescription = null,
                                    tint = CrimsonSoft,
                                    modifier = Modifier.size(30.dp)
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = if (activeFilter == ChatFilterTab.UNREAD) "All caught up" else "No chats yet",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = TextPrimary
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = if (activeFilter == ChatFilterTab.UNREAD) {
                                    "No unread messages right now."
                                } else {
                                    "Tap the red chat button below to search a friend's exact @username."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    } else {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(bottom = 88.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(displayed, key = { it.id }) { conv ->
                                val selected = conv.id == activeConversationId
                                val peerName = conv.peerDisplayName(profile.userId)
                                val peerUsername = conv.peerUsername(profile.userId)
                                val peerInitials = conv.peerInitials(profile.userId)
                                val peerPhotoUrl = conv.peerPhotoUrl(profile.userId)
                                val previewType = MessageType.fromRaw(conv.lastMessageType)
                                val shape = RoundedCornerShape(20.dp)

                                val peerUid = conv.peerUid(profile.userId)
                                val peerPresence = peerPresenceMap[peerUid]
                                val isPeerOnline = ChatHelpers.isEffectivelyOnline(peerPresence, nowMs)
                                val isPeerTyping = conv.isPeerTyping(profile.userId, nowMs)
                                val unreadCount = conv.unreadCountFor(profile.userId)
                                val statusText = if (peerPresence != null) {
                                    ChatHelpers.formatPresenceLabel(peerPresence, nowMs)
                                } else {
                                    "@$peerUsername"
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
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
                                        .clickable { onOpenConversation(conv.id) }
                                        .padding(horizontal = 13.dp, vertical = 11.dp)
                                        .testTag("conversation_item_${conv.id}")
                                ) {
                                    ChatAvatar(
                                        initials = peerInitials,
                                        photoUrl = peerPhotoUrl,
                                        size = 48.dp,
                                        accent = selected || unreadCount > 0,
                                        showOnlineDot = true,
                                        isOnline = isPeerOnline
                                    )
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(
                                                text = peerName,
                                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                                color = TextPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Text(
                                                text = ChatHelpers.formatTime(conv.lastMessageAt),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (unreadCount > 0) CrimsonSoft else TextTertiary
                                            )
                                        }
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            if (isPeerTyping) {
                                                Text(
                                                    text = "typing…",
                                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                                    color = SuccessGreen,
                                                    maxLines = 1,
                                                    modifier = Modifier.weight(1f)
                                                )
                                            } else {
                                                when (previewType) {
                                                    MessageType.VOICE -> Icon(Icons.Rounded.Mic, contentDescription = null, tint = CrimsonSoft, modifier = Modifier.size(14.dp))
                                                    MessageType.IMAGE -> Icon(Icons.Rounded.Image, contentDescription = null, tint = CrimsonSoft, modifier = Modifier.size(14.dp))
                                                    MessageType.VIDEO -> Icon(Icons.Rounded.Videocam, contentDescription = null, tint = CrimsonSoft, modifier = Modifier.size(14.dp))
                                                    else -> Unit
                                                }
                                                val prefix = if (conv.lastMessageSenderId == profile.userId && previewType != MessageType.NONE) "You: " else ""
                                                Text(
                                                    text = "$prefix${conv.lastMessagePreview}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = if (unreadCount > 0) TextPrimary else TextSecondary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                            }
                                            if (unreadCount > 0) {
                                                Box(
                                                    contentAlignment = Alignment.Center,
                                                    modifier = Modifier
                                                        .clip(CircleShape)
                                                        .background(CrimsonPrimary)
                                                        .padding(horizontal = 7.dp, vertical = 2.dp)
                                                        .testTag("unread_badge_${conv.id}")
                                                ) {
                                                    Text(
                                                        text = if (unreadCount > 99) "99+" else "$unreadCount",
                                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                        color = Color.White
                                                    )
                                                }
                                            }
                                        }
                                        if (isPeerOnline) {
                                            Text("Online", style = MaterialTheme.typography.labelSmall, color = SuccessGreen, maxLines = 1)
                                        } else if (statusText.isNotBlank()) {
                                            Text(
                                                text = statusText,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = TextTertiary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Circular crimson Floating Action Button (only on All Chats view so Groups screen has its own CTA)
        if (activeFilter != ChatFilterTab.GROUPS) {
            FloatingActionButton(
                onClick = { showSearch = true },
                shape = CircleShape,
                containerColor = CrimsonPrimary,
                contentColor = Color.White,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 18.dp, bottom = 18.dp)
                    .size(56.dp)
                    .testTag("new_chat_fab")
            ) {
                Icon(
                    imageVector = Icons.Rounded.ChatBubble,
                    contentDescription = "Find friend by @username",
                    modifier = Modifier.size(24.dp)
                )
            }
        }
    }
}

@Composable
private fun FilterPill(
    label: String,
    selected: Boolean,
    leadingIcon: @Composable () -> Unit,
    onClick: () -> Unit,
    testTag: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        modifier = Modifier
            .height(48.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) CrimsonPrimary else ObsidianSurfaceElevated.copy(alpha = 0.88f))
            .border(
                width = 1.dp,
                color = if (selected) CrimsonPrimary else ObsidianBorder.copy(alpha = 0.85f),
                shape = RoundedCornerShape(999.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp)
            .testTag(testTag)
    ) {
        leadingIcon()
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) Color.White else TextSecondary,
            maxLines = 1
        )
    }
}
