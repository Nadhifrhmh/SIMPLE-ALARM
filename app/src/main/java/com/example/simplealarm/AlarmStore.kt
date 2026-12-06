package com.example.simplealarm

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object AlarmRuntimeState {
    private val _activeRing = MutableStateFlow<ActiveRingState?>(null)
    val activeRing: StateFlow<ActiveRingState?> = _activeRing.asStateFlow()

    fun setRinging(state: ActiveRingState) {
        _activeRing.value = state
    }

    fun clearRinging() {
        _activeRing.value = null
    }
}

object AlarmStore {

    private const val PREFS_NAME = "simple_alarm_store_v2"
    private const val KEY_SEQUENCES = "sequences_payload"
    private const val KEY_NEXT_ID = "next_sequence_id"
    private const val MAX_SEQUENCE_ID = 0x0FFFF0

    private val lock = Any()
    private val _sequences = MutableStateFlow<List<AlarmSequence>>(emptyList())
    val sequences: StateFlow<List<AlarmSequence>> = _sequences.asStateFlow()

    private fun prefs(context: Context): SharedPreferences {
        // Device-protected storage keeps active alarms readable during LOCKED_BOOT_COMPLETED.
        val deviceContext = context.applicationContext.createDeviceProtectedStorageContext()
        return deviceContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun loadAll(context: Context, pruneExpired: Boolean = true): List<AlarmSequence> {
        synchronized(lock) {
            val sp = prefs(context)
            val decoded = AlarmCodec.decodeAll(sp.getString(KEY_SEQUENCES, null))
            val now = System.currentTimeMillis()
            val cleaned = if (pruneExpired) {
                decoded.filter { AlarmCalculator.lastTriggerMillis(it) + AlarmLimits.AUTO_STOP_RING_MILLIS > now }
            } else {
                decoded
            }
            if (cleaned.size != decoded.size) {
                sp.edit().putString(KEY_SEQUENCES, AlarmCodec.encodeAll(cleaned)).apply()
            }
            _sequences.value = cleaned
            return cleaned
        }
    }

    fun nextSequenceId(context: Context): Int {
        synchronized(lock) {
            val sp = prefs(context)
            val current = sp.getInt(KEY_NEXT_ID, 1)
            val next = if (current >= MAX_SEQUENCE_ID) 1 else current + 1
            sp.edit().putInt(KEY_NEXT_ID, next).apply()
            return current
        }
    }

    fun upsert(context: Context, sequence: AlarmSequence): List<AlarmSequence> {
        synchronized(lock) {
            val existing = loadAll(context, pruneExpired = true).filterNot { it.id == sequence.id }
            val updated = (existing + sequence).sortedBy { it.baseTriggerMillis }
            prefs(context).edit().putString(KEY_SEQUENCES, AlarmCodec.encodeAll(updated)).apply()
            _sequences.value = updated
            return updated
        }
    }

    fun findById(context: Context, sequenceId: Int): AlarmSequence? {
        return loadAll(context, pruneExpired = false).firstOrNull { it.id == sequenceId }
    }

    fun remove(context: Context, sequenceId: Int): List<AlarmSequence> {
        synchronized(lock) {
            val existing = loadAll(context, pruneExpired = false)
            val updated = existing.filterNot { it.id == sequenceId }
            prefs(context).edit().putString(KEY_SEQUENCES, AlarmCodec.encodeAll(updated)).apply()
            _sequences.value = updated
            return updated
        }
    }

    fun replaceAll(context: Context, sequences: List<AlarmSequence>) {
        synchronized(lock) {
            val sorted = sequences.sortedBy { it.baseTriggerMillis }
            prefs(context).edit().putString(KEY_SEQUENCES, AlarmCodec.encodeAll(sorted)).apply()
            _sequences.value = sorted
        }
    }
}
