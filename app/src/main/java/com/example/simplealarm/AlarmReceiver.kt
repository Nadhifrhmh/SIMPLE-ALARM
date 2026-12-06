package com.example.simplealarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

class AlarmReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_ALARM_TRIGGER = "com.example.simplealarm.ACTION_ALARM_TRIGGER"
        const val ACTION_DISMISS_CURRENT = "com.example.simplealarm.ACTION_DISMISS_CURRENT"
        const val ACTION_DISMISS_ALL = "com.example.simplealarm.ACTION_DISMISS_ALL"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val sequenceId = intent.getIntExtra(AlarmScheduler.EXTRA_SEQUENCE_ID, -1)
        val index = intent.getIntExtra(AlarmScheduler.EXTRA_ALARM_INDEX, 1).coerceAtLeast(1)
        val total = intent.getIntExtra(AlarmScheduler.EXTRA_TOTAL_COUNT, 1).coerceAtLeast(index)
        val label = intent.getStringExtra(AlarmScheduler.EXTRA_ALARM_LABEL).orEmpty()

        when (intent.action) {
            ACTION_DISMISS_CURRENT -> {
                AlarmScheduler.stopActiveRing(
                    context = context,
                    sequenceId = sequenceId,
                    index = index,
                    totalCount = total,
                    cancelRemaining = false
                )
                return
            }

            ACTION_DISMISS_ALL -> {
                AlarmScheduler.stopActiveRing(
                    context = context,
                    sequenceId = sequenceId,
                    index = index,
                    totalCount = total,
                    cancelRemaining = true
                )
                return
            }

            ACTION_ALARM_TRIGGER, null -> {
                // Keep CPU awake across BroadcastReceiver -> ForegroundService handoff.
                AlarmWakeLock.acquire(context)

                val serviceIntent = Intent(context, AlarmService::class.java).apply {
                    action = AlarmService.ACTION_START_ALARM
                    putExtra(AlarmScheduler.EXTRA_SEQUENCE_ID, sequenceId)
                    putExtra(AlarmScheduler.EXTRA_ALARM_INDEX, index)
                    putExtra(AlarmScheduler.EXTRA_TOTAL_COUNT, total)
                    putExtra(AlarmScheduler.EXTRA_ALARM_LABEL, label)
                }

                runCatching {
                    ContextCompat.startForegroundService(context, serviceIntent)
                }.onFailure {
                    AlarmWakeLock.release()
                }
            }
        }
    }
}
