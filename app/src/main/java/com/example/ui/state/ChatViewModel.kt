package com.example.ui.state

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.PreferencesManager
import com.example.data.remote.friendlyFirestoreMessage
import com.example.data.repository.CallLogRepository
import com.example.data.repository.ChatRepository
import com.example.data.repository.FriendsRepository
import com.example.data.repository.GroupsRepository
import com.example.media.FreeCloudImageService
import com.example.media.FreeCloudVideoService
import com.example.media.MediaCompression
import com.example.media.RecordedVoiceNote
import com.example.media.UploadedPhoto
import com.example.media.VoiceNoteManager
import com.example.media.VoicePlaybackState
import com.example.model.CallLogEntry
import com.example.model.ChatHelpers
import com.example.model.ChatMessage
import com.example.model.Conversation
import com.example.model.DirectoryEntry
import com.example.model.Friendship
import com.example.model.GroupChat
import com.example.model.MessageType
import com.example.model.ReplyTarget
import com.example.model.Story
import com.example.model.StoryGroup
import com.example.model.StoryMediaType
import com.example.model.StoryViewerInfo
import com.example.model.UiState
import com.example.model.UserPresence
import com.example.model.UserProfile
import com.example.model.ViewedUserProfile
import com.example.model.VisualMode
import com.example.notifications.ActiveChatTracker
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface LookupState {
    data object Idle : LookupState
    data object Searching : LookupState
    data class Found(val entry: DirectoryEntry) : LookupState
    data class NotFound(val query: String) : LookupState
    data class Error(val message: String) : LookupState
}

