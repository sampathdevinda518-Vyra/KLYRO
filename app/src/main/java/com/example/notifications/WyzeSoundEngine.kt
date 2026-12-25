package com.example.notifications

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import com.example.R

/**
 * Plays WYZE's two original math-synthesized audio melodies stored in res/raw/
 * (zero downloaded files, zero default phone ringtones).
 * - Message tone: bright crystalline 3-note chime (E5 -> B5 -> D#6)
 * - Call ringtone: warm rhythmic arpeggio melody that loops until answered/declined
 */
object WyzeSoundEngine {
    private var previewPlayer: MediaPlayer? = null
    private var ringtonePlayer: MediaPlayer? = null

    fun messageToneUri(context: Context): Uri =
        Uri.parse("android.resource://${context.packageName}/${R.raw.wyze_message_tone}")

    fun callRingtoneUri(context: Context): Uri =
        Uri.parse("android.resource://${context.packageName}/${R.raw.wyze_call_ringtone}")

    fun playMessageTonePreview(context: Context) {
        stopPreview()
        runCatching {
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(context.applicationContext, messageToneUri(context.applicationContext))
                setOnCompletionListener { releasePreview() }
                prepare()
                start()
            }
            previewPlayer = mp
        }
    }

    fun playCallRingtonePreview(context: Context) {
        stopPreview()
        runCatching {
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                setDataSource(context.applicationContext, callRingtoneUri(context.applicationContext))
                setOnCompletionListener { releasePreview() }
                prepare()
                start()
            }
            previewPlayer = mp
        }
    }

    fun startIncomingCallRingtone(context: Context, enabled: Boolean) {
        stopIncomingCallRingtone()
        if (!enabled) return
        runCatching {
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                setDataSource(context.applicationContext, callRingtoneUri(context.applicationContext))
                isLooping = true
                prepare()
                start()
            }
            ringtonePlayer = mp
        }
    }

    fun stopIncomingCallRingtone() {
        runCatching {
            ringtonePlayer?.stop()
        }
        runCatching {
            ringtonePlayer?.release()
        }
        ringtonePlayer = null
    }

    fun stopPreview() {
        runCatching { previewPlayer?.stop() }
        releasePreview()
    }

    private fun releasePreview() {
        runCatching { previewPlayer?.release() }
        previewPlayer = null
    }
}
