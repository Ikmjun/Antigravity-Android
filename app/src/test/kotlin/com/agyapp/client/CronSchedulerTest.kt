package com.agyapp.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class CronSchedulerTest {

    @Test
    fun everyTwoMinutesAdvancesCorrectly() {
        val base = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 8, 10, 1, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val next = CronScheduler.nextTrigger("*/2 * * * *", base)
        assertNotNull(next)
        val cal = Calendar.getInstance().apply { timeInMillis = next!! }
        assertEquals(10, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(2, cal.get(Calendar.MINUTE))
    }

    @Test
    fun weekdayNineAmSkipsWeekend() {
        // 2026-12-05 is Saturday
        val sat = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 5, 10, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val next = CronScheduler.nextTrigger("0 9 * * 1-5", sat)
        assertNotNull(next)
        val cal = Calendar.getInstance().apply { timeInMillis = next!! }
        assertEquals(Calendar.MONDAY, cal.get(Calendar.DAY_OF_WEEK))
        assertEquals(9, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, cal.get(Calendar.MINUTE))
    }

    @Test
    fun sundayLateNightMatches() {
        val base = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 6, 20, 0, 0) // Sunday
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val next = CronScheduler.nextTrigger("30 23 * * 0", base)
        assertNotNull(next)
        val cal = Calendar.getInstance().apply { timeInMillis = next!! }
        assertEquals(Calendar.SUNDAY, cal.get(Calendar.DAY_OF_WEEK))
        assertEquals(23, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(30, cal.get(Calendar.MINUTE))
        assertTrue(next!! > base)
    }

    @Test
    fun invalidCronReturnsNull() {
        assertNull(CronScheduler.nextTrigger("not a cron"))
        assertNull(CronScheduler.nextTrigger("99 * * * *"))
        assertNull(CronScheduler.nextTrigger("* * *"))
    }
}
