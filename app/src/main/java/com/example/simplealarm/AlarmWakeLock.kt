package com.example.simplealarm

import android.content.Context
import android.os.PowerManager

object AlarmWakeLock {

    private const val TAG = "simplealarm:AlarmHandOff"
    private const val TIMEOUT_MILLIS = 15_000L

    private val lock = Any()
    private var wakeLock: PowerManager.WakeLock? = null

    fun acquire(context: Context) {
        synchronized(lock) {
            releaseLocked()
            val pm = context.applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
                ?: return
            val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, TAG).apply {
                setReferenceCounted(false)
                acquire(TIMEOUT_MILLIS)
            }
            wakeLock = wl
        }
    }

    fun release() {
        synchronized(lock) {
            releaseLocked()
        }
    }

    private fun releaseLocked() {
        val current = wakeLock
        wakeLock = null
        if (current != null && current.isHeld) {
            runCatching { current.release() }
        }
    }
}
