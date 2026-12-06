package com.example.simplealarm

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

data class AlarmSequence(
    val id: Int,
    val startHour: Int,
    val startMinute: Int,
    val repetitions: Int,
    val intervalMinutes: Int,
    val label: String,
    val baseTriggerMillis: Long
)

data class AlarmSlot(
    val sequenceId: Int,
    val index: Int,
    val totalCount: Int,
    val triggerAtMillis: Long,
    val requestCode: Int
)

data class ActiveRingState(
    val sequenceId: Int,
    val index: Int,
    val totalCount: Int,
    val label: String,
    val startedAtMillis: Long
)

enum class AlarmSoundSource {
    SYSTEM_DEFAULT,
    SYSTEM_RINGTONE,
    LOCAL_AUDIO
}

data class AlarmSoundConfig(
    val source: AlarmSoundSource = AlarmSoundSource.SYSTEM_DEFAULT,
    val uriString: String = "",
    val localFilePath: String = "",
    val displayName: String = "Nada Alarm Default",
    val maxVolumeBoost: Boolean = true
)

object AlarmLimits {
    const val MIN_REPETITIONS = 1
    const val MAX_REPETITIONS = 15
    const val MIN_INTERVAL_MINUTES = 1
    const val MAX_INTERVAL_MINUTES = 15
    const val MAX_LABEL_LENGTH = 48
    const val MAX_ACTIVE_SEQUENCES = 20
    const val AUTO_STOP_RING_MILLIS = 180_000L
    const val DEFAULT_START_LEAD_MINUTES = 5
    const val MAX_CUSTOM_AUDIO_COPY_BYTES = 25L * 1024L * 1024L
    const val MAX_LOUDNESS_GAIN_MB = 1200
    val INTERVAL_PRESETS = listOf(1, 2, 3, 5)
}

object AlarmCalculator {

    private const val ONE_MINUTE_MILLIS = 60_000L
    private const val SEQUENCE_ID_MASK = 0x0FFFFF
    private const val SLOT_INDEX_MASK = 0x1F
    private const val SLOT_SHIFT = 5

    fun clampHour(hour: Int): Int = hour.coerceIn(0, 23)

    fun clampMinute(minute: Int): Int = minute.coerceIn(0, 59)

    fun clampRepetitions(repetitions: Int): Int =
        repetitions.coerceIn(AlarmLimits.MIN_REPETITIONS, AlarmLimits.MAX_REPETITIONS)

    fun clampIntervalMinutes(intervalMinutes: Int): Int =
        intervalMinutes.coerceIn(AlarmLimits.MIN_INTERVAL_MINUTES, AlarmLimits.MAX_INTERVAL_MINUTES)

    fun sanitizeLabel(raw: String): String =
        raw.replace('\n', ' ').replace('\r', ' ').trim().take(AlarmLimits.MAX_LABEL_LENGTH)

    fun computeBaseTriggerMillis(
        hour: Int,
        minute: Int,
        nowMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Long {
        val safeHour = clampHour(hour)
        val safeMinute = clampMinute(minute)
        val calendar = Calendar.getInstance(timeZone).apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, safeHour)
            set(Calendar.MINUTE, safeMinute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= nowMillis) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        return calendar.timeInMillis
    }

    fun requestCodeFor(sequenceId: Int, index: Int): Int {
        // shortcut: 20-bit sequenceId x 5-bit slot index (max 31 slots); widen if MAX_REPETITIONS > 30
        val seqPart = (sequenceId and SEQUENCE_ID_MASK) shl SLOT_SHIFT
        val idxPart = index and SLOT_INDEX_MASK
        return seqPart or idxPart
    }

    fun buildSlots(sequence: AlarmSequence): List<AlarmSlot> {
        val count = clampRepetitions(sequence.repetitions)
        val interval = clampIntervalMinutes(sequence.intervalMinutes)
        return List(count) { zeroBased ->
            val index = zeroBased + 1
            val triggerMillis = sequence.baseTriggerMillis + (zeroBased.toLong() * interval * ONE_MINUTE_MILLIS)
            AlarmSlot(
                sequenceId = sequence.id,
                index = index,
                totalCount = count,
                triggerAtMillis = triggerMillis,
                requestCode = requestCodeFor(sequence.id, index)
            )
        }
    }

    fun remainingSlots(sequence: AlarmSequence, nowMillis: Long): List<AlarmSlot> {
        return buildSlots(sequence).filter { it.triggerAtMillis > nowMillis }
    }

    fun lastTriggerMillis(sequence: AlarmSequence): Long {
        val count = clampRepetitions(sequence.repetitions)
        val interval = clampIntervalMinutes(sequence.intervalMinutes)
        return sequence.baseTriggerMillis + ((count - 1).toLong() * interval * ONE_MINUTE_MILLIS)
    }

    fun computeEndHourMinute(
        startHour: Int,
        startMinute: Int,
        repetitions: Int,
        intervalMinutes: Int
    ): Pair<Int, Int> {
        val safeHour = clampHour(startHour)
        val safeMinute = clampMinute(startMinute)
        val count = clampRepetitions(repetitions)
        val interval = clampIntervalMinutes(intervalMinutes)
        val totalMinutesFromMidnight = (safeHour * 60) + safeMinute + ((count - 1) * interval)
        val wrapped = ((totalMinutesFromMidnight % 1440) + 1440) % 1440
        return (wrapped / 60) to (wrapped % 60)
    }

