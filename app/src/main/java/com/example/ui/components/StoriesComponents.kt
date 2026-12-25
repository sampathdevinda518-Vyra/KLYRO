package com.example.ui.components

import android.net.Uri
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.media.FreeCloudImageService
import com.example.media.MediaCompression
import com.example.media.PhotoLoadState
import com.example.model.ChatHelpers
import com.example.model.Story
import com.example.model.StoryGroup
import com.example.model.StoryMediaType
import com.example.model.StoryViewerInfo
import com.example.model.UserProfile
import com.example.security.AppLockManager
import com.example.ui.theme.CrimsonContainer
import com.example.ui.theme.CrimsonPrimary
import com.example.ui.theme.CrimsonSoft
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary

private val STORY_BG_PRESETS = listOf(
    "#7F1D1D", // Crimson deep
    "#1E1B4B", // Indigo night
    "#064E3B", // Emerald dark
    "#78350F", // Amber dark
    "#4C1D95", // Royal plum
    "#18181B"  // Obsidian
)

private fun parseHexColor(hex: String?): Color = runCatching {
    Color(android.graphics.Color.parseColor(hex ?: "#7F1D1D"))
}.getOrDefault(Color(0xFF7F1D1D))

@Composable
fun StoriesStripRow(
    me: UserProfile,
    storyGroups: List<StoryGroup>,
    onAddStory: () -> Unit,
    onOpenGroup: (StoryGroup) -> Unit,
    modifier: Modifier = Modifier
) {
    val myGroup = storyGroups.firstOrNull { it.authorId == me.userId }
    val otherGroups = storyGroups.filter { it.authorId != me.userId }

    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        // Your Story bubble
        item(key = "your_story") {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .width(66.dp)
                    .clickable {
                        if (myGroup != null) onOpenGroup(myGroup) else onAddStory()
                    }
                    .testTag("your_story_btn")
            ) {
                Box(contentAlignment = Alignment.BottomEnd) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(58.dp)
                            .clip(CircleShape)
                            .border(
                                width = 2.dp,
                                brush = if (myGroup != null) {
                                    Brush.linearGradient(listOf(CrimsonPrimary, Color(0xFFF97316)))
                                } else {
                                    Brush.linearGradient(listOf(ObsidianBorder, ObsidianBorder))
                                },
                                shape = CircleShape
                            )
                            .padding(3.dp)
                    ) {
                        ChatAvatar(
                            initials = me.avatarInitials,
                            photoUrl = me.photoUrl,
                            size = 48.dp,
                            accent = myGroup != null
                        )
                    }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(CrimsonPrimary)
                            .border(2.dp, Color(0xFF09090B), CircleShape)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Post story",
                            tint = Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (myGroup != null) "My Story" else "Add Story",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Other users' active stories
        items(otherGroups, key = { it.authorId }) { group ->
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .width(66.dp)
                    .clickable { onOpenGroup(group) }
                    .testTag("story_ring_${group.authorId}")
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(58.dp)
                        .clip(CircleShape)
                        .border(
                            width = 2.5.dp,
                            brush = if (group.hasUnviewed) {
                                Brush.linearGradient(listOf(CrimsonPrimary, Color(0xFFFB7185), Color(0xFFF97316)))
                            } else {
                                Brush.linearGradient(listOf(ObsidianBorder, ObsidianBorder))
                            },
                            shape = CircleShape
                        )
                        .padding(3.dp)
                ) {
                    ChatAvatar(
                        initials = group.authorInitials,
                        photoUrl = group.authorPhotoUrl,
                        size = 48.dp
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = group.authorDisplayName.substringBefore(" "),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (group.hasUnviewed) TextPrimary else TextTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun CreateStoryDialog(
    isPublishing: Boolean,
    onPostTextStory: (text: String, bgColorHex: String) -> Unit,
    onPostImageStory: (uri: Uri, caption: String?) -> Unit,
    onPostVideoStory: (uri: Uri, caption: String?) -> Unit,
    onDismiss: () -> Unit
) {
    var storyText by remember { mutableStateOf("") }
    var selectedHex by remember { mutableStateOf(STORY_BG_PRESETS.first()) }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onPostImageStory(uri, storyText.takeIf { it.isNotBlank() })
        }
    }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onPostVideoStory(uri, storyText.takeIf { it.isNotBlank() })
        }
    }

    Dialog(
        onDismissRequest = { if (!isPublishing) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = !isPublishing)
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(14.dp),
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
                    text = "New 24h Story",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary
                )
                IconButton(onClick = onDismiss, enabled = !isPublishing) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close", tint = TextSecondary)
                }
            }

            // Live preview card
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(170.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(
                        Brush.verticalGradient(
                            listOf(parseHexColor(selectedHex), Color(0xFF09090B))
                        )
                    )
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(18.dp))
                    .padding(18.dp)
            ) {
                Text(
                    text = storyText.ifBlank { "Write a story or share a photo / video…" },
                    color = if (storyText.isBlank()) Color.White.copy(alpha = 0.55f) else Color.White,
                    fontSize = if (storyText.length > 80) 16.sp else 21.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
            }

            // Color swatches
            Row(
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                STORY_BG_PRESETS.forEach { hex ->
                    val selected = hex == selectedHex
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clickable { selectedHex = hex }
                    ) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(parseHexColor(hex))
                                .border(
                                    width = if (selected) 2.5.dp else 1.dp,
                                    color = if (selected) Color.White else Color.White.copy(alpha = 0.25f),
                                    shape = CircleShape
                                )
                        )
                    }
                }
            }

            OutlinedTextField(
                value = storyText,
                onValueChange = { if (it.length <= 500) storyText = it },
                placeholder = { Text("Story text or caption (optional for media)…", color = TextTertiary) },
                maxLines = 3,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().testTag("story_text_input")
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = {
                        AppLockManager.suppressNextBackgroundLock = true
                        imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    enabled = !isPublishing,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f).height(48.dp).testTag("story_pick_photo_btn")
                ) {
                    Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, tint = CrimsonSoft, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Photo", color = TextPrimary)
                }
                OutlinedButton(
                    onClick = {
                        AppLockManager.suppressNextBackgroundLock = true
                        videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                    },
                    enabled = !isPublishing,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f).height(48.dp).testTag("story_pick_video_btn")
                ) {
                    Icon(Icons.Rounded.Videocam, contentDescription = null, tint = CrimsonSoft, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Video", color = TextPrimary)
                }
            }

            Button(
                onClick = { onPostTextStory(storyText, selectedHex) },
                enabled = !isPublishing && storyText.isNotBlank(),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary),
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("story_post_text_btn")
            ) {
                if (isPublishing) {
                    CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Posting…")
                } else {
                    Text("Share Text Story", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
fun StoryViewerDialog(
    group: StoryGroup,
    myUid: String,
    resolveViewers: (List<String>) -> List<StoryViewerInfo>,
    onViewed: (Story) -> Unit,
    onDelete: (Story) -> Unit,
    onViewAuthorProfile: () -> Unit,
    onAddAnotherStory: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var index by remember(group.authorId) { mutableIntStateOf(0) }
    var showViewersSheet by remember(group.authorId) { mutableStateOf(false) }
    val safeIndex = index.coerceIn(0, (group.stories.size - 1).coerceAtLeast(0))
    val story = group.stories.getOrNull(safeIndex)
    val progress = remember { Animatable(0f) }

    LaunchedEffect(story?.id) {
        val active = story ?: run { onDismiss(); return@LaunchedEffect }
        onViewed(active)
        progress.snapTo(0f)
        if (active.storyMediaType != StoryMediaType.VIDEO) {
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 5500, easing = LinearEasing)
            )
            if (safeIndex < group.stories.lastIndex) index = safeIndex + 1 else onDismiss()
        }
    }

    if (story == null) return

    val isMine = story.authorId == myUid

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(parseHexColor(story.bgColorHex), Color(0xFF09090B))
                    )
                )
                .pointerInput(safeIndex, group.stories.size) {
                    detectTapGestures { offset ->
                        if (offset.x < size.width * 0.33f) {
                            if (safeIndex > 0) index = safeIndex - 1
                        } else {
                            if (safeIndex < group.stories.lastIndex) index = safeIndex + 1
                            else onDismiss()
                        }
                    }
                }
        ) {
            // Story content
            when (story.storyMediaType) {
                StoryMediaType.IMAGE -> {
                    val source = story.imageUrl?.takeIf { it.isNotBlank() } ?: story.imageBase64
                    if (!source.isNullOrBlank()) {
                        val loadState by produceState<PhotoLoadState>(
                            initialValue = if (!source.startsWith("https://")) {
                                MediaCompression.decodeImageBitmap(story.id, source)
                                    ?.let { PhotoLoadState.Loaded(it) } ?: PhotoLoadState.Loading
                            } else PhotoLoadState.Loading,
                            key1 = story.id
                        ) {
                            value = FreeCloudImageService.loadImageState(context, story.id, source)
                        }
                        when (val st = loadState) {
                            is PhotoLoadState.Loaded -> Image(
                                bitmap = st.bitmap,
                                contentDescription = "Story photo",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize()
                            )
                            PhotoLoadState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = CrimsonPrimary)
                            }
                            is PhotoLoadState.Failed -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(st.reason, color = TextSecondary)
                            }
                        }
                    }
                }

                StoryMediaType.VIDEO -> {
                    val url = story.videoUrl
                    if (!url.isNullOrBlank() && url.startsWith("https://")) {
                        AndroidView(
                            factory = { ctx ->
                                VideoView(ctx).apply {
                                    setVideoURI(Uri.parse(url))
                                    setOnPreparedListener { mp ->
                                        mp.isLooping = false
                                        start()
                                    }
                                    setOnCompletionListener {
                                        if (safeIndex < group.stories.lastIndex) index = safeIndex + 1
                                        else onDismiss()
                                    }
                                }
                            },
                            onRelease = { runCatching { it.stopPlayback() } },
                            modifier = Modifier.fillMaxSize().align(Alignment.Center)
                        )
                    }
                }

                StoryMediaType.TEXT -> {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.fillMaxSize().padding(32.dp)
                    ) {
                        Text(
                            text = story.text.orEmpty(),
                            color = Color.White,
                            fontSize = if ((story.text?.length ?: 0) > 100) 20.sp else 28.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            lineHeight = 36.sp
                        )
                    }
                }
            }

            // Caption overlay for photo/video stories
            if (story.storyMediaType != StoryMediaType.TEXT && !story.text.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 56.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = story.text.orEmpty(),
                        color = Color.White,
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center
                    )
                }
            }

            // Top bars & author header
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.65f), Color.Transparent))
                    )
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    group.stories.forEachIndexed { i, _ ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(3.dp)
                                .clip(RoundedCornerShape(99.dp))
                                .background(Color.White.copy(alpha = 0.3f))
                        ) {
                            val fill = when {
                                i < safeIndex -> 1f
                                i == safeIndex -> if (story.storyMediaType == StoryMediaType.VIDEO) 0.5f else progress.value
                                else -> 0f
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(fill)
                                    .background(CrimsonPrimary)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onViewAuthorProfile() }
                    ) {
                        ChatAvatar(
                            initials = group.authorInitials,
                            photoUrl = group.authorPhotoUrl,
                            size = 38.dp
                        )
                        Column {
                            Text(
                                text = group.authorDisplayName,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = Color.White
                            )
                            Text(
                                text = ChatHelpers.formatTime(story.createdAt),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.75f)
                            )
                        }
                    }
                    if (isMine) {
                        IconButton(onClick = onAddAnotherStory) {
                            Icon(Icons.Rounded.Add, contentDescription = "Add another story", tint = Color.White)
                        }
                        IconButton(onClick = { onDelete(story) }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete story", tint = CrimsonSoft)
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close story", tint = Color.White)
                    }
                }
            }

            // Bottom views button for owner — opens exact mutual friend viewer list
            if (isMine) {
                val viewers = remember(story.viewerUids) { resolveViewers(story.viewerUids) }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 16.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(CrimsonContainer.copy(alpha = 0.85f))
                        .clickable { showViewersSheet = true }
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                        .testTag("story_viewers_btn")
                ) {
                    Icon(Icons.Rounded.Visibility, contentDescription = "See story viewers", tint = Color.White, modifier = Modifier.size(16.dp))
                    Text(
                        text = "${viewers.size} view${if (viewers.size == 1) "" else "s"} · Tap to see who viewed",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White
                    )
                }

                if (showViewersSheet) {
                    Dialog(onDismissRequest = { showViewersSheet = false }) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(22.dp))
                                .background(ObsidianSurface)
                                .border(1.dp, ObsidianBorder, RoundedCornerShape(22.dp))
                                .padding(16.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Story Viewers (${viewers.size})",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = TextPrimary
                                )
                                IconButton(onClick = { showViewersSheet = false }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Close viewers", tint = TextSecondary)
                                }
                            }
                            if (viewers.isEmpty()) {
                                Text(
                                    text = "No mutual friends have viewed this story yet.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            } else {
                                viewers.forEach { viewer ->
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                                    ) {
                                        ChatAvatar(
                                            initials = viewer.initials,
                                            photoUrl = viewer.photoUrl,
                                            size = 38.dp
                                        )
                                        Column {
                                            Text(viewer.displayName, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                                            if (viewer.username.isNotBlank()) {
                                                Text("@${viewer.username}", style = MaterialTheme.typography.labelSmall, color = TextTertiary)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
