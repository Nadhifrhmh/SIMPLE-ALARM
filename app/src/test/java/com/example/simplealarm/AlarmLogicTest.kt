package com.example.simplealarm

import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AlarmLogicTest {

    private val utc: TimeZone = TimeZone.getTimeZone("UTC")

    private fun utcMillis(year: Int, monthZeroBased: Int, day: Int, hour: Int, minute: Int, second: Int = 0): Long {
        return Calendar.getInstance(utc).apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, monthZeroBased)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, second)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    @Test
    fun computeBaseTriggerMillis_sameDayWhenInFuture() {
        val now = utcMillis(2026, Calendar.NOVEMBER, 10, 4, 30, 15)
        val trigger = AlarmCalculator.computeBaseTriggerMillis(5, 0, now, utc)
        val expected = utcMillis(2026, Calendar.NOVEMBER, 10, 5, 0, 0)
        assertEquals(expected, trigger)
    }

    @Test
    fun computeBaseTriggerMillis_nextDayWhenPastOrEqual() {
        val nowExact = utcMillis(2026, Calendar.NOVEMBER, 10, 5, 0, 0)
        val triggerExact = AlarmCalculator.computeBaseTriggerMillis(5, 0, nowExact, utc)
        assertEquals(utcMillis(2026, Calendar.NOVEMBER, 11, 5, 0, 0), triggerExact)

        val nowPast = utcMillis(2026, Calendar.NOVEMBER, 10, 5, 0, 1)
        val triggerPast = AlarmCalculator.computeBaseTriggerMillis(5, 0, nowPast, utc)
        assertEquals(utcMillis(2026, Calendar.NOVEMBER, 11, 5, 0, 0), triggerPast)
    }

    @Test
    fun computeEndHourMinute_handlesHourAndMidnightRollover() {
        // Guard against original bug where 05:59 + 1 displayed 05:00 instead of 06:00.
        assertEquals(6 to 0, AlarmCalculator.computeEndHourMinute(5, 59, repetitions = 2, intervalMinutes = 1))
        assertEquals(0 to 4, AlarmCalculator.computeEndHourMinute(23, 55, repetitions = 10, intervalMinutes = 1))
        assertEquals(23 to 59, AlarmCalculator.computeEndHourMinute(23, 59, repetitions = 1, intervalMinutes = 1))
        assertEquals(0 to 10, AlarmCalculator.computeEndHourMinute(23, 50, repetitions = 5, intervalMinutes = 5))
    }

    @Test
    fun buildSlots_startsAtExactChosenTimeWithExactInterval() {
        val base = utcMillis(2026, Calendar.NOVEMBER, 10, 5, 0, 0)
        val seq = AlarmSequence(
            id = 7,
            startHour = 5,
            startMinute = 0,
            repetitions = 4,
            intervalMinutes = 2,
            label = "Bangun",
            baseTriggerMillis = base
        )
        val slots = AlarmCalculator.buildSlots(seq)
        assertEquals(4, slots.size)
        assertEquals(1, slots[0].index)
        assertEquals(base, slots[0].triggerAtMillis)
        assertEquals(base + 120_000L, slots[1].triggerAtMillis)
        assertEquals(base + 240_000L, slots[2].triggerAtMillis)
        assertEquals(base + 360_000L, slots[3].triggerAtMillis)
        assertEquals(4, slots.map { it.requestCode }.toSet().size)
    }

    @Test
    fun requestCodeFor_neverCollidesAcrossSequencesOrSlots() {
        val codes = HashSet<Int>()
        for (seqId in 1..200) {
            for (slot in 1..AlarmLimits.MAX_REPETITIONS) {
                val code = AlarmCalculator.requestCodeFor(seqId, slot)
                assertTrue("Code must be positive", code > 0)
                assertTrue("Collision for seq=$seqId slot=$slot", codes.add(code))
            }
        }
    }

    @Test
    fun remainingSlots_filtersElapsedSlotsAccurately() {
        val base = utcMillis(2026, Calendar.NOVEMBER, 10, 5, 0, 0)
        val seq = AlarmSequence(1, 5, 0, 5, 1, "", base)

        assertEquals(5, AlarmCalculator.remainingSlots(seq, base - 1000L).size)
        assertEquals(3, AlarmCalculator.remainingSlots(seq, base + 90_000L).size)
        assertEquals(0, AlarmCalculator.remainingSlots(seq, base + 240_000L).size)
    }

    @Test
    fun shiftTime_wrapsCleanlyAcrossMidnight() {
        assertEquals(23 to 45, AlarmCalculator.shiftTime(0, 0, -15))
        assertEquals(0 to 14, AlarmCalculator.shiftTime(23, 59, 15))
    }

    @Test
    fun clamping_enforcesValidBounds() {
        assertEquals(1, AlarmCalculator.clampRepetitions(0))
        assertEquals(1, AlarmCalculator.clampRepetitions(-5))
        assertEquals(15, AlarmCalculator.clampRepetitions(99))
        assertEquals(1, AlarmCalculator.clampIntervalMinutes(0))
        assertEquals(15, AlarmCalculator.clampIntervalMinutes(60))
        assertEquals(0, AlarmCalculator.clampHour(-1))
        assertEquals(23, AlarmCalculator.clampHour(25))
        assertEquals(0, AlarmCalculator.clampMinute(-3))
        assertEquals(59, AlarmCalculator.clampMinute(75))
    }

    @Test
    fun codec_roundTripAndResilienceToCorruption() {
        val original = listOf(
            AlarmSequence(1, 5, 0, 5, 1, "Subuh | Pagi \\ Penting", 1_762_750_800_000L),
            AlarmSequence(2, 6, 30, 3, 5, "", 1_762_756_200_000L)
        )
        val encoded = AlarmCodec.encodeAll(original)
        val decoded = AlarmCodec.decodeAll(encoded)
        assertEquals(original, decoded)

        val corrupted = "bad|line\n99|25|00|5|1|1000|invalidHour\n-1|5|0|5|1|1000|negId\n$encoded\n"
        val recovered = AlarmCodec.decodeAll(corrupted)
        assertEquals(original, recovered)
        assertEquals(emptyList<AlarmSequence>(), AlarmCodec.decodeAll(null))
        assertEquals(emptyList<AlarmSequence>(), AlarmCodec.decodeAll("   "))
    }

    @Test
    fun formatCountdown_handlesBoundaries() {
        val now = 1_000_000L
        assertEquals("Segera berbunyi", AlarmCalculator.formatCountdown(now, now))
        assertEquals("Dalam < 1 menit", AlarmCalculator.formatCountdown(now + 20_000L, now))
        assertEquals("Dalam 5 menit", AlarmCalculator.formatCountdown(now + 5 * 60_000L, now))
        assertEquals("Dalam 2 jam", AlarmCalculator.formatCountdown(now + 2 * 3_600_000L, now))
        assertEquals("Dalam 1 jam 30 mnt", AlarmCalculator.formatCountdown(now + 90 * 60_000L, now))
    }

    @Test
    fun computeBaseTriggerMillis_handlesLeapYearAndYearRollover() {
        val leapEve = utcMillis(2028, Calendar.FEBRUARY, 28, 23, 30, 0)
        val leapTrigger = AlarmCalculator.computeBaseTriggerMillis(5, 0, leapEve, utc)
        assertEquals(utcMillis(2028, Calendar.FEBRUARY, 29, 5, 0, 0), leapTrigger)

        val yearEve = utcMillis(2026, Calendar.DECEMBER, 31, 23, 45, 0)
        val newYearTrigger = AlarmCalculator.computeBaseTriggerMillis(0, 15, yearEve, utc)
        assertEquals(utcMillis(2027, Calendar.JANUARY, 1, 0, 15, 0), newYearTrigger)
    }

    @Test
    fun realignForWallClock_adjustsTimezoneWithoutBreakingActiveBurst() {
        val wib = TimeZone.getTimeZone("GMT+07:00")
        val wita = TimeZone.getTimeZone("GMT+08:00")

        // User set 05:00 WIB on Nov 10 (22:00 UTC Nov 9)
        val nowBefore = utcMillis(2026, Calendar.NOVEMBER, 9, 14, 0, 0)
        val wibBase = AlarmCalculator.computeBaseTriggerMillis(5, 0, nowBefore, wib)
        val seq = AlarmSequence(10, 5, 0, 5, 1, "Subuh", wibBase)

        // Same timezone -> untouched
        val sameTz = AlarmCalculator.realignForWallClock(seq, nowBefore, wib)
        assertEquals(wibBase, sameTz.baseTriggerMillis)

        // Moved to WITA (+08:00) -> 05:00 WITA is 21:00 UTC Nov 9 (1 hour earlier)
        val movedWita = AlarmCalculator.realignForWallClock(seq, nowBefore, wita)
        val expectedWitaBase = AlarmCalculator.computeBaseTriggerMillis(5, 0, nowBefore, wita)
        assertEquals(expectedWitaBase, movedWita.baseTriggerMillis)
        assertEquals(wibBase - 3_600_000L, movedWita.baseTriggerMillis)

        // Already-started burst -> NEVER pushed to next day
        val midBurstNow = wibBase + 60_000L
        val midBurst = AlarmCalculator.realignForWallClock(seq, midBurstNow, wita)
        assertEquals(wibBase, midBurst.baseTriggerMillis)
    }

    @Test
    fun sanitizeLabel_stripsNewlinesTrimsAndCapsLength() {
        val raw = "  Bangun\nPagi\r\nSekali " + "x".repeat(80)
        val sanitized = AlarmCalculator.sanitizeLabel(raw)
        assertTrue(!sanitized.contains('\n'))
        assertTrue(!sanitized.contains('\r'))
        assertEquals(AlarmLimits.MAX_LABEL_LENGTH, sanitized.length)
        assertTrue(sanitized.startsWith("Bangun Pagi"))
    }

    @Test
    fun requestCodeFor_maxSequenceIdRemainsPositiveAndUnique() {
        val maxId = 0x0FFFF0
        val codes = (1..AlarmLimits.MAX_REPETITIONS).map { slot ->
            AlarmCalculator.requestCodeFor(maxId, slot)
        }
        assertEquals(AlarmLimits.MAX_REPETITIONS, codes.toSet().size)
        assertTrue(codes.all { it > 0 })
    }

    @Test
    fun defaultStartTime_addsFiveMinutesWithRollover() {
        val afternoon = utcMillis(2026, Calendar.DECEMBER, 6, 17, 44, 35)
        assertEquals(17 to 49, AlarmCalculator.defaultStartTime(afternoon, 5, utc))

        val hourEdge = utcMillis(2026, Calendar.DECEMBER, 6, 17, 58, 10)
        assertEquals(18 to 3, AlarmCalculator.defaultStartTime(hourEdge, 5, utc))

        val midnightEdge = utcMillis(2026, Calendar.DECEMBER, 6, 23, 57, 59)
        assertEquals(0 to 2, AlarmCalculator.defaultStartTime(midnightEdge, 5, utc))

        val yearEdge = utcMillis(2026, Calendar.DECEMBER, 31, 23, 58, 0)
        assertEquals(0 to 3, AlarmCalculator.defaultStartTime(yearEdge, 5, utc))
    }

    @Test
    fun circularWheelMath_wrapsZeroToFiftyNineAndTwentyThreeCleanly() {
        val minuteStartAtZero = AlarmCalculator.circularWheelInitialIndex(60, 0)
        assertTrue(minuteStartAtZero > 1000)
        assertEquals(0, AlarmCalculator.circularWheelValueIndex(minuteStartAtZero, 60))
        assertEquals(59, AlarmCalculator.circularWheelValueIndex(minuteStartAtZero - 1, 60))
        assertEquals(58, AlarmCalculator.circularWheelValueIndex(minuteStartAtZero - 2, 60))
        assertEquals(1, AlarmCalculator.circularWheelValueIndex(minuteStartAtZero + 1, 60))
        assertEquals(0, AlarmCalculator.circularWheelValueIndex(minuteStartAtZero + 60, 60))

        val hourStartAtZero = AlarmCalculator.circularWheelInitialIndex(24, 0)
        assertEquals(0, AlarmCalculator.circularWheelValueIndex(hourStartAtZero, 24))
        assertEquals(23, AlarmCalculator.circularWheelValueIndex(hourStartAtZero - 1, 24))
        assertEquals(1, AlarmCalculator.circularWheelValueIndex(hourStartAtZero + 1, 24))
        assertEquals(0, AlarmCalculator.circularWheelValueIndex(hourStartAtZero + 24, 24))
    }

    @Test
    fun soundConfig_defaultsToMaxVolumeBoostAndSystemDefault() {
        val defaults = AlarmSoundConfig()
        assertEquals(AlarmSoundSource.SYSTEM_DEFAULT, defaults.source)
        assertTrue(defaults.maxVolumeBoost)
        assertTrue(defaults.displayName.isNotBlank())
    }
}
