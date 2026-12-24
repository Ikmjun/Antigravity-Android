package com.agyapp.client.scheduler

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class ScheduledTaskScheduleCalculatorTest {
    private val zone = ZoneId.of("UTC")

    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int): Long =
        ZonedDateTime.of(y, mo, d, h, mi, 0, 0, zone).toInstant().toEpochMilli()

    @Test
    fun onceReturnsTargetOnlyInFuture() {
        val now = at(2026, 1, 5, 10, 0)
        val future = ScheduledTaskSchedule(
            kind = ScheduledTaskTriggerKind.ONCE,
            triggerAtEpochMs = at(2026, 1, 5, 11, 0),
        )
        assertEquals(at(2026, 1, 5, 11, 0), ScheduledTaskScheduleCalculator.computeNextRunAt(future, now, defaultZone = zone))
        val past = future.copy(triggerAtEpochMs = at(2026, 1, 5, 9, 0))
        assertNull(ScheduledTaskScheduleCalculator.computeNextRunAt(past, now, defaultZone = zone))
    }

    @Test
    fun dailyRollsToNextDayWhenTimePassed() {
        val now = at(2026, 1, 5, 10, 0)
        val schedule = ScheduledTaskSchedule(kind = ScheduledTaskTriggerKind.DAILY, hour = 9, minute = 30)
        assertEquals(at(2026, 1, 6, 9, 30), ScheduledTaskScheduleCalculator.computeNextRunAt(schedule, now, defaultZone = zone))
    }

    @Test
    fun weekdaysSkipsWeekend() {
        // 2026-01-09 是周五
        val now = at(2026, 1, 9, 10, 0)
        val schedule = ScheduledTaskSchedule(kind = ScheduledTaskTriggerKind.WEEKDAYS, hour = 9, minute = 0)
        assertEquals(at(2026, 1, 12, 9, 0), ScheduledTaskScheduleCalculator.computeNextRunAt(schedule, now, defaultZone = zone))
    }

    @Test
    fun weeklyPicksSelectedWeekday() {
        // 2026-01-05 是周一，选周三
        val now = at(2026, 1, 5, 10, 0)
        val schedule = ScheduledTaskSchedule(
            kind = ScheduledTaskTriggerKind.WEEKLY,
            hour = 8,
            minute = 15,
            daysOfWeek = setOf(3),
        )
        assertEquals(at(2026, 1, 7, 8, 15), ScheduledTaskScheduleCalculator.computeNextRunAt(schedule, now, defaultZone = zone))
    }

    @Test
    fun intervalRespectsMinimumAndStep() {
        val now = at(2026, 1, 5, 10, 0)
        val schedule = ScheduledTaskSchedule(kind = ScheduledTaskTriggerKind.INTERVAL, intervalMinutes = 10)
        assertEquals(now + 10 * 60_000L, ScheduledTaskScheduleCalculator.computeNextRunAt(schedule, now, defaultZone = zone))
        val tooSmall = schedule.copy(intervalMinutes = 1)
        assertEquals(now + 5 * 60_000L, ScheduledTaskScheduleCalculator.computeNextRunAt(tooSmall, now, defaultZone = zone))
    }

    @Test
    fun cronNextRunAndValidation() {
        val now = at(2026, 1, 9, 10, 0)
        val schedule = ScheduledTaskSchedule(kind = ScheduledTaskTriggerKind.CRON, cronExpression = "0 9 * * 1-5")
        assertEquals(at(2026, 1, 12, 9, 0), ScheduledTaskScheduleCalculator.computeNextRunAt(schedule, now, defaultZone = zone))
        assertNull(ScheduledTaskScheduleCalculator.validateSchedule(schedule, now, zone))
        val bad = schedule.copy(cronExpression = "not a cron")
        assertNotNull(ScheduledTaskScheduleCalculator.validateSchedule(bad, now, zone))
        assertNull(ScheduledTaskScheduleCalculator.parseCron("not a cron"))
    }

    @Test
    fun validateRejectsInvalidIntervalAndEmptyWeeklyDays() {
        val now = at(2026, 1, 5, 10, 0)
        val smallInterval = ScheduledTaskSchedule(kind = ScheduledTaskTriggerKind.INTERVAL, intervalMinutes = 3)
        assertNotNull(ScheduledTaskScheduleCalculator.validateSchedule(smallInterval, now, zone))
        val noDays = ScheduledTaskSchedule(kind = ScheduledTaskTriggerKind.WEEKLY, daysOfWeek = emptySet())
        assertNotNull(ScheduledTaskScheduleCalculator.validateSchedule(noDays, now, zone))
        val okWeekly = ScheduledTaskSchedule(kind = ScheduledTaskTriggerKind.WEEKLY, daysOfWeek = setOf(1, 3))
        assertNull(ScheduledTaskScheduleCalculator.validateSchedule(okWeekly, now, zone))
    }

    @Test
    fun describeScheduleCoversAllKinds() {
        val kinds = listOf(
            ScheduledTaskSchedule(kind = ScheduledTaskTriggerKind.ONCE, triggerAtEpochMs = at(2026, 1, 5, 11, 0)),
            ScheduledTaskSchedule(kind = ScheduledTaskTriggerKind.DAILY, hour = 9, minute = 0),
            ScheduledTaskSchedule(kind = ScheduledTaskTriggerKind.WEEKDAYS, hour = 9, minute = 0),
            ScheduledTaskSchedule(kind = ScheduledTaskTriggerKind.WEEKLY, daysOfWeek = setOf(1, 3)),
            ScheduledTaskSchedule(kind = ScheduledTaskTriggerKind.INTERVAL, intervalMinutes = 60),
            ScheduledTaskSchedule(kind = ScheduledTaskTriggerKind.CRON, cronExpression = "0 9 * * 1-5"),
        )
        kinds.forEach { s ->
            val text = ScheduledTaskScheduleCalculator.describeSchedule(s, zone)
            assertTrue("descriptor blank for ${s.kind}", text.isNotBlank())
        }
    }
}
