package com.example.call

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import com.example.R
import com.example.data.repository.CallLogRepository
import com.example.model.CallType
import com.example.model.ChatHelpers
import com.example.model.Conversation
import com.example.model.UserProfile
import com.example.notifications.WyzeSoundEngine
import com.google.firebase.firestore.DocumentChange
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.audio.JavaAudioDeviceModule
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Peer-to-peer WebRTC voice call manager signaled via Cloud Firestore.
 * Uses free public STUN + OpenRelay TURN servers and Unified Plan SDP for
 * seamless Android <-> Windows PC interoperability.
 */
class VoiceCallManager(
    context: Context,
    private val myUid: String,
    private val callLogRepository: CallLogRepository,
    private val onToast: (String) -> Unit
) {
    private val appContext = context.applicationContext
    private val db: FirebaseFirestore = FirebaseFirestore.getInstance(
        appContext.getString(R.string.firestore_database_id)
    )
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _callState = MutableStateFlow(CallUiState())
    val callState: StateFlow<CallUiState> = _callState.asStateFlow()

    private var factory: PeerConnectionFactory? = null
    private var audioDeviceModule: JavaAudioDeviceModule? = null
    private var peerConnection: PeerConnection? = null
    private var audioSource: AudioSource? = null
    private var localAudioTrack: AudioTrack? = null

    private var incomingListListener: ListenerRegistration? = null
    private var activeCallListener: ListenerRegistration? = null
    private var remoteCandListener: ListenerRegistration? = null

    private var pendingIncomingDoc: VoiceCallDoc? = null
    private var activeCallMeta: CallMeta? = null
    private var loggedCallId: String? = null
    private var ringtoneEnabled: Boolean = true

    private val pendingIceCandidates = CopyOnWriteArrayList<IceCandidate>()
    private val pendingLocalCandidates = CopyOnWriteArrayList<Pair<String, HashMap<String, Any>>>()
    private val addedCandidateIds = ConcurrentHashMap.newKeySet<String>()
    @Volatile
    private var remoteDescriptionSet = false
    @Volatile
    private var callDocCreated = false

    private var durationJob: Job? = null
    private var timeoutJob: Job? = null
    private var resetJob: Job? = null
    private var previousAudioMode: Int = AudioManager.MODE_NORMAL

    private data class CallMeta(
        val callId: String,
        val participantUids: List<String>,
        val callerId: String,
        val calleeId: String,
        val callerDisplayName: String,
        val calleeDisplayName: String,
        val callerUsername: String,
        val calleeUsername: String,
        val callerInitials: String,
        val calleeInitials: String,
        val callerPhotoUrl: String?,
        val calleePhotoUrl: String?,
        val callType: CallType
    )

    companion object {
        private val webrtcInitialized = AtomicBoolean(false)
        private const val STALE_RING_MS = 120_000L
        private const val OUTGOING_TIMEOUT_MS = 45_000L
        private const val CONNECTING_TIMEOUT_MS = 30_000L
        private const val CLEANUP_DELAY_MS = 2_500L
        private val ICE_SERVERS = listOf(
            PeerConnection.IceServer.builder(
                listOf("stun:stun.l.google.com:19302", "stun:stun1.l.google.com:19302")
            ).createIceServer(),
            PeerConnection.IceServer.builder(
                listOf("stun:stun2.l.google.com:19302", "stun:openrelay.metered.ca:80")
            ).createIceServer(),
            PeerConnection.IceServer.builder("turn:openrelay.metered.ca:80")
                .setUsername("openrelayproject")
                .setPassword("openrelayproject")
                .createIceServer(),
            PeerConnection.IceServer.builder("turn:openrelay.metered.ca:443")
                .setUsername("openrelayproject")
                .setPassword("openrelayproject")
                .createIceServer(),
            PeerConnection.IceServer.builder("turn:openrelay.metered.ca:443?transport=tcp")
                .setUsername("openrelayproject")
                .setPassword("openrelayproject")
                .createIceServer()
        )
    }

    fun setCallRingtoneEnabled(enabled: Boolean) {
        ringtoneEnabled = enabled
        if (!enabled) WyzeSoundEngine.stopIncomingCallRingtone()
    }

    fun startListening() {
        if (incomingListListener != null) return
        incomingListListener = db.collection("calls")
            .whereArrayContains("participantUids", myUid)
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    if (error.code == com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                        onToast("Call listener permission denied. Please update app or retry.")
                    }
                    return@addSnapshotListener
                }
                if (snap == null) return@addSnapshotListener
                val now = System.currentTimeMillis()
                var freshestIncoming: VoiceCallDoc? = null
                for (doc in snap.documents) {
                    val call = doc.toObject(VoiceCallDoc::class.java) ?: continue
                    val createdMs = call.createdAt?.toDate()?.time ?: 0L
                    val isFresh = createdMs == 0L || (now - createdMs) <= STALE_RING_MS
                    if (call.status == "RINGING" && call.calleeId == myUid && isFresh) {
                        val bestMs = freshestIncoming?.createdAt?.toDate()?.time ?: 0L
                        if (freshestIncoming == null || createdMs > bestMs) {
                            freshestIncoming = call
                        }
                    }
                }

                val current = _callState.value
                if (freshestIncoming != null && current.phase == CallPhase.IDLE) {
                    pendingIncomingDoc = freshestIncoming
                    activeCallMeta = CallMeta(
                        callId = freshestIncoming.id,
                        participantUids = freshestIncoming.participantUids,
                        callerId = freshestIncoming.callerId,
                        calleeId = freshestIncoming.calleeId,
                        callerDisplayName = freshestIncoming.callerDisplayName,
                        calleeDisplayName = freshestIncoming.calleeDisplayName,
                        callerUsername = freshestIncoming.callerUsername,
                        calleeUsername = freshestIncoming.calleeUsername,
                        callerInitials = freshestIncoming.callerInitials,
                        calleeInitials = freshestIncoming.calleeInitials,
                        callerPhotoUrl = freshestIncoming.callerPhotoUrl,
                        calleePhotoUrl = freshestIncoming.calleePhotoUrl,
                        callType = CallType.AUDIO
                    )
                    _callState.value = CallUiState(
                        phase = CallPhase.INCOMING,
                        callId = freshestIncoming.id,
                        isCaller = false,
                        peerUid = freshestIncoming.callerId,
                        peerDisplayName = freshestIncoming.callerDisplayName,
                        peerUsername = freshestIncoming.callerUsername,
                        peerInitials = freshestIncoming.callerInitials,
                        peerPhotoUrl = freshestIncoming.callerPhotoUrl
                    )
                    WyzeSoundEngine.startIncomingCallRingtone(appContext, ringtoneEnabled)
                    watchCallDoc(freshestIncoming.id, isCaller = false)
                }
            }
    }

    private fun ensureFactory(): PeerConnectionFactory {
        factory?.let { return it }
        if (webrtcInitialized.compareAndSet(false, true)) {
            PeerConnectionFactory.initialize(
                PeerConnectionFactory.InitializationOptions.builder(appContext)
                    .createInitializationOptions()
            )
        }
        val adm = JavaAudioDeviceModule.builder(appContext)
            .setUseHardwareAcousticEchoCanceler(true)
            .setUseHardwareNoiseSuppressor(true)
            .createAudioDeviceModule()
        audioDeviceModule = adm
        val created = PeerConnectionFactory.builder()
            .setAudioDeviceModule(adm)
            .createPeerConnectionFactory()
        factory = created
        return created
    }

    private fun audioOnlyConstraints(): MediaConstraints = MediaConstraints().apply {
        mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
        mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "false"))
    }

    private fun createLocalAudioTrack(pcf: PeerConnectionFactory): AudioTrack {
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("googAutoGainControl", "true"))
        }
        val source = pcf.createAudioSource(constraints)
        audioSource = source
        val track = pcf.createAudioTrack("wyze_audio_0", source)
        track.setEnabled(true)
        localAudioTrack = track
        return track
    }

    private fun createPeerConnection(
        pcf: PeerConnectionFactory,
        callId: String,
        participantUids: List<String>,
        isCaller: Boolean
    ): PeerConnection? {
        val config = PeerConnection.RTCConfiguration(ICE_SERVERS).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
            iceCandidatePoolSize = 4
        }
        val myCandCollection = if (isCaller) "callerCandidates" else "calleeCandidates"

        return pcf.createPeerConnection(
            config,
            object : PeerConnection.Observer {
                override fun onSignalingChange(state: PeerConnection.SignalingState?) = Unit
                override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
                    scope.launch {
                        if (_callState.value.callId != callId) return@launch
                        when (state) {
                            PeerConnection.IceConnectionState.CONNECTED,
                            PeerConnection.IceConnectionState.COMPLETED -> markCallConnected()
                            PeerConnection.IceConnectionState.FAILED -> {
                                val phase = _callState.value.phase
                                if (phase == CallPhase.CONNECTED || phase == CallPhase.CONNECTING) {
                                    endCurrentCall("Call disconnected")
                                }
                            }
                            else -> Unit
                        }
                    }
                }
                override fun onConnectionChange(newState: PeerConnection.PeerConnectionState?) {
                    scope.launch {
                        if (_callState.value.callId != callId) return@launch
                        when (newState) {
                            PeerConnection.PeerConnectionState.CONNECTED -> markCallConnected()
                            PeerConnection.PeerConnectionState.FAILED -> {
                                val phase = _callState.value.phase
                                if (phase == CallPhase.CONNECTED || phase == CallPhase.CONNECTING) {
                                    endCurrentCall("Call disconnected")
                                }
                            }
                            else -> Unit
                        }
                    }
                }
                override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
                override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) = Unit
                override fun onIceCandidate(candidate: IceCandidate?) {
                    if (candidate == null || candidate.sdp.isBlank()) return
                    val candId = "c_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
                    val data = hashMapOf<String, Any>(
                        "participantUids" to participantUids,
                        "senderId" to myUid,
                        "candidate" to candidate.sdp,
                        "sdpMLineIndex" to candidate.sdpMLineIndex,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                    if (!candidate.sdpMid.isNullOrEmpty()) {
                        data["sdpMid"] = candidate.sdpMid
                    }
                    if (!callDocCreated) {
                        pendingLocalCandidates.add(candId to data)
                        return
                    }
                    db.collection("calls").document(callId)
                        .collection(myCandCollection).document(candId)
                        .set(data)
                }
                override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) = Unit
                override fun onAddStream(stream: MediaStream?) = Unit
                override fun onRemoveStream(stream: MediaStream?) = Unit
                override fun onDataChannel(dc: DataChannel?) = Unit
                override fun onRenegotiationNeeded() = Unit
                override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {
                    receiver?.track()?.setEnabled(true)
                }
            }
        )
    }

    private fun markCallConnected() {
        WyzeSoundEngine.stopIncomingCallRingtone()
        timeoutJob?.cancel()
        timeoutJob = null
        if (_callState.value.phase != CallPhase.CONNECTED) {
            _callState.value = _callState.value.copy(phase = CallPhase.CONNECTED)
            startDurationTimer()
        }
    }

    private fun flushPendingLocalCandidates(callId: String, isCaller: Boolean) {
        val myCandCollection = if (isCaller) "callerCandidates" else "calleeCandidates"
        val queued = pendingLocalCandidates.toList()
        pendingLocalCandidates.clear()
        for ((candId, data) in queued) {
            db.collection("calls").document(callId)
                .collection(myCandCollection).document(candId)
                .set(data)
        }
    }

    private fun startConnectingTimeout(callId: String) {
        timeoutJob?.cancel()
        timeoutJob = scope.launch {
            delay(CONNECTING_TIMEOUT_MS)
            if (_callState.value.callId == callId && _callState.value.phase == CallPhase.CONNECTING) {
                endCurrentCall("Connection failed")
            }
        }
    }

    private fun enterCallAudioMode(speakerOn: Boolean) {
        runCatching {
            previousAudioMode = audioManager.mode
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            applySpeakerRouting(speakerOn)
        }
    }

    private fun applySpeakerRouting(speakerOn: Boolean) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val devices = audioManager.availableCommunicationDevices
                val targetType = if (speakerOn) {
                    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                } else {
                    AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
                }
                val device = devices.firstOrNull { it.type == targetType }
                if (device != null) {
                    audioManager.setCommunicationDevice(device)
                } else if (!speakerOn) {
                    audioManager.clearCommunicationDevice()
                }
            } else {
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = speakerOn
            }
        }
    }

    private fun restoreAudioMode() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                audioManager.clearCommunicationDevice()
            } else {
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = false
            }
            audioManager.mode = previousAudioMode
        }
    }

    private fun startDurationTimer() {
        if (durationJob != null) return
        val startedAt = System.currentTimeMillis()
        durationJob = scope.launch {
            while (_callState.value.phase == CallPhase.CONNECTED) {
                delay(1000L)
                val sec = ((System.currentTimeMillis() - startedAt) / 1000L).coerceAtLeast(0L)
                _callState.value = _callState.value.copy(durationSec = sec)
            }
        }
    }

    private fun recordCallLogOnce(status: String, durationSec: Long) {
        val meta = activeCallMeta ?: return
        if (loggedCallId == meta.callId) return
        loggedCallId = meta.callId
        scope.launch {
            callLogRepository.logCall(
                callId = meta.callId,
                participantUids = meta.participantUids,
                callerId = meta.callerId,
                calleeId = meta.calleeId,
                callerDisplayName = meta.callerDisplayName,
                calleeDisplayName = meta.calleeDisplayName,
                callerUsername = meta.callerUsername,
                calleeUsername = meta.calleeUsername,
                callerInitials = meta.callerInitials,
                calleeInitials = meta.calleeInitials,
                callerPhotoUrl = meta.callerPhotoUrl,
                calleePhotoUrl = meta.calleePhotoUrl,
                callType = meta.callType,
                status = status,
                durationSec = durationSec
            )
        }
    }

    fun startOutgoingCall(
        me: UserProfile,
        conv: Conversation
    ) {
        startOutgoingCallDirect(
            me = me,
            peerUid = conv.peerUid(me.userId),
            peerName = conv.peerDisplayName(me.userId),
            peerUsername = conv.peerUsername(me.userId),
            peerInitials = conv.peerInitials(me.userId),
            peerPhotoUrl = conv.peerPhotoUrl(me.userId)
        )
    }

    fun startOutgoingCallDirect(
        me: UserProfile,
        peerUid: String,
        peerName: String,
        peerUsername: String,
        peerInitials: String,
        peerPhotoUrl: String?
    ) {
        if (_callState.value.phase != CallPhase.IDLE) return
        if (peerUid.isBlank() || peerUid == me.userId) return
        val sortedUids = listOf(me.userId, peerUid).sorted()
        val convId = ChatHelpers.conversationIdFor(me.userId, peerUid)
        val callId = "call_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}"
        val startSpeaker = false
        val callType = CallType.AUDIO

        scope.launch {
            try {
                resetJob?.cancel()
                remoteDescriptionSet = false
                callDocCreated = false
                loggedCallId = null
                pendingIceCandidates.clear()
                pendingLocalCandidates.clear()
                addedCandidateIds.clear()

                activeCallMeta = CallMeta(
                    callId = callId,
                    participantUids = sortedUids,
                    callerId = me.userId,
                    calleeId = peerUid,
                    callerDisplayName = me.displayName.take(50),
                    calleeDisplayName = peerName.take(50),
                    callerUsername = me.username,
                    calleeUsername = peerUsername,
                    callerInitials = me.avatarInitials.ifBlank { "WZ" }.take(3),
                    calleeInitials = peerInitials.ifBlank { "WZ" }.take(3),
                    callerPhotoUrl = me.photoUrl,
                    calleePhotoUrl = peerPhotoUrl,
                    callType = callType
                )

                enterCallAudioMode(speakerOn = startSpeaker)
                val pcf = ensureFactory()
                val pc = createPeerConnection(pcf, callId, sortedUids, isCaller = true)
                    ?: throw IllegalStateException("Could not initialize call engine.")
                peerConnection = pc

                val audioTrack = createLocalAudioTrack(pcf)
                pc.addTrack(audioTrack, listOf("wyze_stream"))

                _callState.value = CallUiState(
                    phase = CallPhase.OUTGOING,
                    callId = callId,
                    isCaller = true,
                    peerUid = peerUid,
                    peerDisplayName = peerName,
                    peerUsername = peerUsername,
                    peerInitials = peerInitials,
                    peerPhotoUrl = peerPhotoUrl,
                    isMuted = false,
                    isSpeakerOn = false
                )

                pc.createOffer(object : SimpleSdpObserver() {
                    override fun onCreateSuccess(sdp: SessionDescription?) {
                        if (sdp == null) return
                        pc.setLocalDescription(object : SimpleSdpObserver() {
                            override fun onSetSuccess() {
                                val data = hashMapOf<String, Any>(
                                    "conversationId" to convId,
                                    "participantUids" to sortedUids,
                                    "callerId" to me.userId,
                                    "calleeId" to peerUid,
                                    "callerDisplayName" to me.displayName.take(50),
                                    "calleeDisplayName" to peerName.take(50),
                                    "callerUsername" to me.username,
                                    "calleeUsername" to peerUsername,
                                    "callerInitials" to me.avatarInitials.ifBlank { "WZ" }.take(3),
                                    "calleeInitials" to peerInitials.ifBlank { "WZ" }.take(3),
                                    "callType" to callType.name,
                                    "status" to "RINGING",
                                    "offerSdp" to sdp.description,
                                    "createdAt" to FieldValue.serverTimestamp(),
                                    "updatedAt" to FieldValue.serverTimestamp()
                                )
                                me.photoUrl?.takeIf { it.isNotBlank() && it.length <= 80000 }?.let {
                                    data["callerPhotoUrl"] = it
                                }
                                peerPhotoUrl?.takeIf { it.isNotBlank() && it.length <= 80000 }?.let {
                                    data["calleePhotoUrl"] = it
                                }

                                db.collection("calls").document(callId).set(data)
                                    .addOnSuccessListener {
                                        if (_callState.value.callId != callId) return@addOnSuccessListener
                                        callDocCreated = true
                                        flushPendingLocalCandidates(callId, isCaller = true)
                                        watchCallDoc(callId, isCaller = true)
                                        watchRemoteCandidates(callId, isCaller = true)
                                        timeoutJob = scope.launch {
                                            delay(OUTGOING_TIMEOUT_MS)
                                            if (_callState.value.callId == callId &&
                                                _callState.value.phase == CallPhase.OUTGOING
                                            ) {
                                                recordCallLogOnce("MISSED", 0L)
                                                updateCallStatus(callId, "MISSED")
                                                cleanupCallDocs(callId)
                                                teardownMediaAndCallListeners()
                                                emitEnded("No answer")
                                            }
                                        }
                                    }
                                    .addOnFailureListener { e ->
                                        teardownMediaAndCallListeners()
                                        onToast(e.message ?: "Could not place call.")
                                        _callState.value = CallUiState()
                                    }
                            }
                            override fun onSetFailure(err: String?) {
                                scope.launch {
                                    teardownMediaAndCallListeners()
                                    onToast("Could not prepare call.")
                                    _callState.value = CallUiState()
                                }
                            }
                        }, sdp)
                    }
                    override fun onCreateFailure(err: String?) {
                        scope.launch {
                            teardownMediaAndCallListeners()
                            onToast("Could not start call.")
                            _callState.value = CallUiState()
                        }
                    }
                }, audioOnlyConstraints())
            } catch (e: Exception) {
                teardownMediaAndCallListeners()
                onToast(e.message ?: "Call failed to start.")
                _callState.value = CallUiState()
            }
        }
    }

    fun acceptIncomingCall() {
        val call = pendingIncomingDoc ?: return
        if (_callState.value.phase != CallPhase.INCOMING) return
        if (call.offerSdp.isBlank()) {
            failAcceptCall(call.id, "Incoming call data is invalid.")
            return
        }
        WyzeSoundEngine.stopIncomingCallRingtone()
        // Transition out of INCOMING immediately so Firestore's latency-compensated
        // snapshot for status="ACCEPTED" never triggers cancellation.
        _callState.value = _callState.value.copy(
            phase = CallPhase.CONNECTING,
            isSpeakerOn = false
        )
        startConnectingTimeout(call.id)

        scope.launch {
            try {
                resetJob?.cancel()
                remoteDescriptionSet = false
                callDocCreated = true
                loggedCallId = null
                pendingIceCandidates.clear()
                pendingLocalCandidates.clear()
                addedCandidateIds.clear()

                enterCallAudioMode(speakerOn = false)
                val pcf = ensureFactory()
                val pc = createPeerConnection(pcf, call.id, call.participantUids, isCaller = false)
                    ?: throw IllegalStateException("Could not initialize call engine.")
                peerConnection = pc

                val audioTrack = createLocalAudioTrack(pcf)
                pc.addTrack(audioTrack, listOf("wyze_stream"))

                watchRemoteCandidates(call.id, isCaller = false)

                val offerDesc = SessionDescription(SessionDescription.Type.OFFER, call.offerSdp)
                pc.setRemoteDescription(object : SimpleSdpObserver() {
                    override fun onSetSuccess() {
                        if (_callState.value.callId != call.id) return
                        remoteDescriptionSet = true
                        flushPendingCandidates()
                        pc.createAnswer(object : SimpleSdpObserver() {
                            override fun onCreateSuccess(answerSdp: SessionDescription?) {
                                if (answerSdp == null || _callState.value.callId != call.id) return
                                pc.setLocalDescription(object : SimpleSdpObserver() {
                                    override fun onSetSuccess() {
                                        if (_callState.value.callId != call.id) return
                                        db.collection("calls").document(call.id)
                                            .update(
                                                mapOf(
                                                    "answerSdp" to answerSdp.description,
                                                    "status" to "ACCEPTED",
                                                    "updatedAt" to FieldValue.serverTimestamp()
                                                )
                                            )
                                            .addOnFailureListener { e ->
                                                scope.launch {
                                                    failAcceptCall(
                                                        call.id,
                                                        e.message ?: "Could not send call answer."
                                                    )
                                                }
                                            }
                                    }
                                    override fun onSetFailure(err: String?) {
                                        scope.launch {
                                            failAcceptCall(
                                                call.id,
                                                err?.takeIf { it.isNotBlank() } ?: "Could not prepare call answer."
                                            )
                                        }
                                    }
                                }, answerSdp)
                            }
                            override fun onCreateFailure(err: String?) {
                                scope.launch {
                                    failAcceptCall(
                                        call.id,
                                        err?.takeIf { it.isNotBlank() } ?: "Could not create call answer."
                                    )
                                }
                            }
                        }, MediaConstraints())
                    }
                    override fun onSetFailure(err: String?) {
                        scope.launch {
                            failAcceptCall(
                                call.id,
                                err?.takeIf { it.isNotBlank() } ?: "Could not read incoming call offer."
                            )
                        }
                    }
                }, offerDesc)
            } catch (e: Exception) {
                failAcceptCall(call.id, e.message ?: "Could not answer call.")
            }
        }
    }

    private fun failAcceptCall(callId: String, message: String) {
        WyzeSoundEngine.stopIncomingCallRingtone()
        recordCallLogOnce("DECLINED", 0L)
        if (callId.isNotBlank()) {
            updateCallStatus(callId, "DECLINED")
            cleanupCallDocs(callId)
        }
        teardownMediaAndCallListeners()
        onToast(message)
        emitEnded("Call failed")
    }

    fun declineIncomingCall() {
        val callId = _callState.value.callId
        WyzeSoundEngine.stopIncomingCallRingtone()
        recordCallLogOnce("DECLINED", 0L)
        if (!callId.isNullOrBlank()) {
            updateCallStatus(callId, "DECLINED")
            cleanupCallDocs(callId)
        }
        teardownMediaAndCallListeners()
        emitEnded("Call declined")
    }

    fun endCurrentCall(reason: String = "Call ended") {
        val st = _callState.value
        val callId = st.callId
        WyzeSoundEngine.stopIncomingCallRingtone()
        if (st.phase == CallPhase.CONNECTED) {
            recordCallLogOnce("COMPLETED", st.durationSec)
        } else if (st.isCaller && st.phase == CallPhase.OUTGOING) {
            recordCallLogOnce("MISSED", 0L)
        } else if (!st.isCaller && st.phase == CallPhase.INCOMING) {
            recordCallLogOnce("DECLINED", 0L)
        } else {
            recordCallLogOnce("ENDED", st.durationSec)
        }
        if (!callId.isNullOrBlank()) {
            updateCallStatus(callId, "ENDED")
            cleanupCallDocs(callId)
        }
        teardownMediaAndCallListeners()
        emitEnded(reason)
    }

    fun toggleMute() {
        val nextMuted = !_callState.value.isMuted
        localAudioTrack?.setEnabled(!nextMuted)
        _callState.value = _callState.value.copy(isMuted = nextMuted)
    }

    fun toggleSpeaker() {
        val nextSpeaker = !_callState.value.isSpeakerOn
        applySpeakerRouting(nextSpeaker)
        _callState.value = _callState.value.copy(isSpeakerOn = nextSpeaker)
    }

    private fun watchCallDoc(callId: String, isCaller: Boolean) {
        activeCallListener?.remove()
        activeCallListener = db.collection("calls").document(callId)
            .addSnapshotListener { snap, error ->
                if (error != null) return@addSnapshotListener
                if (snap == null || !snap.exists()) {
                    val phase = _callState.value.phase
                    if (_callState.value.callId == callId && phase != CallPhase.ENDED && phase != CallPhase.IDLE) {
                        teardownMediaAndCallListeners()
                        emitEnded("Call ended")
                    }
                    return@addSnapshotListener
                }
                val call = snap.toObject(VoiceCallDoc::class.java) ?: return@addSnapshotListener
                if (isCaller && _callState.value.callId == callId && !call.answerSdp.isNullOrBlank() && !remoteDescriptionSet) {
                    val pc = peerConnection ?: return@addSnapshotListener
                    val answer = SessionDescription(SessionDescription.Type.ANSWER, call.answerSdp)
                    pc.setRemoteDescription(object : SimpleSdpObserver() {
                        override fun onSetSuccess() {
                            if (_callState.value.callId != callId) return
                            remoteDescriptionSet = true
                            flushPendingCandidates()
                            scope.launch {
                                if (_callState.value.callId == callId && _callState.value.phase == CallPhase.OUTGOING) {
                                    _callState.value = _callState.value.copy(phase = CallPhase.CONNECTING)
                                    startConnectingTimeout(callId)
                                }
                            }
                        }
                        override fun onSetFailure(err: String?) {
                            scope.launch {
                                onToast(err?.takeIf { it.isNotBlank() } ?: "Connection failed")
                                endCurrentCall("Connection failed")
                            }
                        }
                    }, answer)
                }
                if (call.status in listOf("DECLINED", "ENDED", "MISSED") &&
                    _callState.value.callId == callId &&
                    _callState.value.phase != CallPhase.ENDED
                ) {
                    val label = when (call.status) {
                        "DECLINED" -> "Call declined"
                        "MISSED" -> "No answer"
                        else -> "Call ended"
                    }
                    if (isCaller) {
                        val logStatus = when (call.status) {
                            "DECLINED" -> "DECLINED"
                            "MISSED" -> "MISSED"
                            else -> if (_callState.value.phase == CallPhase.CONNECTED) "COMPLETED" else "ENDED"
                        }
                        recordCallLogOnce(logStatus, _callState.value.durationSec)
                    }
                    teardownMediaAndCallListeners()
                    emitEnded(label)
                }
            }
    }

    private fun watchRemoteCandidates(callId: String, isCaller: Boolean) {
        remoteCandListener?.remove()
        val remoteCol = if (isCaller) "calleeCandidates" else "callerCandidates"
        remoteCandListener = db.collection("calls").document(callId)
            .collection(remoteCol)
            .whereArrayContains("participantUids", myUid)
            .addSnapshotListener { snap, error ->
                if (error != null || snap == null) return@addSnapshotListener
                for (change in snap.documentChanges) {
                    if (change.type != DocumentChange.Type.ADDED) continue
                    val doc = change.document
                    if (!addedCandidateIds.add(doc.id)) continue
                    val candSdp = doc.getString("candidate") ?: continue
                    val sdpMid = doc.getString("sdpMid")
                    val sdpMLineIndex = doc.getLong("sdpMLineIndex")?.toInt() ?: 0
                    val ice = IceCandidate(sdpMid, sdpMLineIndex, candSdp)
                    val pc = peerConnection
                    if (pc != null && remoteDescriptionSet) {
                        pc.addIceCandidate(ice)
                    } else {
                        pendingIceCandidates.add(ice)
                    }
                }
            }
    }

    private fun flushPendingCandidates() {
        val pc = peerConnection ?: return
        val queued = pendingIceCandidates.toList()
        pendingIceCandidates.clear()
        queued.forEach { pc.addIceCandidate(it) }
    }

    private fun updateCallStatus(callId: String, status: String) {
        db.collection("calls").document(callId)
            .update(
                mapOf(
                    "status" to status,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
    }

    private fun cleanupCallDocs(callId: String) {
        scope.launch {
            delay(CLEANUP_DELAY_MS)
            runCatching {
                for (sub in listOf("callerCandidates", "calleeCandidates")) {
                    val docs = db.collection("calls").document(callId)
                        .collection(sub)
                        .whereArrayContains("participantUids", myUid)
                        .get()
                        .await()
                    docs.documents.forEach { runCatching { it.reference.delete().await() } }
                }
                db.collection("calls").document(callId).delete().await()
            }
        }
    }

    private fun emitEnded(reason: String) {
        _callState.value = _callState.value.copy(phase = CallPhase.ENDED, endReason = reason)
        resetJob?.cancel()
        resetJob = scope.launch {
            delay(1400L)
            pendingIncomingDoc = null
            activeCallMeta = null
            _callState.value = CallUiState()
        }
    }

    private fun teardownMediaAndCallListeners() {
        WyzeSoundEngine.stopIncomingCallRingtone()
        durationJob?.cancel()
        durationJob = null
        timeoutJob?.cancel()
        timeoutJob = null
        activeCallListener?.remove()
        activeCallListener = null
        remoteCandListener?.remove()
        remoteCandListener = null
        pendingIceCandidates.clear()
        pendingLocalCandidates.clear()
        addedCandidateIds.clear()
        remoteDescriptionSet = false
        callDocCreated = false

        runCatching { localAudioTrack?.dispose() }
        localAudioTrack = null
        runCatching { audioSource?.dispose() }
        audioSource = null
        runCatching { peerConnection?.close() }
        runCatching { peerConnection?.dispose() }
        peerConnection = null
        restoreAudioMode()
    }

    fun dispose() {
        incomingListListener?.remove()
        incomingListListener = null
        resetJob?.cancel()
        teardownMediaAndCallListeners()
        runCatching { factory?.dispose() }
        factory = null
        runCatching { audioDeviceModule?.release() }
        audioDeviceModule = null
        scope.cancel()
    }

    private open class SimpleSdpObserver : SdpObserver {
        override fun onCreateSuccess(sdp: SessionDescription?) = Unit
        override fun onSetSuccess() = Unit
        override fun onCreateFailure(err: String?) = Unit
        override fun onSetFailure(err: String?) = Unit
    }
}