sealed interface VoiceDraftState {
    data object Idle : VoiceDraftState
    data class Recording(val elapsedMs: Long, val liveBars: List<Double>) : VoiceDraftState
    data class Preview(val note: RecordedVoiceNote) : VoiceDraftState
}

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModel(
    private val repository: ChatRepository,
    private val friendsRepository: FriendsRepository,
    private val groupsRepository: GroupsRepository,
    private val callLogRepository: CallLogRepository,
    private val preferences: PreferencesManager,
    private val voiceNoteManager: VoiceNoteManager
) : ViewModel() {

    val visualMode: StateFlow<VisualMode> = preferences.visualMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), VisualMode.BALANCED)

    val appLockEnabled: StateFlow<Boolean> = preferences.appLockEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), false)

    val backgroundAlertsEnabled: StateFlow<Boolean> = preferences.backgroundAlertsEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), true)

    val messageSoundEnabled: StateFlow<Boolean> = preferences.messageSoundEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), true)

    val callRingtoneEnabled: StateFlow<Boolean> = preferences.callRingtoneEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), true)

    val profileState: StateFlow<UiState<UserProfile?>> = repository.observeMyProfile()
        .map<UserProfile?, UiState<UserProfile?>> { UiState.Success(it) }
        .catch { error ->
            val fsErr = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (fsErr == null && error is CancellationException) throw error
            emit(UiState.Error(friendlyFirestoreMessage(fsErr ?: error, "users")))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val conversationsState: StateFlow<UiState<List<Conversation>>> = repository.observeConversations()
        .map<List<Conversation>, UiState<List<Conversation>>> { UiState.Success(it) }
        .catch { error ->
            val fsErr = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (fsErr == null && error is CancellationException) throw error
            emit(UiState.Error(friendlyFirestoreMessage(fsErr ?: error, "conversations")))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val groupsState: StateFlow<UiState<List<GroupChat>>> = groupsRepository.observeGroups()
        .map<List<GroupChat>, UiState<List<GroupChat>>> { UiState.Success(it) }
        .catch { error ->
            val fsErr = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (fsErr == null && error is CancellationException) throw error
            emit(UiState.Error(friendlyFirestoreMessage(fsErr ?: error, "groups")))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val friendships: StateFlow<List<Friendship>> = friendsRepository.observeFriendships()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val callLogs: StateFlow<List<CallLogEntry>> = callLogRepository.observeCallLogs()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val peerPresenceMap: StateFlow<Map<String, UserPresence>> = combine(conversationsState, groupsState, friendships) { state, grpState, frs ->
        val myUid = Firebase.auth.currentUser?.uid ?: return@combine emptyList()
        val fromConvs = (state as? UiState.Success)?.data?.map { it.peerUid(myUid) }.orEmpty()
        val fromGroups = (grpState as? UiState.Success)?.data?.flatMap { g ->
            g.memberUids.filter { it != myUid }
        }.orEmpty()
        val fromFriends = frs.filter { it.isAccepted }.map { it.peerUid(myUid) }
        (fromConvs + fromFriends + fromGroups).filter { it.isNotBlank() }.distinct().sorted().take(35)
    }
        .distinctUntilChanged()
        .flatMapLatest { peerUids ->
            if (peerUids.isEmpty()) {
                flowOf(emptyMap())
            } else {
                combine(
                    peerUids.map { uid ->
                        repository.observePresence(uid).map { uid to it }
                    }
                ) { pairs ->
                    buildMap {
                        pairs.forEach { (uid, presence) ->
                            if (presence != null) put(uid, presence)
                        }
                    }
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyMap())

    private val _nowMs = MutableStateFlow(System.currentTimeMillis())
    val nowMs: StateFlow<Long> = _nowMs.asStateFlow()

    // --- 1-on-1 active conversation & pagination ---
    private val _activeConversationId = MutableStateFlow<String?>(null)
    val activeConversationId: StateFlow<String?> = _activeConversationId.asStateFlow()

    private val _conversationPageLimit = MutableStateFlow(45L)
    val conversationPageLimit: StateFlow<Long> = _conversationPageLimit.asStateFlow()

    // Bounded LRU in-memory message caches for instant zero-spinner chat opening without RAM growth
    private val dmMessageCache = object : LinkedHashMap<String, List<ChatMessage>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<ChatMessage>>?): Boolean = size > 16
    }
    private val groupMessageCache = object : LinkedHashMap<String, List<ChatMessage>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<ChatMessage>>?): Boolean = size > 16
    }

    val messagesState: StateFlow<UiState<List<ChatMessage>>> = combine(
        _activeConversationId,
        _conversationPageLimit
    ) { id, limit -> id to limit }
        .distinctUntilChanged()
        .flatMapLatest { (convId, limit) ->
            if (convId.isNullOrBlank()) {
                flowOf(UiState.Success(emptyList()))
            } else {
                val cached = dmMessageCache[convId]
                repository.observeMessages(convId, limit)
                    .onEach { list -> dmMessageCache[convId] = list }
                    .map<List<ChatMessage>, UiState<List<ChatMessage>>> { UiState.Success(it) }
                    .onStart { if (cached != null) emit(UiState.Success(cached)) }
                    .catch { error ->
                        val fsErr = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (fsErr == null && error is CancellationException) throw error
                        emit(UiState.Error(friendlyFirestoreMessage(fsErr ?: error, "conversations/$convId/messages")))
                    }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Success(emptyList()))

    // --- Group active chat & pagination ---
    private val _activeGroupId = MutableStateFlow<String?>(null)
    val activeGroupId: StateFlow<String?> = _activeGroupId.asStateFlow()

    private val _groupPageLimit = MutableStateFlow(45L)
    val groupPageLimit: StateFlow<Long> = _groupPageLimit.asStateFlow()

    val groupMessagesState: StateFlow<UiState<List<ChatMessage>>> = combine(
        _activeGroupId,
        _groupPageLimit
    ) { id, limit -> id to limit }
        .distinctUntilChanged()
        .flatMapLatest { (groupId, limit) ->
            if (groupId.isNullOrBlank()) {
                flowOf(UiState.Success(emptyList()))
            } else {
                val cached = groupMessageCache[groupId]
                groupsRepository.observeGroupMessages(groupId, limit)
                    .onEach { list -> groupMessageCache[groupId] = list }
                    .map<List<ChatMessage>, UiState<List<ChatMessage>>> { UiState.Success(it) }
                    .onStart { if (cached != null) emit(UiState.Success(cached)) }
                    .catch { error ->
                        val fsErr = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (fsErr == null && error is CancellationException) throw error
                        emit(UiState.Error(friendlyFirestoreMessage(fsErr ?: error, "groups/$groupId/messages")))
                    }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Success(emptyList()))

    // --- Persistent drafts (never lost when messages arrive or when switching chats) ---
    private val _drafts = MutableStateFlow<Map<String, String>>(emptyMap())
    val drafts: StateFlow<Map<String, String>> = _drafts.asStateFlow()
    private val draftSaveJobs = mutableMapOf<String, Job>()

    fun ensureDraftLoaded(threadId: String) {
        if (threadId.isBlank() || _drafts.value.containsKey(threadId)) return
        viewModelScope.launch {
            val saved = preferences.getDraft(threadId)
            if (!_drafts.value.containsKey(threadId)) {
                _drafts.value = _drafts.value + (threadId to saved)
            }
        }
    }

    fun updateDraft(threadId: String, text: String) {
        if (threadId.isBlank()) return
        val clipped = text.take(2000)
        _drafts.value = _drafts.value + (threadId to clipped)
        draftSaveJobs[threadId]?.cancel()
        draftSaveJobs[threadId] = viewModelScope.launch {
            delay(250L)
            preferences.saveDraft(threadId, clipped)
        }
    }

    fun clearDraft(threadId: String) {
        if (threadId.isBlank()) return
        draftSaveJobs[threadId]?.cancel()
        _drafts.value = _drafts.value + (threadId to "")
        viewModelScope.launch { preferences.saveDraft(threadId, "") }
    }

    // --- Lookup, media, story, profile states ---
    private val _lookupQuery = MutableStateFlow("")
    val lookupQuery: StateFlow<String> = _lookupQuery.asStateFlow()

    private val _lookupState = MutableStateFlow<LookupState>(LookupState.Idle)
    val lookupState: StateFlow<LookupState> = _lookupState.asStateFlow()

    private val _voiceDraft = MutableStateFlow<VoiceDraftState>(VoiceDraftState.Idle)
    val voiceDraft: StateFlow<VoiceDraftState> = _voiceDraft.asStateFlow()

    val voicePlayback: StateFlow<VoicePlaybackState> = voiceNoteManager.playbackState

    private val _isSendingMedia = MutableStateFlow(false)
    val isSendingMedia: StateFlow<Boolean> = _isSendingMedia.asStateFlow()

    private val _isSavingProfile = MutableStateFlow(false)
    val isSavingProfile: StateFlow<Boolean> = _isSavingProfile.asStateFlow()

    private val _profileError = MutableStateFlow<String?>(null)
    val profileError: StateFlow<String?> = _profileError.asStateFlow()

    data class LightboxPayload(
        val source: String,
        val chatId: String? = null,
        val isEncrypted: Boolean = false,
        val encKeys: Map<String, Map<String, String>> = emptyMap(),
        val isProfilePhoto: Boolean = false
    )

    private val _lightboxPayload = MutableStateFlow<LightboxPayload?>(null)
    val lightboxPayload: StateFlow<LightboxPayload?> = _lightboxPayload.asStateFlow()

    private val _lightboxVideoUrl = MutableStateFlow<String?>(null)
    val lightboxVideoUrl: StateFlow<String?> = _lightboxVideoUrl.asStateFlow()

    private val _viewedProfile = MutableStateFlow<ViewedUserProfile?>(null)
    val viewedProfile: StateFlow<ViewedUserProfile?> = _viewedProfile.asStateFlow()

    private val _isPublishingStory = MutableStateFlow(false)
    val isPublishingStory: StateFlow<Boolean> = _isPublishingStory.asStateFlow()

    // Strictly mutual friends + self (enforced both in client query AND firestore.rules)
    val storyGroups: StateFlow<List<StoryGroup>> = combine(friendships, conversationsState) { list, convState ->
            val myUid = Firebase.auth.currentUser?.uid.orEmpty()
            val fromFriends = list.filter { it.isAccepted }.map { it.peerUid(myUid) }
            val fromConvs = (convState as? UiState.Success)?.data?.map { it.peerUid(myUid) }.orEmpty()
            (fromFriends + fromConvs)
                .filter { it.isNotBlank() && it != myUid }
                .distinct()
                .sorted()
        }
        .distinctUntilChanged()
        .flatMapLatest { peerIds ->
            repository.observeStoriesForAuthors(peerIds)
        }
        .map { stories ->
            val myUid = Firebase.auth.currentUser?.uid.orEmpty()
            stories.groupBy { it.authorId }
                .map { (authorId, list) ->
                    val latest = list.last()
                    StoryGroup(
                        authorId = authorId,
                        authorUsername = latest.authorUsername,
                        authorDisplayName = latest.authorDisplayName,
                        authorInitials = latest.authorInitials,
                        authorPhotoUrl = latest.authorPhotoUrl,
                        stories = list,
                        hasUnviewed = list.any { myUid.isNotBlank() && myUid !in it.viewerUids }
                    )
                }
                .sortedWith(
                    compareByDescending<StoryGroup> { it.authorId == myUid }
                        .thenByDescending { it.hasUnviewed }
                        .thenByDescending { it.stories.lastOrNull()?.createdAt?.toDate()?.time ?: 0L }
                )
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private var recordTickerJob: Job? = null
    private var playbackTickerJob: Job? = null
    private var presenceHeartbeatJob: Job? = null
    private var clockTickerJob: Job? = null
    private var typingDebounceJob: Job? = null
    private var groupTypingDebounceJob: Job? = null
    private var lastDmTypingSentAtMs: Long = 0L
    private var lastDmTypingActive: Boolean = false
    private var lastGroupTypingSentAtMs: Long = 0L
    private var lastGroupTypingActive: Boolean = false
    private var touchedPresence = false
    private var isAppInForeground = true

    init {
        startPlaybackTicker()
        startClockTicker()
    }

    private fun startClockTicker() {
        clockTickerJob?.cancel()
        clockTickerJob = viewModelScope.launch {
            while (true) {
                _nowMs.value = System.currentTimeMillis()
                delay(30_000L)
            }
        }
    }

    fun markOnlineIfReady() {
        if (!touchedPresence) {
            touchedPresence = true
            viewModelScope.launch {
                repository.touchLastSeen()
                repository.purgeMyExpiredStories()
            }
        }
        if (isAppInForeground) startPresenceHeartbeat()
    }

    fun onForegroundChanged(foreground: Boolean) {
        isAppInForeground = foreground
        if (foreground) {
            _nowMs.value = System.currentTimeMillis()
            startPresenceHeartbeat()
        } else {
            presenceHeartbeatJob?.cancel()
            presenceHeartbeatJob = null
            _activeConversationId.value?.let { cid ->
                viewModelScope.launch { repository.setConversationTyping(cid, false) }
            }
            _activeGroupId.value?.let { gid ->
                viewModelScope.launch { groupsRepository.setTyping(gid, false) }
            }
            viewModelScope.launch { repository.setPresence(false) }
        }
    }

    private fun startPresenceHeartbeat() {
        if (presenceHeartbeatJob?.isActive == true) return
        presenceHeartbeatJob = viewModelScope.launch {
            while (true) {
                repository.setPresence(true)
                delay(25_000L)
            }
        }
    }

    private fun startPlaybackTicker() {
        playbackTickerJob?.cancel()
        playbackTickerJob = viewModelScope.launch {
            voiceNoteManager.playbackState
                .map { it.isPlaying }
                .distinctUntilChanged()
                .collectLatest { playing ->
                    while (playing) {
                        voiceNoteManager.pollPosition()
                        delay(90L)
                    }
                }
        }
    }

    // --- Settings toggles ---
    fun setVisualMode(mode: VisualMode) = viewModelScope.launch { preferences.setVisualMode(mode) }
    fun setAppLockEnabled(enabled: Boolean) = viewModelScope.launch { preferences.setAppLockEnabled(enabled) }
    fun setBackgroundAlertsEnabled(enabled: Boolean) = viewModelScope.launch { preferences.setBackgroundAlertsEnabled(enabled) }
    fun setMessageSoundEnabled(enabled: Boolean) = viewModelScope.launch {
        preferences.setMessageSoundEnabled(enabled)
        ActiveChatTracker.setMessageSoundEnabled(enabled)
    }
    fun setCallRingtoneEnabled(enabled: Boolean) = viewModelScope.launch {
        preferences.setCallRingtoneEnabled(enabled)
    }

    fun clearProfileError() {
        _profileError.value = null
    }

    // --- Profile ---
    fun completeProfile(username: String, displayName: String, email: String?) {
        viewModelScope.launch {
            _isSavingProfile.value = true
            _profileError.value = null
            repository.createOrCompleteProfile(username, displayName, email)
                .onFailure { _profileError.value = it.message ?: "Could not create profile." }
                .onSuccess { showToast("Welcome to KLYRO, @${it.username}!") }
            _isSavingProfile.value = false
        }
    }

    fun updateProfile(current: UserProfile, displayName: String, username: String, onDone: () -> Unit) {
        viewModelScope.launch {
            _isSavingProfile.value = true
            _profileError.value = null
            repository.updateProfile(current, displayName, username)
                .onFailure { _profileError.value = it.message ?: "Could not update profile." }
                .onSuccess {
                    showToast("Profile updated.")
                    onDone()
                }
            _isSavingProfile.value = false
        }
    }

    fun ensureE2eeRegistered(context: Context, profile: UserProfile) {
        FreeCloudImageService.initContext(context)
        viewModelScope.launch {
            repository.registerE2eeDeviceKey(context, profile)
        }
    }

    fun updateProfilePhoto(context: Context, current: UserProfile, uri: Uri) {
        viewModelScope.launch {
            _isSavingProfile.value = true
            _profileError.value = null
            FreeCloudImageService.uploadAvatar(context, uri)
                .onSuccess { photoUrl ->
                    repository.updateProfilePhoto(current, photoUrl)
                        .onFailure { _profileError.value = friendlyFirestoreMessage(it, "users/${current.userId}") }
                        .onSuccess { showToast("Profile photo updated!") }
                }
                .onFailure { err ->
                    _profileError.value = err.message ?: "Could not upload profile photo."
                }
            _isSavingProfile.value = false
        }
    }

    fun removeProfilePhoto(current: UserProfile) {
        viewModelScope.launch {
            _isSavingProfile.value = true
            _profileError.value = null
            repository.updateProfilePhoto(current, null)
                .onFailure { _profileError.value = friendlyFirestoreMessage(it, "users/${current.userId}") }
                .onSuccess { showToast("Profile photo removed.") }
            _isSavingProfile.value = false
        }
    }

    // --- Username search & friends ---
    fun updateLookupQuery(value: String) {
        _lookupQuery.value = value
        if (value.isBlank()) _lookupState.value = LookupState.Idle
    }

    fun searchUsername() {
        val raw = _lookupQuery.value.trim()
        if (raw.isEmpty()) {
            _lookupState.value = LookupState.Idle
            return
        }
        viewModelScope.launch {
            _lookupState.value = LookupState.Searching
            repository.lookupByUsername(raw)
                .onSuccess { entry ->
                    _lookupState.value = if (entry == null) {
                        LookupState.NotFound(raw.removePrefix("@"))
                    } else {
                        LookupState.Found(entry)
                    }
                }
                .onFailure { err ->
                    _lookupState.value = LookupState.Error(err.message ?: "Lookup failed.")
                }
        }
    }

    suspend fun lookupUserDirect(rawUsername: String): Result<DirectoryEntry?> =
        repository.lookupByUsername(rawUsername)

    fun sendFriendRequest(me: UserProfile, peer: DirectoryEntry, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            friendsRepository.sendFriendRequest(me, peer)
                .onSuccess {
                    showToast("Friend request sent to @${peer.username}.")
                    onSuccess()
                }
                .onFailure { showToast(friendlyFirestoreMessage(it, "friendships")) }
        }
    }

    fun acceptFriendRequest(pairId: String, me: UserProfile) {
        viewModelScope.launch {
            friendsRepository.acceptFriendRequest(pairId, me)
                .onSuccess { showToast("Friend request accepted! You can now view each other's stories.") }
                .onFailure { showToast(friendlyFirestoreMessage(it, "friendships/$pairId")) }
        }
    }

    fun removeOrDeclineFriendship(pairId: String, label: String = "Removed") {
        viewModelScope.launch {
            friendsRepository.removeFriendship(pairId)
                .onSuccess { showToast(label) }
                .onFailure { showToast(friendlyFirestoreMessage(it, "friendships/$pairId")) }
        }
    }

    fun resolveStoryViewers(viewerUids: List<String>, myUid: String): List<StoryViewerInfo> {
        val convs = (conversationsState.value as? UiState.Success)?.data.orEmpty()
        val frs = friendships.value
        return viewerUids.filter { it != myUid && it.isNotBlank() }.distinct().map { uid ->
            val fr = frs.firstOrNull { it.peerUid(myUid) == uid }
            if (fr != null) {
                StoryViewerInfo(
                    userId = uid,
                    displayName = fr.peerDisplayName(myUid),
                    username = fr.peerUsername(myUid),
                    initials = fr.peerInitials(myUid),
                    photoUrl = fr.peerPhotoUrl(myUid)
                )
            } else {
                val conv = convs.firstOrNull { it.peerUid(myUid) == uid }
                StoryViewerInfo(
                    userId = uid,
                    displayName = conv?.peerDisplayName(myUid) ?: "KLYRO Friend",
                    username = conv?.peerUsername(myUid).orEmpty(),
                    initials = conv?.peerInitials(myUid) ?: "KL",
                    photoUrl = conv?.peerPhotoUrl(myUid)
                )
            }
        }
    }

    // --- 1-on-1 conversations ---
    fun startChatWith(me: UserProfile, peer: DirectoryEntry) {
        viewModelScope.launch {
            repository.startOrOpenConversation(me, peer)
                .onSuccess { convId ->
                    openConversation(convId)
                    _lookupQuery.value = ""
                    _lookupState.value = LookupState.Idle
                }
                .onFailure { showToast(friendlyFirestoreMessage(it, "conversations")) }
        }
    }

    fun openConversation(conversationId: String) {
        _activeGroupId.value = null
        _activeConversationId.value = conversationId
        _conversationPageLimit.value = 45L
        ActiveChatTracker.setOpenConversation(conversationId)
        ensureDraftLoaded(conversationId)
        cancelVoiceNote()
        viewModelScope.launch { repository.clearConversationUnread(conversationId) }
    }

    fun closeConversation() {
        _activeConversationId.value?.let { cid ->
            viewModelScope.launch { repository.setConversationTyping(cid, false) }
        }
        _activeConversationId.value = null
        ActiveChatTracker.setOpenConversation(null)
        cancelVoiceNote()
        voiceNoteManager.stopPlayback()
    }

    fun loadOlderMessages() {
        _conversationPageLimit.value = (_conversationPageLimit.value + 40L).coerceAtMost(400L)
    }

    fun onTypingChanged(conversationId: String, hasText: Boolean) {
        typingDebounceJob?.cancel()
        if (!hasText) {
            if (lastDmTypingActive) {
                lastDmTypingActive = false
                lastDmTypingSentAtMs = 0L
                viewModelScope.launch { repository.setConversationTyping(conversationId, false) }
            }
            return
        }
        val now = System.currentTimeMillis()
        val shouldPing = !lastDmTypingActive || (now - lastDmTypingSentAtMs) >= 3_000L
        if (shouldPing) {
            lastDmTypingActive = true
            lastDmTypingSentAtMs = now
            viewModelScope.launch { repository.setConversationTyping(conversationId, true) }
        }
        typingDebounceJob = viewModelScope.launch {
            delay(4_500L)
            lastDmTypingActive = false
            lastDmTypingSentAtMs = 0L
            repository.setConversationTyping(conversationId, false)
        }
    }

    fun markVisibleMessagesRead(conversationId: String, messages: List<ChatMessage>) {
        if (messages.isEmpty()) return
        viewModelScope.launch {
            repository.markMessagesRead(conversationId, messages)
            repository.clearConversationUnread(conversationId)
        }
    }

    fun sendText(conversation: Conversation, me: UserProfile, text: String, replyTo: ReplyTarget? = null) {
        if (text.isBlank()) return
        viewModelScope.launch {
            repository.sendTextMessage(conversation, me, text, replyTo)
                .onFailure { showToast(friendlyFirestoreMessage(it)) }
        }
    }

    fun sendPhoto(
        context: Context,
        uri: Uri,
        conversation: Conversation,
        me: UserProfile,
        caption: String?,
        replyTo: ReplyTarget? = null
    ) {
        viewModelScope.launch {
            _isSendingMedia.value = true
            val memberKeys = repository.getE2eeDevicesForUsernames(
                listOf(conversation.usernameA, conversation.usernameB)
            )
            FreeCloudImageService.uploadEncryptedPhoto(
                context = context,
                uri = uri,
                chatId = conversation.id,
                myUid = me.userId,
                memberDeviceKeys = memberKeys
            )
                .onSuccess { enc ->
                    val encExtras = mapOf<String, Any>(
                        "isEncrypted" to true,
                        "encVersion" to com.example.security.KlyroMediaCrypto.ENC_VERSION,
                        "encMime" to enc.encMime,
                        "encFileName" to enc.encFileName,
                        "encSize" to enc.encSize,
                        "encKeys" to enc.encKeys
                    )
                    repository.sendImageMessage(
                        conversation = conversation,
                        me = me,
                        imageUrl = enc.url,
                        imageBase64 = enc.fallbackBase64,
                        mime = "application/octet-stream",
                        caption = caption,
                        replyTo = replyTo,
                        encryptionExtras = encExtras
                    ).onFailure {
                        showToast(friendlyFirestoreMessage(it, "conversations/${conversation.id}/messages"))
                    }
                }
                .onFailure { err ->
                    showToast(err.message ?: "Could not encrypt & upload photo.")
                }
            _isSendingMedia.value = false
        }
    }

    fun sendVideo(
        context: Context,
        uri: Uri,
        conversation: Conversation,
        me: UserProfile,
        caption: String?,
        replyTo: ReplyTarget? = null
    ) {
        viewModelScope.launch {
            _isSendingMedia.value = true
            showToast("Encrypting & uploading video…")
            val memberKeys = repository.getE2eeDevicesForUsernames(
                listOf(conversation.usernameA, conversation.usernameB)
            )
            FreeCloudVideoService.uploadEncryptedVideo(
                context = context,
                uri = uri,
                chatId = conversation.id,
                myUid = me.userId,
                memberDeviceKeys = memberKeys
            )
                .onSuccess { enc ->
                    val encExtras = mapOf<String, Any>(
                        "isEncrypted" to true,
                        "encVersion" to com.example.security.KlyroMediaCrypto.ENC_VERSION,
                        "encMime" to enc.encMime,
                        "encFileName" to enc.encFileName,
                        "encSize" to enc.encSize,
                        "encKeys" to enc.encKeys
                    )
                    repository.sendVideoMessage(
                        conversation = conversation,
                        me = me,
                        videoUrl = enc.url,
                        videoMime = enc.encMime,
                        durationMs = enc.durationMs,
                        caption = caption,
                        replyTo = replyTo,
                        encryptionExtras = encExtras
                    ).onFailure {
                        showToast(friendlyFirestoreMessage(it, "conversations/${conversation.id}/messages"))
                    }
                }
                .onFailure { err ->
                    showToast(err.message ?: "Could not encrypt & upload video.")
                }
            _isSendingMedia.value = false
        }
    }

    fun sendFile(
        context: Context,
        uri: Uri,
        conversation: Conversation,
        me: UserProfile,
        replyTo: ReplyTarget? = null
    ) {
        viewModelScope.launch {
            _isSendingMedia.value = true
            showToast("Encrypting & uploading file…")
            val memberKeys = repository.getE2eeDevicesForUsernames(
                listOf(conversation.usernameA, conversation.usernameB)
            )
            FreeCloudVideoService.uploadEncryptedFile(
                context = context,
                uri = uri,
                chatId = conversation.id,
                myUid = me.userId,
                memberDeviceKeys = memberKeys
            )
                .onSuccess { enc ->
                    val encExtras = mapOf<String, Any>(
                        "isEncrypted" to true,
                        "encVersion" to com.example.security.KlyroMediaCrypto.ENC_VERSION,
                        "encMime" to enc.encMime,
                        "encFileName" to enc.encFileName,
                        "encSize" to enc.encSize,
                        "encKeys" to enc.encKeys
                    )
                    repository.sendFileMessage(
                        conversation = conversation,
                        me = me,
                        fileUrl = enc.url,
                        fileName = enc.encFileName,
                        fileMime = enc.encMime,
                        fileSize = enc.encSize,
                        encryptionExtras = encExtras,
                        replyTo = replyTo
                    ).onFailure {
                        showToast(friendlyFirestoreMessage(it, "conversations/${conversation.id}/messages"))
                    }
                }
                .onFailure { err ->
                    showToast(err.message ?: "Could not encrypt & upload file.")
                }
            _isSendingMedia.value = false
        }
    }

    fun toggleReaction(conversationId: String, message: ChatMessage, emoji: String) {
        viewModelScope.launch {
            repository.toggleReaction(conversationId, message, emoji)
                .onFailure { showToast(friendlyFirestoreMessage(it)) }
        }
    }

    fun editMessage(conversationId: String, messageId: String, newText: String) {
        viewModelScope.launch {
            repository.editMessage(conversationId, messageId, newText)
                .onFailure { showToast(friendlyFirestoreMessage(it)) }
        }
    }

    fun deleteMessage(conversationId: String, messageId: String) {
        viewModelScope.launch {
            if (voiceNoteManager.playbackState.value.activeMessageId == messageId) {
                voiceNoteManager.stopPlayback()
            }
            repository.deleteMessage(conversationId, messageId)
                .onFailure { showToast(friendlyFirestoreMessage(it)) }
        }
    }

    // --- Group Chats ---
    fun openGroup(groupId: String) {
        _activeConversationId.value = null
        _activeGroupId.value = groupId
        _groupPageLimit.value = 45L
        ActiveChatTracker.setOpenConversation(groupId)
        ensureDraftLoaded("grp_$groupId")
        cancelVoiceNote()
        viewModelScope.launch { groupsRepository.clearUnread(groupId) }
    }

    fun closeGroup() {
        _activeGroupId.value?.let { gid ->
            viewModelScope.launch { groupsRepository.setTyping(gid, false) }
        }
        _activeGroupId.value = null
        ActiveChatTracker.setOpenConversation(null)
        cancelVoiceNote()
        voiceNoteManager.stopPlayback()
    }

    fun loadOlderGroupMessages() {
        _groupPageLimit.value = (_groupPageLimit.value + 40L).coerceAtMost(400L)
    }

    fun onGroupTypingChanged(groupId: String, hasText: Boolean) {
        groupTypingDebounceJob?.cancel()
        if (!hasText) {
            if (lastGroupTypingActive) {
                lastGroupTypingActive = false
                lastGroupTypingSentAtMs = 0L
                viewModelScope.launch { groupsRepository.setTyping(groupId, false) }
            }
            return
        }
        val now = System.currentTimeMillis()
        val shouldPing = !lastGroupTypingActive || (now - lastGroupTypingSentAtMs) >= 3_000L
        if (shouldPing) {
            lastGroupTypingActive = true
            lastGroupTypingSentAtMs = now
            viewModelScope.launch { groupsRepository.setTyping(groupId, true) }
        }
        groupTypingDebounceJob = viewModelScope.launch {
            delay(4_500L)
            lastGroupTypingActive = false
            lastGroupTypingSentAtMs = 0L
            groupsRepository.setTyping(groupId, false)
        }
    }

    fun markVisibleGroupMessagesRead(groupId: String, messages: List<ChatMessage>) {
        if (messages.isEmpty()) return
        viewModelScope.launch {
            groupsRepository.markGroupMessagesRead(groupId, messages)
            groupsRepository.clearUnread(groupId)
        }
    }

    fun createGroup(
        me: UserProfile,
        name: String,
        photoUrl: String?,
        members: List<DirectoryEntry>,
        onCreated: (String) -> Unit
    ) {
        viewModelScope.launch {
            groupsRepository.createGroup(me, name, photoUrl, members)
                .onSuccess { groupId ->
                    showToast("Group \"$name\" created!")
                    onCreated(groupId)
                }
                .onFailure { showToast(friendlyFirestoreMessage(it, "groups")) }
        }
    }

    fun updateGroupInfo(groupId: String, name: String, photoUrl: String?, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            groupsRepository.updateGroupInfo(groupId, name, photoUrl)
                .onSuccess {
                    showToast("Group updated.")
                    onDone()
                }
                .onFailure { showToast(friendlyFirestoreMessage(it, "groups/$groupId")) }
        }
    }

    fun addGroupMember(group: GroupChat, entry: DirectoryEntry) {
        viewModelScope.launch {
            groupsRepository.addMember(group, entry)
                .onSuccess { showToast("Added @${entry.username} to ${group.name}.") }
                .onFailure { showToast(friendlyFirestoreMessage(it, "groups/${group.id}")) }
        }
    }

    fun removeGroupMember(group: GroupChat, memberUid: String, displayName: String) {
        viewModelScope.launch {
            groupsRepository.removeMember(group, memberUid)
                .onSuccess { showToast("Removed $displayName.") }
                .onFailure { showToast(friendlyFirestoreMessage(it, "groups/${group.id}")) }
        }
    }

    fun leaveGroup(group: GroupChat, onLeft: () -> Unit) {
        viewModelScope.launch {
            groupsRepository.leaveGroup(group)
                .onSuccess {
                    showToast("Left ${group.name}.")
                    if (_activeGroupId.value == group.id) closeGroup()
                    onLeft()
                }
                .onFailure { showToast(friendlyFirestoreMessage(it, "groups/${group.id}")) }
        }
    }

    fun sendGroupText(group: GroupChat, me: UserProfile, text: String, replyTo: ReplyTarget? = null) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            groupsRepository.sendGroupMessage(
                group = group,
                me = me,
                type = MessageType.TEXT,
                preview = clean.take(160),
                extraFields = mapOf("text" to clean),
                replyTo = replyTo
            ).onFailure { showToast(friendlyFirestoreMessage(it, "groups/${group.id}/messages")) }
        }
    }

    fun sendGroupPhoto(
        context: Context,
        uri: Uri,
        group: GroupChat,
        me: UserProfile,
        caption: String?,
        replyTo: ReplyTarget? = null
    ) {
        viewModelScope.launch {
            _isSendingMedia.value = true
            val memberKeys = repository.getE2eeDevicesForUsernames(
                group.members.values.mapNotNull { it["username"] as? String }
            )
            FreeCloudImageService.uploadEncryptedPhoto(
                context = context,
                uri = uri,
                chatId = group.id,
                myUid = me.userId,
                memberDeviceKeys = memberKeys
            )
                .onSuccess { enc ->
                    val extra = buildMap<String, Any> {
                        enc.url?.let { put("imageUrl", it) }
                        enc.fallbackBase64?.let { put("imageBase64", it) }
                        put("imageMime", "application/octet-stream")
                        put("isEncrypted", true)
                        put("encVersion", com.example.security.KlyroMediaCrypto.ENC_VERSION)
                        put("encMime", enc.encMime)
                        put("encFileName", enc.encFileName)
                        put("encSize", enc.encSize)
                        put("encKeys", enc.encKeys)
                        caption?.trim()?.takeIf { it.isNotEmpty() }?.let { put("text", it.take(2000)) }
                    }
                    groupsRepository.sendGroupMessage(
                        group = group,
                        me = me,
                        type = MessageType.IMAGE,
                        preview = caption?.trim()?.takeIf { it.isNotEmpty() }?.let { "Photo: $it" } ?: "Photo",
                        extraFields = extra,
                        replyTo = replyTo
                    ).onFailure { showToast(friendlyFirestoreMessage(it, "groups/${group.id}/messages")) }
                }
                .onFailure { showToast(it.message ?: "Could not encrypt & upload photo.") }
            _isSendingMedia.value = false
        }
    }

    fun sendGroupVideo(
        context: Context,
        uri: Uri,
        group: GroupChat,
        me: UserProfile,
        caption: String?,
        replyTo: ReplyTarget? = null
    ) {
        viewModelScope.launch {
            _isSendingMedia.value = true
            showToast("Encrypting & uploading video…")
            val memberKeys = repository.getE2eeDevicesForUsernames(
                group.members.values.mapNotNull { it["username"] as? String }
            )
            FreeCloudVideoService.uploadEncryptedVideo(
                context = context,
                uri = uri,
                chatId = group.id,
                myUid = me.userId,
                memberDeviceKeys = memberKeys
            )
                .onSuccess { enc ->
                    val extra = buildMap<String, Any> {
                        put("videoUrl", enc.url)
                        put("videoMime", enc.encMime)
                        put("videoDurationMs", enc.durationMs.coerceIn(0L, 600_000L))
                        put("isEncrypted", true)
                        put("encVersion", com.example.security.KlyroMediaCrypto.ENC_VERSION)
                        put("encMime", enc.encMime)
                        put("encFileName", enc.encFileName)
                        put("encSize", enc.encSize)
                        put("encKeys", enc.encKeys)
                        caption?.trim()?.takeIf { it.isNotEmpty() }?.let { put("text", it.take(2000)) }
                    }
                    groupsRepository.sendGroupMessage(
                        group = group,
                        me = me,
                        type = MessageType.VIDEO,
                        preview = caption?.trim()?.takeIf { it.isNotEmpty() }?.let { "Video: $it" } ?: "Video",
                        extraFields = extra,
                        replyTo = replyTo
                    ).onFailure { showToast(friendlyFirestoreMessage(it, "groups/${group.id}/messages")) }
                }
                .onFailure { showToast(it.message ?: "Could not encrypt & upload video.") }
            _isSendingMedia.value = false
        }
    }

    fun sendGroupFile(
        context: Context,
        uri: Uri,
        group: GroupChat,
        me: UserProfile,
        replyTo: ReplyTarget? = null
    ) {
        viewModelScope.launch {
            _isSendingMedia.value = true
            showToast("Encrypting & uploading file…")
            val memberKeys = repository.getE2eeDevicesForUsernames(
                group.members.values.mapNotNull { it["username"] as? String }
            )
            FreeCloudVideoService.uploadEncryptedFile(
                context = context,
                uri = uri,
                chatId = group.id,
                myUid = me.userId,
                memberDeviceKeys = memberKeys
            )
                .onSuccess { enc ->
                    val extra = buildMap<String, Any> {
                        put("fileUrl", enc.url)
                        put("fileName", enc.encFileName)
                        put("fileMime", enc.encMime)
                        put("fileSize", enc.encSize)
                        put("isEncrypted", true)
                        put("encVersion", com.example.security.KlyroMediaCrypto.ENC_VERSION)
                        put("encMime", enc.encMime)
                        put("encFileName", enc.encFileName)
                        put("encSize", enc.encSize)
                        put("encKeys", enc.encKeys)
                    }
                    groupsRepository.sendGroupMessage(
                        group = group,
                        me = me,
                        type = MessageType.FILE,
                        preview = "File: ${enc.encFileName.take(100)}",
                        extraFields = extra,
                        replyTo = replyTo
                    ).onFailure { showToast(friendlyFirestoreMessage(it, "groups/${group.id}/messages")) }
                }
                .onFailure { showToast(it.message ?: "Could not encrypt & upload file.") }
            _isSendingMedia.value = false
        }
    }

    fun sendGroupVoicePreview(
        context: Context,
        group: GroupChat,
        me: UserProfile,
        replyTo: ReplyTarget? = null
    ) {
        val current = _voiceDraft.value as? VoiceDraftState.Preview ?: return
        val note = current.note
        viewModelScope.launch {
            _isSendingMedia.value = true
            voiceNoteManager.stopPlayback()
            val plainBytes = runCatching { android.util.Base64.decode(note.base64, android.util.Base64.DEFAULT) }
                .getOrNull()
            if (plainBytes == null) {
                showToast("Could not prepare voice note.")
                _isSendingMedia.value = false
                return@launch
            }
            val memberKeys = repository.getE2eeDevicesForUsernames(
                group.members.values.mapNotNull { it["username"] as? String }
            )
            val cek = com.example.security.KlyroMediaCrypto.generateContentKey()
            val encBytes = com.example.security.KlyroMediaCrypto.encryptBytes(plainBytes, cek)
            val encB64 = android.util.Base64.encodeToString(encBytes, android.util.Base64.NO_WRAP)
            val encKeys = com.example.security.KlyroMediaCrypto.wrapContentKeyForDevices(
                context = context,
                chatId = group.id,
                cek = cek,
                myUid = me.userId,
                peerDevicePublicKeys = memberKeys
            )
            val extra = mapOf<String, Any>(
                "audioBase64" to encB64,
                "audioDurationMs" to note.durationMs.coerceIn(0L, 180_000L),
                "waveform" to note.waveform.take(64).map { it.coerceIn(0.05, 1.0) },
                "isEncrypted" to true,
                "encVersion" to com.example.security.KlyroMediaCrypto.ENC_VERSION,
                "encMime" to "audio/mp4",
                "encFileName" to "voice_note.m4a",
                "encSize" to plainBytes.size.toLong(),
                "encKeys" to encKeys
            )
            groupsRepository.sendGroupMessage(
                group = group,
                me = me,
                type = MessageType.VOICE,
                preview = "Voice note (${ChatHelpers.formatDuration(note.durationMs)})",
                extraFields = extra,
                replyTo = replyTo
            ).onSuccess {
                note.file.delete()
                _voiceDraft.value = VoiceDraftState.Idle
            }.onFailure { showToast(friendlyFirestoreMessage(it)) }
            _isSendingMedia.value = false
        }
    }

    fun toggleGroupReaction(groupId: String, message: ChatMessage, emoji: String) {
        viewModelScope.launch {
            groupsRepository.toggleReaction(groupId, message, emoji)
                .onFailure { showToast(friendlyFirestoreMessage(it)) }
        }
    }

    fun editGroupMessage(groupId: String, messageId: String, newText: String) {
        viewModelScope.launch {
            groupsRepository.editGroupMessage(groupId, messageId, newText)
                .onFailure { showToast(friendlyFirestoreMessage(it)) }
        }
    }

    fun deleteGroupMessage(groupId: String, messageId: String) {
        viewModelScope.launch {
            if (voiceNoteManager.playbackState.value.activeMessageId == messageId) {
                voiceNoteManager.stopPlayback()
            }
            groupsRepository.softDeleteGroupMessage(groupId, messageId)
                .onFailure { showToast(friendlyFirestoreMessage(it)) }
        }
    }

    // --- Call logs ---
    fun deleteCallLog(logId: String) {
        viewModelScope.launch {
            callLogRepository.deleteCallLog(logId)
        }
    }

    // --- Stories ---
    fun postTextStory(me: UserProfile, text: String, bgColorHex: String, onDone: () -> Unit) {
        if (text.isBlank()) return
        viewModelScope.launch {
            _isPublishingStory.value = true
            repository.createStory(
                me = me,
                mediaType = StoryMediaType.TEXT,
                text = text,
                bgColorHex = bgColorHex
            ).onSuccess {
                showToast("Story posted (mutual friends only, 24h)!")
                onDone()
            }.onFailure {
                showToast(friendlyFirestoreMessage(it, "stories"))
            }
            _isPublishingStory.value = false
        }
    }

    fun postImageStory(context: Context, me: UserProfile, uri: Uri, caption: String?, onDone: () -> Unit) {
        viewModelScope.launch {
            _isPublishingStory.value = true
            FreeCloudImageService.uploadImage(context, uri)
                .onSuccess { uploaded ->
                    val res = when (uploaded) {
                        is UploadedPhoto.CloudUrl -> repository.createStory(
                            me = me,
                            mediaType = StoryMediaType.IMAGE,
                            text = caption,
                            imageUrl = uploaded.url
                        )
                        is UploadedPhoto.FirestoreFallback -> repository.createStory(
                            me = me,
                            mediaType = StoryMediaType.IMAGE,
                            text = caption,
                            imageBase64 = uploaded.base64
                        )
                    }
                    res.onSuccess {
                        showToast("Photo story posted!")
                        onDone()
                    }.onFailure {
                        showToast(friendlyFirestoreMessage(it, "stories"))
                    }
                }
                .onFailure { err ->
                    showToast(err.message ?: "Could not upload story photo.")
                }
            _isPublishingStory.value = false
        }
    }

    fun postVideoStory(context: Context, me: UserProfile, uri: Uri, caption: String?, onDone: () -> Unit) {
        viewModelScope.launch {
            _isPublishingStory.value = true
            showToast("Uploading video story…")
            FreeCloudVideoService.uploadVideo(context, uri)
                .onSuccess { uploaded ->
                    repository.createStory(
                        me = me,
                        mediaType = StoryMediaType.VIDEO,
                        text = caption,
                        videoUrl = uploaded.url
                    ).onSuccess {
                        showToast("Video story posted!")
                        onDone()
                    }.onFailure {
                        showToast(friendlyFirestoreMessage(it, "stories"))
                    }
                }
                .onFailure { err ->
                    showToast(err.message ?: "Could not upload video story.")
                }
            _isPublishingStory.value = false
        }
    }

    fun markStoryViewed(story: Story) {
        viewModelScope.launch { repository.markStoryViewed(story) }
    }

    fun deleteStory(storyId: String, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repository.deleteStory(storyId)
                .onSuccess {
                    showToast("Story deleted.")
                    onDone()
                }
                .onFailure { showToast(friendlyFirestoreMessage(it, "stories/$storyId")) }
        }
    }

    // --- Voice Notes ---
    fun startVoiceRecording() {
        voiceNoteManager.startRecording()
            .onSuccess {
                val bars = mutableListOf<Double>()
                _voiceDraft.value = VoiceDraftState.Recording(0L, emptyList())
                recordTickerJob?.cancel()
                recordTickerJob = viewModelScope.launch {
                    while (voiceNoteManager.isRecording) {
                        val amp = voiceNoteManager.sampleAmplitude()
                        bars.add(amp)
                        if (bars.size > 34) bars.removeAt(0)
                        val elapsed = voiceNoteManager.recordingElapsedMs()
                        _voiceDraft.value = VoiceDraftState.Recording(elapsed, bars.toList())
                        if (elapsed >= 88_000L) {
                            stopVoiceRecordingToPreview()
                            break
                        }
                        delay(110L)
                    }
                }
            }
            .onFailure { err ->
                showToast(err.message ?: "Unable to start microphone.")
                _voiceDraft.value = VoiceDraftState.Idle
            }
    }

    fun stopVoiceRecordingToPreview() {
        recordTickerJob?.cancel()
        recordTickerJob = null
        voiceNoteManager.stopAndBuildNote()
            .onSuccess { note -> _voiceDraft.value = VoiceDraftState.Preview(note) }
            .onFailure { err ->
                showToast(err.message ?: "Recording cancelled.")
                _voiceDraft.value = VoiceDraftState.Idle
            }
    }

    fun cancelVoiceNote() {
        recordTickerJob?.cancel()
        recordTickerJob = null
        val current = _voiceDraft.value
        if (current is VoiceDraftState.Preview) current.note.file.delete()
        voiceNoteManager.cancelRecording()
        if (voiceNoteManager.playbackState.value.activeMessageId == PREVIEW_PLAY_KEY) {
            voiceNoteManager.stopPlayback()
        }
        _voiceDraft.value = VoiceDraftState.Idle
    }

    fun toggleVoicePreview() {
        val current = _voiceDraft.value as? VoiceDraftState.Preview ?: return
        voiceNoteManager.togglePreviewFile(PREVIEW_PLAY_KEY, current.note.file, current.note.durationMs)
    }

    fun sendVoicePreview(
        context: Context,
        conversation: Conversation,
        me: UserProfile,
        replyTo: ReplyTarget? = null
    ) {
        val current = _voiceDraft.value as? VoiceDraftState.Preview ?: return
        val note = current.note
        viewModelScope.launch {
            _isSendingMedia.value = true
            voiceNoteManager.stopPlayback()
            val plainBytes = runCatching { android.util.Base64.decode(note.base64, android.util.Base64.DEFAULT) }
                .getOrNull()
            if (plainBytes == null) {
                showToast("Could not prepare voice note.")
                _isSendingMedia.value = false
                return@launch
            }
            val memberKeys = repository.getE2eeDevicesForUsernames(
                listOf(conversation.usernameA, conversation.usernameB)
            )
            val cek = com.example.security.KlyroMediaCrypto.generateContentKey()
            val encBytes = com.example.security.KlyroMediaCrypto.encryptBytes(plainBytes, cek)
            val encB64 = android.util.Base64.encodeToString(encBytes, android.util.Base64.NO_WRAP)
            val encKeys = com.example.security.KlyroMediaCrypto.wrapContentKeyForDevices(
                context = context,
                chatId = conversation.id,
                cek = cek,
                myUid = me.userId,
                peerDevicePublicKeys = memberKeys
            )
            val encExtras = mapOf<String, Any>(
                "isEncrypted" to true,
                "encVersion" to com.example.security.KlyroMediaCrypto.ENC_VERSION,
                "encMime" to "audio/mp4",
                "encFileName" to "voice_note.m4a",
                "encSize" to plainBytes.size.toLong(),
                "encKeys" to encKeys
            )
            repository.sendVoiceMessage(
                conversation = conversation,
                me = me,
                audioBase64 = encB64,
                durationMs = note.durationMs,
                waveform = note.waveform,
                replyTo = replyTo,
                encryptionExtras = encExtras
            ).onSuccess {
                note.file.delete()
                _voiceDraft.value = VoiceDraftState.Idle
            }.onFailure { err ->
                showToast(friendlyFirestoreMessage(err))
            }
            _isSendingMedia.value = false
        }
    }

    fun toggleVoicePlay(context: Context, chatId: String, message: ChatMessage) {
        val audio = message.audioBase64 ?: return
        if (!message.isEncrypted) {
            voiceNoteManager.togglePlay(message.id, audio, message.audioDurationMs ?: 0L)
            return
        }
        val myUid = Firebase.auth.currentUser?.uid ?: return
        viewModelScope.launch {
            val plain = FreeCloudImageService.downloadAndDecryptBytes(
                context = context,
                source = audio,
                chatId = chatId,
                myUid = myUid,
                encKeys = message.encKeys,
                maxBytes = 2 * 1024 * 1024
            )
            if (plain != null) {
                voiceNoteManager.togglePlayBytes(message.id, plain, message.audioDurationMs ?: 0L)
            } else {
                showToast("Unable to decrypt voice note on this device.")
            }
        }
    }

    fun seekVoice(messageId: String, fraction: Float) {
        if (voiceNoteManager.playbackState.value.activeMessageId == messageId) {
            voiceNoteManager.seekTo(fraction)
        }
    }

    // --- Lightboxes, profile modal & toast ---
    fun openLightbox(source: String) {
        _lightboxPayload.value = LightboxPayload(source = source)
    }
    fun openProfilePhotoLightbox(source: String) {
        _lightboxPayload.value = LightboxPayload(source = source, isProfilePhoto = true)
    }
    fun openEncryptedLightbox(
        source: String,
        chatId: String,
        encKeys: Map<String, Map<String, String>>
    ) {
        _lightboxPayload.value = LightboxPayload(
            source = source,
            chatId = chatId,
            isEncrypted = true,
            encKeys = encKeys
        )
    }
    fun closeLightbox() { _lightboxPayload.value = null }
    fun openVideoLightbox(url: String) { _lightboxVideoUrl.value = url }
    fun closeVideoLightbox() { _lightboxVideoUrl.value = null }
    fun viewProfile(profile: ViewedUserProfile) { _viewedProfile.value = profile }
    fun closeViewedProfile() { _viewedProfile.value = null }
    fun showToast(message: String) { _toastMessage.value = message }
    fun clearToast() { _toastMessage.value = null }

    fun prepareForSignOut() {
        recordTickerJob?.cancel()
        playbackTickerJob?.cancel()
        presenceHeartbeatJob?.cancel()
        clockTickerJob?.cancel()
        typingDebounceJob?.cancel()
        groupTypingDebounceJob?.cancel()
        dmMessageCache.clear()
        groupMessageCache.clear()
        ActiveChatTracker.setOpenConversation(null)
        viewModelScope.launch { repository.setPresence(false) }
        voiceNoteManager.release()
    }

    override fun onCleared() {
        recordTickerJob?.cancel()
        playbackTickerJob?.cancel()
        presenceHeartbeatJob?.cancel()
        clockTickerJob?.cancel()
        typingDebounceJob?.cancel()
        groupTypingDebounceJob?.cancel()
        ActiveChatTracker.setOpenConversation(null)
        voiceNoteManager.release()
        super.onCleared()
    }

    companion object {
        const val PREVIEW_PLAY_KEY = "__voice_preview__"
    }
}
