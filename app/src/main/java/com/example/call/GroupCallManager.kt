package com.example.call

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import com.example.R
import com.example.model.GroupChat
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

data class GroupCallParticipant(
    val uid: String,
    val displayName: String,
    val username: String,
    val initials: String,
    val photoUrl: String? = null
)

data class GroupCallUiState(
    val phase: CallPhase = CallPhase.IDLE,
    val callId: String? = null,
    val groupName: String = "",
    val groupPhotoUrl: String? = null,
    val hostId: String = "",
    val participantUids: List<String> = emptyList(),
    val activeUids: List<String> = emptyList(),
    val invitedUids: List<String> = emptyList(),
    val memberNames: Map<String, String> = emptyMap(),
    val memberUsernames: Map<String, String> = emptyMap(),
    val memberInitials: Map<String, String> = emptyMap(),
    val memberPhotos: Map<String, String> = emptyMap(),
    val isMuted: Boolean = false,
    val isSpeakerOn: Boolean = true,
    val durationSec: Long = 0L,
    val endReason: String? = null
)

/**
 * Cross-platform WebRTC mesh group voice call manager signaled via /groupCalls/{callId}.
 * Matches Windows PC DesktopGroupCallController 1-to-1 for seamless Android <-> PC group calls.
 */
class GroupCallManager(
    context: Context,
    private val myUid: String,
    private val onToast: (String) -> Unit
) {
    private val appContext = context.applicationContext
    private val db: FirebaseFirestore = FirebaseFirestore.getInstance(
        appContext.getString(R.string.firestore_database_id)
    )
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(GroupCallUiState())
    val state: StateFlow<GroupCallUiState> = _state.asStateFlow()

    private var factory: PeerConnectionFactory? = null
    private var audioDeviceModule: JavaAudioDeviceModule? = null
    private var audioSource: AudioSource? = null
    private var localAudioTrack: AudioTrack? = null

    private val peers = ConcurrentHashMap<String, PeerConnection>()
    private val pendingIce = ConcurrentHashMap<String, CopyOnWriteArrayList<IceCandidate>>()
    private val handledSignals = ConcurrentHashMap.newKeySet<String>()
    private val declinedIds = ConcurrentHashMap.newKeySet<String>()

    private var incomingListener: ListenerRegistration? = null
    private var activeCallListener: ListenerRegistration? = null
    private var signalsListener: ListenerRegistration? = null
    private var durationJob: Job? = null
    private var resetJob: Job? = null
    private var ringtoneEnabled: Boolean = true
    private var previousAudioMode: Int = AudioManager.MODE_NORMAL

    companion object {
        private val webrtcReady = AtomicBoolean(false)
        private const val STALE_MS = 120_000L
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
    }

    fun startListening() {
        if (incomingListener != null) return
        incomingListener = db.collection("groupCalls")
            .whereArrayContains("participantUids", myUid)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    android.util.Log.w("GroupCallManager", "Incoming group call listener error: ${err.message}")
                    return@addSnapshotListener
                }
                if (_state.value.phase != CallPhase.IDLE) return@addSnapshotListener
                val now = System.currentTimeMillis()
                snap?.documentChanges?.forEach { ch ->
                    if (ch.type == DocumentChange.Type.REMOVED) return@forEach
                    val doc = ch.document
                    val callId = doc.id
                    if (declinedIds.contains(callId)) return@forEach
                    val status = doc.getString("status") ?: return@forEach
                    if (status == "ENDED") return@forEach
                    val invitedUids = (doc.get("invitedUids") as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
                    if (!invitedUids.contains(myUid)) return@forEach
                    val activeUids = (doc.get("activeUids") as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
                    if (activeUids.contains(myUid)) return@forEach
                    val createdMs = doc.getTimestamp("createdAt")?.toDate()?.time ?: 0L
                    if (createdMs > 0L && now - createdMs > STALE_MS) return@forEach

                    val partUids = (doc.get("participantUids") as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
                    _state.value = GroupCallUiState(
                        phase = CallPhase.INCOMING,
                        callId = callId,
                        groupName = doc.getString("groupName") ?: "Group Voice Call",
                        groupPhotoUrl = doc.getString("groupPhotoUrl"),
                        hostId = doc.getString("hostId") ?: "",
                        participantUids = partUids,
                        activeUids = activeUids,
                        invitedUids = invitedUids,
                        memberNames = readStringMap(doc.get("memberNames")),
                        memberUsernames = readStringMap(doc.get("memberUsernames")),
                        memberInitials = readStringMap(doc.get("memberInitials")),
                        memberPhotos = readStringMap(doc.get("memberPhotos")),
                        isMuted = false,
                        isSpeakerOn = true
                    )
                    if (ringtoneEnabled) WyzeSoundEngine.startIncomingCallRingtone(appContext, ringtoneEnabled)
                    return@addSnapshotListener
                }
            }
    }

    fun startFromGroup(me: UserProfile, group: GroupChat) {
        if (_state.value.phase != CallPhase.IDLE) {
            onToast("Already in a call.")
            return
        }
        val others = group.memberUids.filter { it.isNotBlank() && it != me.userId }
        if (others.isEmpty()) {
            onToast("Add members to start a group voice call.")
            return
        }
        val participants = group.memberUids.take(12).map { uid ->
            if (uid == me.userId) {
                GroupCallParticipant(me.userId, me.displayName, me.username, me.avatarInitials, me.photoUrl)
            } else {
                val info = group.memberInfo(uid)
                GroupCallParticipant(uid, info.displayName, info.username, info.initials, info.photoUrl)
            }
        }
        createGroupCall(me, group.name, group.id, group.photoUrl, participants)
    }

    fun startAdHocGroupCall(
        me: UserProfile,
        callTitle: String,
        invitees: List<GroupCallParticipant>,
        delayStartMs: Long = 0L
    ) {
        if (_state.value.phase != CallPhase.IDLE) {
            onToast("End current call first.")
            return
        }
        val participants = buildList {
            add(GroupCallParticipant(me.userId, me.displayName, me.username, me.avatarInitials, me.photoUrl))
            invitees.filter { it.uid != me.userId }.forEach { add(it) }
        }.distinctBy { it.uid }.take(12)
        if (participants.size < 2) {
            onToast("Select at least one person to call.")
            return
        }
        createGroupCall(me, callTitle.ifBlank { "Group Voice Call" }, "", null, participants, delayStartMs)
    }

    private fun createGroupCall(
        me: UserProfile,
        groupName: String,
        groupId: String,
        groupPhotoUrl: String?,
        participants: List<GroupCallParticipant>,
        delayStartMs: Long = 0L
    ) {
        scope.launch {
            runCatching {
                if (delayStartMs > 0L) delay(delayStartMs)
                ensureAudioSetup(speakerOn = true)
                val callId = "gcall_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}"
                val partUids = participants.map { it.uid }.distinct()
                val invitedUids = partUids.filter { it != me.userId }
                val names = participants.associate { it.uid to it.displayName.take(48) }
                val usernames = participants.associate { it.uid to it.username.take(32) }
                val initials = participants.associate { it.uid to it.initials.ifBlank { "K" }.take(4) }
                val photos = participants.mapNotNull { p ->
                    p.photoUrl?.takeIf { it.isNotBlank() && it.length < 180_000 }?.let { p.uid to it }
                }.toMap()

                val data = hashMapOf<String, Any>(
                    "groupId" to groupId,
                    "groupName" to groupName.take(58).ifBlank { "Group Voice Call" },
                    "hostId" to me.userId,
                    "participantUids" to partUids,
                    "activeUids" to listOf(me.userId),
                    "invitedUids" to invitedUids,
                    "memberNames" to names,
                    "memberUsernames" to usernames,
                    "memberInitials" to initials,
                    "memberPhotos" to photos,
                    "status" to "RINGING",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (!groupPhotoUrl.isNullOrBlank() && groupPhotoUrl.length < 180_000) {
                    data["groupPhotoUrl"] = groupPhotoUrl
                }

                _state.value = GroupCallUiState(
                    phase = CallPhase.OUTGOING,
                    callId = callId,
                    groupName = data["groupName"] as String,
                    groupPhotoUrl = groupPhotoUrl,
                    hostId = me.userId,
                    participantUids = partUids,
                    activeUids = listOf(me.userId),
                    invitedUids = invitedUids,
                    memberNames = names,
                    memberUsernames = usernames,
                    memberInitials = initials,
                    memberPhotos = photos,
                    isMuted = false,
                    isSpeakerOn = true
                )
                // Outgoing group call skips incoming ringtone; active audio connects once peers join
                db.collection("groupCalls").document(callId).set(data).await()
                subscribeToActiveCall(callId)
            }.onFailure {
                onToast(it.message ?: "Could not start group call.")
                cleanup("Could not start call")
            }
        }
    }

    fun inviteParticipant(person: GroupCallParticipant) {
        val cur = _state.value
        val callId = cur.callId ?: return
        if (cur.phase == CallPhase.IDLE || cur.phase == CallPhase.ENDED) return
        if (cur.participantUids.contains(person.uid)) {
            onToast("@${person.username} is already in this call.")
            return
        }
        if (cur.participantUids.size >= 12) {
            onToast("Maximum 12 people per call.")
            return
        }
        scope.launch {
            runCatching {
                val updates = hashMapOf<String, Any>(
                    "participantUids" to FieldValue.arrayUnion(person.uid),
                    "invitedUids" to FieldValue.arrayUnion(person.uid),
                    "memberNames.${person.uid}" to person.displayName.take(48),
                    "memberUsernames.${person.uid}" to person.username.take(32),
                    "memberInitials.${person.uid}" to person.initials.ifBlank { "K" }.take(4),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (!person.photoUrl.isNullOrBlank() && person.photoUrl.length < 180_000) {
                    updates["memberPhotos.${person.uid}"] = person.photoUrl
                }
                db.collection("groupCalls").document(callId).update(updates).await()
                onToast("Invited ${person.displayName}!")
            }.onFailure {
                onToast("Could not add participant.")
            }
        }
    }

    fun acceptIncoming() {
        val callId = _state.value.callId ?: return
        WyzeSoundEngine.stopIncomingCallRingtone()
        _state.value = _state.value.copy(phase = CallPhase.CONNECTING)
        scope.launch {
            runCatching {
                ensureAudioSetup(speakerOn = true)
                db.collection("groupCalls").document(callId).update(
                    mapOf(
                        "activeUids" to FieldValue.arrayUnion(myUid),
                        "invitedUids" to FieldValue.arrayRemove(myUid),
                        "status" to "ACTIVE",
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                subscribeToActiveCall(callId)
            }.onFailure {
                onToast("Could not join group call.")
                cleanup("Could not join call")
            }
        }
    }

    fun declineIncoming() {
        val callId = _state.value.callId
        WyzeSoundEngine.stopIncomingCallRingtone()
        if (callId != null) {
            declinedIds.add(callId)
            db.collection("groupCalls").document(callId).update(
                mapOf(
                    "invitedUids" to FieldValue.arrayRemove(myUid),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
        }
        _state.value = GroupCallUiState()
    }

    fun leaveCall() {
        val cur = _state.value
        val callId = cur.callId ?: run {
            cleanup()
            return
        }
        val remaining = cur.activeUids.filter { it != myUid }
        val updates = hashMapOf<String, Any>(
            "activeUids" to FieldValue.arrayRemove(myUid),
            "invitedUids" to FieldValue.arrayRemove(myUid),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (remaining.isEmpty()) updates["status"] = "ENDED"
        db.collection("groupCalls").document(callId).update(updates)
        cleanup("Left group call")
    }

    fun toggleMute() {
        val next = !_state.value.isMuted
        localAudioTrack?.setEnabled(!next)
        _state.value = _state.value.copy(isMuted = next)
    }

    fun toggleSpeaker() {
        val next = !_state.value.isSpeakerOn
        applySpeakerRouting(next)
        _state.value = _state.value.copy(isSpeakerOn = next)
    }

    private fun ensureAudioSetup(speakerOn: Boolean) {
        if (webrtcReady.compareAndSet(false, true)) {
            PeerConnectionFactory.initialize(
                PeerConnectionFactory.InitializationOptions.builder(appContext)
                    .createInitializationOptions()
            )
        }
        if (factory == null) {
            val adm = JavaAudioDeviceModule.builder(appContext).createAudioDeviceModule()
            audioDeviceModule = adm
            factory = PeerConnectionFactory.builder()
                .setAudioDeviceModule(adm)
                .createPeerConnectionFactory()
        }
        if (localAudioTrack == null) {
            val src = factory!!.createAudioSource(MediaConstraints())
            audioSource = src
            localAudioTrack = factory!!.createAudioTrack("klyro_grp_audio_$myUid", src).apply {
                setEnabled(!_state.value.isMuted)
            }
        }
        previousAudioMode = audioManager.mode
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        applySpeakerRouting(speakerOn)
    }

    @Suppress("DEPRECATION")
    private fun applySpeakerRouting(speakerOn: Boolean) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val targetType = if (speakerOn) AudioDeviceInfo.TYPE_BUILTIN_SPEAKER else AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
                val dev = audioManager.availableCommunicationDevices.firstOrNull { it.type == targetType }
                if (dev != null) audioManager.setCommunicationDevice(dev)
            } else {
                audioManager.isSpeakerphoneOn = speakerOn
            }
        }
    }

    private fun subscribeToActiveCall(callId: String) {
        activeCallListener?.remove()
        signalsListener?.remove()

        activeCallListener = db.collection("groupCalls").document(callId)
            .addSnapshotListener { doc, _ ->
                if (doc == null || !doc.exists()) {
                    cleanup("Call ended")
                    return@addSnapshotListener
                }
                val status = doc.getString("status") ?: "ENDED"
                if (status == "ENDED") {
                    cleanup("Call ended")
                    return@addSnapshotListener
                }
                val activeUids = (doc.get("activeUids") as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
                val partUids = (doc.get("participantUids") as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
                val invitedUids = (doc.get("invitedUids") as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
                val othersActive = activeUids.filter { it != myUid }

                val cur = _state.value
                var nextPhase = cur.phase
                if (othersActive.isNotEmpty()) {
                    WyzeSoundEngine.stopIncomingCallRingtone()
                    nextPhase = CallPhase.CONNECTED
                    startDurationTimer()
                } else if (cur.phase == CallPhase.CONNECTED && invitedUids.isEmpty()) {
                    cleanup("Call ended")
                    return@addSnapshotListener
                }

                _state.value = cur.copy(
                    phase = nextPhase,
                    callId = callId,
                    groupName = doc.getString("groupName") ?: cur.groupName,
                    groupPhotoUrl = doc.getString("groupPhotoUrl"),
                    hostId = doc.getString("hostId") ?: cur.hostId,
                    participantUids = partUids,
                    activeUids = activeUids,
                    invitedUids = invitedUids,
                    memberNames = readStringMap(doc.get("memberNames")),
                    memberUsernames = readStringMap(doc.get("memberUsernames")),
                    memberInitials = readStringMap(doc.get("memberInitials")),
                    memberPhotos = readStringMap(doc.get("memberPhotos"))
                )

                // Glare-free mesh: lexicographically smaller UID initiates OFFER
                othersActive.forEach { peerUid ->
                    if (!peers.containsKey(peerUid) && myUid < peerUid) {
                        createOfferForPeer(callId, peerUid)
                    }
                }
                peers.keys.toList().forEach { peerUid ->
                    if (!othersActive.contains(peerUid)) {
                        peers.remove(peerUid)?.close()
                        pendingIce.remove(peerUid)
                    }
                }
            }

        signalsListener = db.collection("groupCalls").document(callId)
            .collection("signals")
            .whereEqualTo("toUid", myUid)
            .addSnapshotListener { snap, _ ->
                snap?.documentChanges?.forEach { ch ->
                    if (ch.type != DocumentChange.Type.ADDED) return@forEach
                    val sigId = ch.document.id
                    if (!handledSignals.add(sigId)) return@forEach
                    val fromUid = ch.document.getString("fromUid") ?: return@forEach
                    val type = ch.document.getString("type") ?: return@forEach
                    val sdp = ch.document.getString("sdp")
                    val candidate = ch.document.getString("candidate")
                    val sdpMid = ch.document.getString("sdpMid")
                    val sdpMLineIndex = ch.document.getLong("sdpMLineIndex")?.toInt() ?: 0
                    handleSignal(callId, fromUid, type, sdp, candidate, sdpMid, sdpMLineIndex)
                    ch.document.reference.delete()
                }
            }
    }

    private fun getOrCreatePeer(callId: String, peerUid: String): PeerConnection? {
        peers[peerUid]?.let { return it }
        val f = factory ?: return null
        val config = PeerConnection.RTCConfiguration(ICE_SERVERS).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
        }
        val pc = f.createPeerConnection(config, object : PeerConnection.Observer {
            override fun onSignalingChange(s: PeerConnection.SignalingState?) {}
            override fun onIceConnectionChange(s: PeerConnection.IceConnectionState?) {}
            override fun onIceConnectionReceivingChange(b: Boolean) {}
            override fun onIceGatheringChange(s: PeerConnection.IceGatheringState?) {}
            override fun onIceCandidate(c: IceCandidate?) {
                if (c == null) return
                db.collection("groupCalls").document(callId).collection("signals").add(
                    hashMapOf(
                        "fromUid" to myUid,
                        "toUid" to peerUid,
                        "type" to "ICE",
                        "candidate" to c.sdp,
                        "sdpMid" to (c.sdpMid ?: ""),
                        "sdpMLineIndex" to c.sdpMLineIndex,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            override fun onIceCandidatesRemoved(c: Array<out IceCandidate>?) {}
            override fun onAddStream(s: MediaStream?) {}
            override fun onRemoveStream(s: MediaStream?) {}
            override fun onDataChannel(d: DataChannel?) {}
            override fun onRenegotiationNeeded() {}
            override fun onAddTrack(r: RtpReceiver?, streams: Array<out MediaStream>?) {
                r?.track()?.setEnabled(true)
            }
        }) ?: return null
        localAudioTrack?.let { pc.addTrack(it, listOf("klyro_grp_stream_$myUid")) }
        peers[peerUid] = pc
        return pc
    }

    private fun createOfferForPeer(callId: String, peerUid: String) {
        val pc = getOrCreatePeer(callId, peerUid) ?: return
        val mc = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "false"))
        }
        pc.createOffer(object : SimpleSdpObserver() {
            override fun onCreateSuccess(desc: SessionDescription?) {
                if (desc == null) return
                pc.setLocalDescription(SimpleSdpObserver(), desc)
                db.collection("groupCalls").document(callId).collection("signals").add(
                    hashMapOf(
                        "fromUid" to myUid,
                        "toUid" to peerUid,
                        "type" to "OFFER",
                        "sdp" to desc.description,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )
            }
        }, mc)
    }

    private fun handleSignal(
        callId: String,
        fromUid: String,
        type: String,
        sdp: String?,
        candidate: String?,
        sdpMid: String?,
        sdpMLineIndex: Int
    ) {
        val pc = getOrCreatePeer(callId, fromUid) ?: return
        when (type) {
            "OFFER" -> if (!sdp.isNullOrBlank()) {
                val remote = SessionDescription(SessionDescription.Type.OFFER, sdp)
                pc.setRemoteDescription(object : SimpleSdpObserver() {
                    override fun onSetSuccess() {
                        flushPendingIce(fromUid, pc)
                        val mc = MediaConstraints().apply {
                            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
                            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "false"))
                        }
                        pc.createAnswer(object : SimpleSdpObserver() {
                            override fun onCreateSuccess(ans: SessionDescription?) {
                                if (ans == null) return
                                pc.setLocalDescription(SimpleSdpObserver(), ans)
                                db.collection("groupCalls").document(callId).collection("signals").add(
                                    hashMapOf(
                                        "fromUid" to myUid,
                                        "toUid" to fromUid,
                                        "type" to "ANSWER",
                                        "sdp" to ans.description,
                                        "createdAt" to FieldValue.serverTimestamp()
                                    )
                                )
                            }
                        }, mc)
                    }
                }, remote)
            }
            "ANSWER" -> if (!sdp.isNullOrBlank() && pc.signalingState() == PeerConnection.SignalingState.HAVE_LOCAL_OFFER) {
                val remote = SessionDescription(SessionDescription.Type.ANSWER, sdp)
                pc.setRemoteDescription(object : SimpleSdpObserver() {
                    override fun onSetSuccess() {
                        flushPendingIce(fromUid, pc)
                    }
                }, remote)
            }
            "ICE" -> if (!candidate.isNullOrBlank()) {
                val ice = IceCandidate(sdpMid ?: "", sdpMLineIndex, candidate)
                if (pc.remoteDescription != null) {
                    pc.addIceCandidate(ice)
                } else {
                    pendingIce.getOrPut(fromUid) { CopyOnWriteArrayList() }.add(ice)
                }
            }
        }
    }

    private fun flushPendingIce(peerUid: String, pc: PeerConnection) {
        pendingIce.remove(peerUid)?.forEach { pc.addIceCandidate(it) }
    }

    private fun startDurationTimer() {
        if (durationJob != null) return
        durationJob = scope.launch {
            while (_state.value.phase == CallPhase.CONNECTED) {
                delay(1000L)
                _state.value = _state.value.copy(durationSec = _state.value.durationSec + 1L)
            }
        }
    }

    private fun readStringMap(raw: Any?): Map<String, String> {
        val m = raw as? Map<*, *> ?: return emptyMap()
        return m.entries.mapNotNull { (k, v) ->
            val ks = k as? String
            val vs = v as? String
            if (ks != null && vs != null) ks to vs else null
        }.toMap()
    }

    @Suppress("DEPRECATION")
    private fun cleanup(reason: String? = null) {
        WyzeSoundEngine.stopIncomingCallRingtone()
        activeCallListener?.remove()
        activeCallListener = null
        signalsListener?.remove()
        signalsListener = null
        durationJob?.cancel()
        durationJob = null
        peers.values.forEach { runCatching { it.close() } }
        peers.clear()
        pendingIce.clear()
        handledSignals.clear()
        localAudioTrack?.dispose()
        localAudioTrack = null
        audioSource?.dispose()
        audioSource = null
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) audioManager.clearCommunicationDevice()
            else audioManager.isSpeakerphoneOn = false
            audioManager.mode = previousAudioMode
        }
        if (reason != null) {
            _state.value = _state.value.copy(phase = CallPhase.ENDED, endReason = reason)
            resetJob?.cancel()
            resetJob = scope.launch {
                delay(1800L)
                _state.value = GroupCallUiState()
            }
        } else {
            _state.value = GroupCallUiState()
        }
    }

    fun dispose() {
        resetJob?.cancel()
        incomingListener?.remove()
        incomingListener = null
        cleanup()
        factory?.dispose()
        factory = null
        audioDeviceModule?.release()
        audioDeviceModule = null
        scope.cancel()
    }

    private open class SimpleSdpObserver : SdpObserver {
        override fun onCreateSuccess(desc: SessionDescription?) {}
        override fun onSetSuccess() {}
        override fun onCreateFailure(err: String?) {}
        override fun onSetFailure(err: String?) {}
    }
}
