package com.example.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.google.firebase.Firebase
import com.google.firebase.auth.auth

/**
 * Restarts KLYRO's background call/message listener automatically after device reboot
 * or after an in-app APK update is installed.
 */
class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }
        runCatching {
            if (Firebase.auth.currentUser != null) {
                WyzeBackgroundService.start(context.applicationContext)
            }
        }
    }
}
