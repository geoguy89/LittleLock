package com.littlelock.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/** March 2026: the 5th is a Thursday, the 6th a Friday. */
class LockWarningTest {

    private val utc = TimeZone.getTimeZone("UTC")
    private fun at(day: Int, hour: Int, minute: Int = 0): Long =
        Calendar.getInstance(utc).apply { clear(); set(2026, Calendar.MARCH, day, hour, minute) }.timeInMillis

    private val s = TimeLimit.Settings()           // bedtime 8 PM - 7 AM

    @Test
    fun bedtime_is_the_next_lock_in_the_evening() {
        val up = TimeLimit.nextLock(s, at(5, 19, 50), utc)!!
        assertEquals(at(5, 20), up.at)
        assertEquals(TimeLimit.Coming.BEDTIME, up.what)
        assertNull(TimeLimit.nextLock(s, at(5, 21), utc))                        // already locked: nothing to warn about
        assertEquals(at(5, 20), TimeLimit.nextLock(s, at(5, 7, 30), utc)!!.at)  // in the morning: tonight\'s
    }

    @Test
    fun weekend_bedtime_is_used_on_friday() {
        val wk = s.copy(bedWeekendOn = true, bedWeekendStartMin = 21 * 60, bedWeekendEndMin = 8 * 60)
        assertEquals(at(6, 21), TimeLimit.nextLock(wk, at(6, 19), utc)!!.at)
    }

    @Test
    fun the_daily_limit_or_an_extension_can_come_first() {
        val limit = s.copy(limitOn = true, limitMinutes = 60, usedMs = 55 * 60_000L)
        val up = TimeLimit.nextLock(limit, at(5, 15), utc)!!
        assertEquals(TimeLimit.Coming.LIMIT, up.what)
        assertEquals(at(5, 15, 5), up.at)
        val ext = s.copy(extendedUntil = at(5, 20, 10))                          // extended past bedtime
        val e = TimeLimit.nextLock(ext, at(5, 20, 5), utc)!!
        assertEquals(TimeLimit.Coming.EXTENSION_END, e.what)
        assertEquals(at(5, 20, 10), e.at)
        assertNull(TimeLimit.nextLock(s.copy(bedOn = false), at(5, 19), utc))
    }

    @Test
    fun status_says_when_it_locks_next() {
        val st = RemoteCommands.status(s, at(5, 18, 40), utc)
        assertTrue(st, st.contains("Next lock: 8:00 PM - bedtime (in 1 h 20 min)"))
        assertTrue(RemoteCommands.status(s, at(5, 21), utc).contains("Bedtime lockdown until 7:00 AM"))
    }

    @Test
    fun the_clock_notes_and_dimming() {
        assertEquals("10 min", LockWarning.clockText(10 * 60_000L))
        assertEquals("2 min", LockWarning.clockText(61_000L))
        assertEquals("45 s", LockWarning.clockText(45_000L))
        assertEquals(0f, LockWarning.dimFor(2 * 60_000L))
        assertTrue(LockWarning.dimFor(30_000L) in 0.2f..0.35f)
        assertEquals(LockWarning.MAX_DIM, LockWarning.dimFor(LockWarning.DARK_MS), 0.001f)   // a minute of slow dimming...
        assertEquals(LockWarning.MAX_DARK, LockWarning.dimFor(0L), 0.001f)                    // ...then nearly dark for the good-night page
        assertEquals(5, LockWarning.noteDue(4 * 60_000L, emptySet()))
        assertNull(LockWarning.noteDue(4 * 60_000L, setOf(5)))
        assertEquals(1, LockWarning.noteDue(50_000L, setOf(5)))
        assertNull(LockWarning.noteDue(8 * 60_000L, emptySet()))
        assertEquals(10, LockWarning.fadeIndex(10, 90_000L))                     // sound untouched before the last minute
        assertEquals(5, LockWarning.fadeIndex(10, 30_000L))
        assertEquals(0, LockWarning.fadeIndex(10, 0L))
        assertTrue(LockWarning.noteText(TimeLimit.Coming.BEDTIME, 5).contains("Bedtime in 5 minutes"))
    }
}
