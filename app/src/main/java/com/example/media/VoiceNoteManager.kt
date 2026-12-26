package com.example.media

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import kotlin.math.min

data class RecordedVoiceNote(
    val file: File,
    val base64: String,
    val durationMs: Long,
    val waveform: List<Double>
)

data class VoicePlaybackState(
    val activeMessageId: String? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L
)

/**
 * Lightweight voice note recorder (AAC/M4A mono 24kbps) and single-instance playback manager.
 * Produces compact base64 payloads (~2.8 KB/s) safe for Firestore Spark free-tier docs.
 */
class VoiceNoteManager(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var recordingFile: File? = null
    private var recordingStartMs: Long = 0L
    private val rawSamples = mutableListOf<Double>()

    private var player: MediaPlayer? = null
    private var playingTempFile: File? = null

    private val _playbackState = MutableStateFlow(VoicePlaybackState())
    val playbackState: StateFlow<VoicePlaybackState> = _playbackState.asStateFlow()

    val isRecording: Boolean get() = recorder != null

    fun startRecording(): Result<Unit> = runCatching {
        stopPlayback()
        cancelRecording()

        val outFile = File.createTempFile("wyze_voice_", ".m4a", context.cacheDir)
        val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        mr.apply {
            setAudioSource(MediaRecorder.AudioSource.MIC)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            setAudioChannels(1)
            setAudioSamplingRate(16000)
            setAudioEncodingBitRate(24000)
            setMaxDuration(90_000)
            setOutputFile(outFile.absolutePath)
            prepare()
            start()
        }
        recorder = mr
        recordingFile = outFile
        recordingStartMs = System.currentTimeMillis()
        rawSamples.clear()
    }

    fun sampleAmplitude(): Double {
        val amp = try {
            recorder?.maxAmplitude ?: 0
        } catch (_: Exception) {
            0
        }
        val normalized = (amp / 18000.0).coerceIn(0.12, 1.0)
        rawSamples.add(normalized)
        return normalized
    }

    fun recordingElapsedMs(): Long =
        if (recorder == null) 0L else (System.currentTimeMillis() - recordingStartMs).coerceAtLeast(0L)

    fun stopAndBuildNote(): Result<RecordedVoiceNote> = runCatching {
        val mr = recorder ?: error("No active recording")
        val file = recordingFile ?: error("Missing recording file")
        val elapsed = (System.currentTimeMillis() - recordingStartMs).coerceAtLeast(400L)
        recorder = null
        recordingFile = null
        try {
            mr.stop()
        } catch (_: Exception) {
            // Very short press can throw RuntimeException on stop
        } finally {
            runCatching { mr.release() }
        }
        if (!file.exists() || file.length() == 0L) {
            error("Voice note was empty. Hold or record a little longer.")
        }
        val bytes = file.readBytes()
        val encoded = Base64.encodeToString(bytes, Base64.NO_WRAP)
        if (encoded.length > 440_000) {
            file.delete()
            error("Voice note is too long. Please keep clips under 90 seconds.")
        }
        RecordedVoiceNote(
            file = file,
            base64 = encoded,
            durationMs = min(elapsed, 180_000L),
            waveform = resampleWaveform(rawSamples, 32)
        )
    }

    fun cancelRecording() {
        recorder?.let { mr ->
            runCatching { mr.stop() }
            runCatching { mr.release() }
        }
        recorder = null
        recordingFile?.delete()
        recordingFile = null
        rawSamples.clear()
    }

    fun togglePlay(messageId: String, audioBase64: String, fallbackDurationMs: Long = 0L) {
        val current = _playbackState.value
        if (current.activeMessageId == messageId) {
            val mp = player
            if (mp != null) {
                if (mp.isPlaying) {
                    mp.pause()
                    _playbackState.value = current.copy(isPlaying = false, positionMs = mp.currentPosition.toLong())
                } else {
                    mp.start()
                    _playbackState.value = current.copy(isPlaying = true)
                }
                return
            }
        }
        playNewBase64(messageId, audioBase64, fallbackDurationMs)
    }

    fun togglePreviewFile(previewKey: String, file: File, durationMs: Long) {
        val current = _playbackState.value
        if (current.activeMessageId == previewKey && player != null) {
            val mp = player!!
            if (mp.isPlaying) {
                mp.pause()
                _playbackState.value = current.copy(isPlaying = false, positionMs = mp.currentPosition.toLong())
            } else {
                mp.start()
                _playbackState.value = current.copy(isPlaying = true)
            }
            return
        }
        stopPlayback()
        if (!file.exists()) return
        startMediaPlayer(previewKey, file, durationMs)
    }

    fun togglePlayBytes(messageId: String, audioBytes: ByteArray, fallbackDurationMs: Long = 0L) {
        val current = _playbackState.value
        if (current.activeMessageId == messageId) {
            val mp = player
            if (mp != null) {
                if (mp.isPlaying) {
                    mp.pause()
                    _playbackState.value = current.copy(isPlaying = false, positionMs = mp.currentPosition.toLong())
                } else {
                    mp.start()
                    _playbackState.value = current.copy(isPlaying = true)
                }
                return
            }
        }
        stopPlayback()
        runCatching {
            val temp = File.createTempFile("klyro_play_", ".m4a", context.cacheDir)
            temp.writeBytes(audioBytes)
            playingTempFile = temp
            startMediaPlayer(messageId, temp, fallbackDurationMs)
        }
    }

    private fun playNewBase64(messageId: String, base64: String, fallbackDurationMs: Long) {
        stopPlayback()
        runCatching {
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            val temp = File.createTempFile("wyze_play_", ".m4a", context.cacheDir)
            temp.writeBytes(bytes)
            playingTempFile = temp
            startMediaPlayer(messageId, temp, fallbackDurationMs)
        }
    }

    private fun startMediaPlayer(messageId: String, file: File, fallbackDurationMs: Long) {
        runCatching {
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                setDataSource(file.absolutePath)
                setOnCompletionListener {
                    _playbackState.value = VoicePlaybackState(
                        activeMessageId = messageId,
                        isPlaying = false,
                        positionMs = 0L,
                        durationMs = it.duration.toLong().coerceAtLeast(fallbackDurationMs)
                    )
                    it.seekTo(0)
                }
                prepare()
                start()
            }
            player = mp
            _playbackState.value = VoicePlaybackState(
                activeMessageId = messageId,
                isPlaying = true,
                positionMs = 0L,
                durationMs = mp.duration.toLong().coerceAtLeast(fallbackDurationMs)
            )
        }
    }

    fun seekTo(fraction: Float) {
        val mp = player ?: return
        val dur = mp.duration.takeIf { it > 0 } ?: return
        val target = (dur * fraction.coerceIn(0f, 1f)).toInt()
        mp.seekTo(target)
        _playbackState.value = _playbackState.value.copy(positionMs = target.toLong())
    }

    fun pollPosition() {
        val mp = player ?: return
        if (mp.isPlaying) {
            _playbackState.value = _playbackState.value.copy(
                positionMs = mp.currentPosition.toLong(),
                durationMs = mp.duration.toLong().coerceAtLeast(_playbackState.value.durationMs)
            )
        }
    }

    fun stopPlayback() {
        player?.let { mp ->
            runCatching { mp.stop() }
            runCatching { mp.release() }
        }
        player = null
        playingTempFile?.delete()
        playingTempFile = null
        _playbackState.value = VoicePlaybackState()
    }

    fun release() {
        cancelRecording()
        stopPlayback()
    }

    private fun resampleWaveform(samples: List<Double>, targetCount: Int): List<Double> {
        if (samples.isEmpty()) return List(targetCount) { 0.25 }
        return List(targetCount) { i ->
            val start = (i * samples.size) / targetCount
            val end = (((i + 1) * samples.size) / targetCount).coerceAtLeast(start + 1).coerceAtMost(samples.size)
            val slice = samples.subList(start, end)
            (slice.average()).coerceIn(0.14, 1.0)
        }
    }
}