    fun realignForWallClock(
        sequence: AlarmSequence,
        nowMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): AlarmSequence {
        // Never move an already-started burst; preserve its active trigger cadence.
        if (sequence.baseTriggerMillis <= nowMillis) return sequence
        val cal = Calendar.getInstance(timeZone).apply { timeInMillis = sequence.baseTriggerMillis }
        val resolvedHour = cal.get(Calendar.HOUR_OF_DAY)
        val resolvedMinute = cal.get(Calendar.MINUTE)
        if (resolvedHour == sequence.startHour && resolvedMinute == sequence.startMinute) {
            return sequence
        }
        val recalculated = computeBaseTriggerMillis(
            hour = sequence.startHour,
            minute = sequence.startMinute,
            nowMillis = nowMillis,
            timeZone = timeZone
        )
        return sequence.copy(baseTriggerMillis = recalculated)
    }

    fun formatTime(hour: Int, minute: Int): String {
        return String.format(Locale.US, "%02d:%02d", clampHour(hour), clampMinute(minute))
    }

    fun formatCountdown(targetMillis: Long, nowMillis: Long): String {
        val diffMillis = targetMillis - nowMillis
        if (diffMillis <= 0L) return "Segera berbunyi"
        val totalMinutes = ((diffMillis + 59_999L) / 60_000L).toInt()
        if (totalMinutes <= 1) return "Dalam < 1 menit"
        val hours = totalMinutes / 60
        val minutes = totalMinutes % 60
        return when {
            hours == 0 -> "Dalam $minutes menit"
            minutes == 0 -> "Dalam $hours jam"
            else -> "Dalam $hours jam $minutes mnt"
        }
    }

    fun shiftTime(hour: Int, minute: Int, deltaMinutes: Int): Pair<Int, Int> {
        val total = (clampHour(hour) * 60) + clampMinute(minute) + deltaMinutes
        val wrapped = ((total % 1440) + 1440) % 1440
        return (wrapped / 60) to (wrapped % 60)
    }

    fun defaultStartTime(
        nowMillis: Long,
        leadMinutes: Int = AlarmLimits.DEFAULT_START_LEAD_MINUTES,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Pair<Int, Int> {
        val calendar = Calendar.getInstance(timeZone).apply {
            timeInMillis = nowMillis
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.MINUTE, leadMinutes)
        }
        return calendar.get(Calendar.HOUR_OF_DAY) to calendar.get(Calendar.MINUTE)
    }

    const val WHEEL_REPEAT_CYCLES = 400

    fun circularWheelTotalItems(size: Int): Int {
        if (size <= 0) return 0
        return size * WHEEL_REPEAT_CYCLES
    }

    fun circularWheelInitialIndex(size: Int, selectedOffset: Int): Int {
        if (size <= 0) return 0
        val safeOffset = ((selectedOffset % size) + size) % size
        val midCycle = WHEEL_REPEAT_CYCLES / 2
        return (midCycle * size) + safeOffset
    }

    fun circularWheelValueIndex(virtualIndex: Int, size: Int): Int {
        if (size <= 0) return 0
        return ((virtualIndex % size) + size) % size
    }
}

object AlarmCodec {

    private const val RECORD_SEPARATOR = "\n"
    private const val FIELD_SEPARATOR = "|"

    fun encodeAll(sequences: List<AlarmSequence>): String {
        return sequences.joinToString(RECORD_SEPARATOR) { seq ->
            listOf(
                seq.id.toString(),
                seq.startHour.toString(),
                seq.startMinute.toString(),
                seq.repetitions.toString(),
                seq.intervalMinutes.toString(),
                seq.baseTriggerMillis.toString(),
                escape(seq.label)
            ).joinToString(FIELD_SEPARATOR)
        }
    }

    fun decodeAll(raw: String?): List<AlarmSequence> {
        if (raw.isNullOrBlank()) return emptyList()
        val result = ArrayList<AlarmSequence>()
        for (line in raw.split(RECORD_SEPARATOR)) {
            if (line.isBlank()) continue
            val parts = line.split(FIELD_SEPARATOR, limit = 7)
            if (parts.size < 7) continue
            val id = parts[0].toIntOrNull() ?: continue
            val hour = parts[1].toIntOrNull() ?: continue
            val minute = parts[2].toIntOrNull() ?: continue
            val reps = parts[3].toIntOrNull() ?: continue
            val interval = parts[4].toIntOrNull() ?: continue
            val trigger = parts[5].toLongOrNull() ?: continue
            if (id <= 0 || trigger <= 0L) continue
            if (hour !in 0..23 || minute !in 0..59) continue
            result.add(
                AlarmSequence(
                    id = id,
                    startHour = hour,
                    startMinute = minute,
                    repetitions = AlarmCalculator.clampRepetitions(reps),
                    intervalMinutes = AlarmCalculator.clampIntervalMinutes(interval),
                    label = AlarmCalculator.sanitizeLabel(unescape(parts[6])),
                    baseTriggerMillis = trigger
                )
            )
        }
        return result.sortedBy { it.baseTriggerMillis }
    }

    private fun escape(value: String): String {
        val sb = StringBuilder(value.length)
        for (ch in value) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '|' -> sb.append("\\p")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun unescape(value: String): String {
        val sb = StringBuilder(value.length)
        var i = 0
        while (i < value.length) {
            val ch = value[i]
            if (ch == '\\' && i + 1 < value.length) {
                when (value[i + 1]) {
                    '\\' -> sb.append('\\')
                    'p' -> sb.append('|')
                    'n' -> sb.append(' ')
                    'r' -> sb.append(' ')
                    else -> sb.append(value[i + 1])
                }
                i += 2
            } else {
                sb.append(ch)
                i += 1
            }
        }
        return sb.toString()
    }
}
