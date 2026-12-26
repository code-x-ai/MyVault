package com.vault.app

import android.app.Service
import android.content.ClipboardManager
import android.content.Intent
import android.os.Handler
import android.os.Looper

// Runs while something copied is on the clipboard, then clears it
class ClipService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    override fun onBind(intent: Intent?) = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({ stopSelf() }, (intent?.getIntExtra("s", 30) ?: 30) * 1000L)
        return START_NOT_STICKY
    }
    override fun onTaskRemoved(rootIntent: Intent?) { stopSelf() }
    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        getSystemService(ClipboardManager::class.java).clearPrimaryClip()
    }
}
