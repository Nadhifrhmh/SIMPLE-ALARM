package com.example.simplealarm

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build

object AlarmScheduler {

    const val EXTRA_SEQUENCE_ID = "EXTRA_SEQUENCE_ID"
    const val EXTRA_ALARM_INDEX = "EXTRA_ALARM_INDEX"
    const val EXTRA_TOTAL_COUNT = "EXTRA_TOTAL_COUNT"
    const val EXTRA_ALARM_LABEL = "EXTRA_ALARM_LABEL"

    private const val SHOW_INTENT_REQUEST_CODE = 1001

    fun canScheduleExact(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        return alarmManager.canScheduleExactAlarms()
    }

    fun scheduleSequentialAlarms(
        context: Context,
        hour: Int,
        minute: Int,
        repetitions: Int,
        intervalMinutes: Int = 1,
        label: String = ""
    ): AlarmSequence {
        val safeHour = AlarmCalculator.clampHour(hour)
        val safeMinute = AlarmCalculator.clampMinute(minute)
        val safeReps = AlarmCalculator.clampRepetitions(repetitions)
        val safeInterval = AlarmCalculator.clampIntervalMinutes(intervalMinutes)
        val safeLabel = AlarmCalculator.sanitizeLabel(label)
        val nowMillis = System.currentTimeMillis()
        val baseTriggerMillis = AlarmCalculator.computeBaseTriggerMillis(safeHour, safeMinute, nowMillis)
        val sequenceId = AlarmStore.nextSequenceId(context)

        val sequence = AlarmSequence(
            id = sequenceId,
            startHour = safeHour,
            startMinute = safeMinute,
            repetitions = safeReps,
            intervalMinutes = safeInterval,
            label = safeLabel,
            baseTriggerMillis = baseTriggerMillis
        )

        AlarmStore.upsert(context, sequence)
        scheduleSlots(context, sequence, AlarmCalculator.buildSlots(sequence))
        return sequence
    }

    fun cancelSequence(context: Context, sequenceId: Int) {
        val existing = AlarmStore.findById(context, sequenceId)
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        if (existing != null && alarmManager != null) {
            for (slot in AlarmCalculator.buildSlots(existing)) {
                cancelSlot(context, alarmManager, slot.requestCode)
            }
        }
        AlarmStore.remove(context, sequenceId)
    }

    fun cancelRemainingAfter(context: Context, sequenceId: Int, currentIndex: Int) {
        val existing = AlarmStore.findById(context, sequenceId)
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        if (existing != null && alarmManager != null) {
            for (slot in AlarmCalculator.buildSlots(existing)) {
                if (slot.index > currentIndex) {
                    cancelSlot(context, alarmManager, slot.requestCode)
                }
            }
        }
        AlarmStore.remove(context, sequenceId)
    }

    fun rescheduleAllActive(context: Context, realignWallClock: Boolean = false) {
        val nowMillis = System.currentTimeMillis()
        val stored = AlarmStore.loadAll(context, pruneExpired = false)
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        val stillActive = ArrayList<AlarmSequence>()

        for (seq in stored) {
            val effective = if (realignWallClock) {
                AlarmCalculator.realignForWallClock(seq, nowMillis)
            } else {
                seq
            }
            if (effective.baseTriggerMillis != seq.baseTriggerMillis && alarmManager != null) {
                // Cancel old UTC-anchored slots before arming realigned wall-clock slots.
                for (oldSlot in AlarmCalculator.buildSlots(seq)) {
                    cancelSlot(context, alarmManager, oldSlot.requestCode)
                }
            }
            val remaining = AlarmCalculator.remainingSlots(effective, nowMillis)
            if (remaining.isNotEmpty()) {
                scheduleSlots(context, effective, remaining)
                stillActive.add(effective)
            }
        }
        AlarmStore.replaceAll(context, stillActive)
    }

    fun stopActiveRing(
        context: Context,
        sequenceId: Int,
        index: Int,
        totalCount: Int,
        cancelRemaining: Boolean
    ) {
        val appContext = context.applicationContext
        if (cancelRemaining && sequenceId > 0) {
            cancelRemainingAfter(appContext, sequenceId, index)
        } else if (sequenceId > 0 && index >= totalCount) {
            AlarmStore.remove(appContext, sequenceId)
        }

        AlarmRuntimeState.clearRinging()
        AlarmWakeLock.release()
        runCatching { appContext.stopService(Intent(appContext, AlarmService::class.java)) }
        runCatching {
            val nm = appContext.getSystemService(NotificationManager::class.java)
            nm?.cancel(AlarmService.NOTIFICATION_ID)
        }
    }

    private fun scheduleSlots(context: Context, sequence: AlarmSequence, slots: List<AlarmSlot>) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val appContext = context.applicationContext
        val showIntent = PendingIntent.getActivity(
            appContext,
            SHOW_INTENT_REQUEST_CODE,
            Intent(appContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        for (slot in slots) {
            val triggerIntent = Intent(appContext, AlarmReceiver::class.java).apply {
                action = AlarmReceiver.ACTION_ALARM_TRIGGER
                putExtra(EXTRA_SEQUENCE_ID, sequence.id)
                putExtra(EXTRA_ALARM_INDEX, slot.index)
                putExtra(EXTRA_TOTAL_COUNT, slot.totalCount)
                putExtra(EXTRA_ALARM_LABEL, sequence.label)
            }
            val operation = PendingIntent.getBroadcast(
                appContext,
                slot.requestCode,
                triggerIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            // setAlarmClock exits Doze cleanly and avoids 9-15 min _WhileIdle throttling on 1-min bursts.
            val clockInfo = AlarmManager.AlarmClockInfo(slot.triggerAtMillis, showIntent)
            runCatching {
                alarmManager.setAlarmClock(clockInfo, operation)
            }.onFailure {
                // Fallback if OEM restricts setAlarmClock unexpectedly
                runCatching {
                    alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        slot.triggerAtMillis,
                        operation
                    )
                }
            }
        }
    }

    private fun cancelSlot(context: Context, alarmManager: AlarmManager, requestCode: Int) {
        val appContext = context.applicationContext
        val intent = Intent(appContext, AlarmReceiver::class.java).apply {
            action = AlarmReceiver.ACTION_ALARM_TRIGGER
        }
        val existing = PendingIntent.getBroadcast(
            appContext,
            requestCode,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (existing != null) {
            alarmManager.cancel(existing)
            existing.cancel()
        }
    }
}
