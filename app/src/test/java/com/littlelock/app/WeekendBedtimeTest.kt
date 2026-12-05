package com.littlelock.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/** March 2026: the 5th is a Thursday, the 6th a Friday, the 7th a Saturday, the 8th a Sunday. */
class WeekendBedtimeTest {

    private val utc = TimeZone.getTimeZone("UTC")

    private fun at(day: Int, hour: Int, minute: Int = 0): Long =
        Calendar.getInstance(utc).apply { clear(); set(2026, Calendar.MARCH, day, hour, minute) }.timeInMillis

    // school nights 8 PM - 7 AM, Friday and Saturday nights 9:30 PM - 9 AM
    private val s = TimeLimit.Settings(bedWeekendOn = true, bedWeekendStartMin = 21 * 60 + 30, bedWeekendEndMin = 9 * 60)

    private fun locked(st: TimeLimit.Settings, t: Long) = TimeLimit.state(st, t, utc).locked

    @Test
    fun off_by_default_so_every_night_is_the_same() {
        val d = TimeLimit.Settings()
        assertFalse(d.bedWeekendOn)
        assertTrue(locked(d, at(6, 20, 30)))                   // Friday 8:30 PM: usual bedtime
        assertEquals(at(7, 7), TimeLimit.state(d, at(7, 1), utc).bedEndsAt)
    }

    @Test
    fun thursday_night_uses_the_school_night_times() {
        assertTrue(locked(s, at(5, 20)))
        assertEquals(at(6, 7), TimeLimit.state(s, at(6, 6), utc).bedEndsAt)   // Friday morning wake-up is the school one
        assertFalse(locked(s, at(6, 7)))
    }

    @Test
    fun friday_and_saturday_nights_use_the_weekend_times() {
        assertFalse(locked(s, at(6, 20, 30)))                  // Friday 8:30 PM: still open
        assertTrue(locked(s, at(6, 21, 30)))
        assertEquals(at(7, 9), TimeLimit.state(s, at(7, 8), utc).bedEndsAt)   // sleeps in until 9 on Saturday
        assertFalse(locked(s, at(7, 9)))
        assertFalse(locked(s, at(7, 21)))                      // Saturday 9 PM: open
        assertTrue(locked(s, at(7, 22)))
        assertTrue(locked(s, at(8, 8, 30)))                    // Sunday morning: still Saturday night's
        assertFalse(locked(s, at(8, 9)))
    }

    @Test
    fun sunday_night_is_a_school_night_again() {
        assertTrue(locked(s, at(8, 20)))
        assertEquals(at(9, 7), TimeLimit.state(s, at(8, 20), utc).bedEndsAt)
    }

    @Test
    fun weekend_times_are_checked_too() {
        assertNull(TimeLimit.bedProblem(s))
        assertEquals(TimeLimit.BedProblem.SAME_TIME, TimeLimit.bedProblem(s.copy(bedWeekendEndMin = 21 * 60 + 30)))
        assertEquals(TimeLimit.BedProblem.TOO_SHORT, TimeLimit.bedProblem(s.copy(bedWeekendEndMin = 21 * 60 + 40)))
        assertNull(TimeLimit.bedProblem(s.copy(bedWeekendOn = false, bedWeekendEndMin = 21 * 60 + 30)))
    }

    @Test
    fun a_parent_can_set_weekend_bedtime_from_discord() {
        val week = TimeLimit.Settings()
        val c = RemoteCommands.parse("weekend bedtime 9:30pm to 9am")
        assertEquals(RemoteCommands.Command.Bedtime(true, 21 * 60 + 30, 9 * 60, weekend = true), c)
        assertEquals(c, RemoteCommands.parse("bedtime weekend 9:30pm-9am"))
        assertEquals(c, RemoteCommands.parse("weekends 9:30pm to 9am"))
        val r = RemoteCommands.apply(week, c!!, at(5, 12), utc)
        assertTrue(r.settings.bedWeekendOn)
        assertEquals(20 * 60, r.settings.bedStartMin)            // school nights unchanged
        assertEquals(21 * 60 + 30, r.settings.bedWeekendStartMin)
        assertTrue(r.reply.contains("9:30 PM to 9:00 AM"))
        assertTrue(RemoteCommands.settingsText(r.settings).contains("8:00 PM to 7:00 AM Sun-Thu nights, 9:30 PM to 9:00 AM Fri & Sat nights"))

        val off = RemoteCommands.apply(r.settings, RemoteCommands.parse("weekend bedtime off")!!, at(5, 12), utc)
        assertFalse(off.settings.bedWeekendOn)
        assertTrue(off.settings.bedOn)                           // only the weekend times go, bedtime stays
    }

    @Test
    fun school_night_words_change_the_usual_times() {
        assertEquals(RemoteCommands.Command.Bedtime(true, 19 * 60 + 30, 7 * 60), RemoteCommands.parse("school nights bedtime 7:30pm to 7am"))
        assertEquals(RemoteCommands.Command.Bedtime(true, 19 * 60 + 30, 7 * 60), RemoteCommands.parse("bedtime weeknights 7:30pm to 7am"))
        val r = RemoteCommands.apply(s, RemoteCommands.parse("bedtime 7:30pm to 7am")!!, at(5, 12), utc)
        assertTrue(r.reply.contains("School nights"))
        assertTrue(r.reply.contains("9:30 PM to 9:00 AM"))
    }

    @Test
    fun ordinary_chat_about_the_weekend_is_ignored() {
        assertNull(RemoteCommands.parse("weekend was fun"))
        assertTrue(RemoteCommands.parse("weekend bedtime whenever") is RemoteCommands.Command.Invalid)
    }
}
