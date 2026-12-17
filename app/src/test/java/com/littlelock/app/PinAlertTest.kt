package com.littlelock.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class PinAlertTest {

    private val utc = TimeZone.getTimeZone("UTC")
    private val now = 1_800_000_000_000L          // a fixed moment
    private val bed = TimeLimit.State(true, TimeLimit.Why.BEDTIME, 0L, 0L, now + 8 * 3_600_000L)
    private val open = TimeLimit.State(false, TimeLimit.Why.OPEN, 0L, 0L)

    @Test
    fun the_first_alert_says_when_it_happened_and_what_the_tablet_was_doing() {
        val t = PinAlert.text(PinGuard.Event.FIRST, PinGuard.State(wrong = 1), bed, now, utc)!!
        assertTrue(t, t.contains("during the bedtime lockdown"))
        assertTrue(t.contains("turns off until the lock ends"))
        // every try is reported with the digits typed; while open there is nothing more to add for the first one
        val tried = PinAlert.tryText("4820", "the parent PIN pad", PinGuard.State(wrong = 1), open, now, utc)
        assertTrue(tried, tried.contains("**4 8 2 0** was typed on the parent PIN pad") && tried.contains("while the tablet was open"))
        assertTrue(PinAlert.text(PinGuard.Event.FIRST, PinGuard.State(wrong = 1), open, now, utc) == null)
    }

    @Test
    fun only_some_tries_send_a_message() {
        assertNull(PinAlert.text(PinGuard.Event.NONE, PinGuard.State(wrong = 2), bed, now, utc))
        val lockout = PinAlert.text(PinGuard.Event.LOCKOUT, PinGuard.State(wrong = 10, lockLenMs = 5 * 60_000L), open, now, utc)!!
        assertTrue(lockout, lockout.contains("10 wrong PINs in a row") && lockout.contains("locked for 5 min"))
        val off = PinAlert.text(PinGuard.Event.BLOCKED, PinGuard.State(wrongLocked = 3, blockedUntil = bed.bedEndsAt), bed, now, utc)!!
        assertTrue(off, off.contains("off until") && off.contains("pin reset"))
    }

    @Test
    fun the_summary_counts_the_tries_and_gives_the_times() {
        val tries = listOf(PinGuard.Try(now, TimeLimit.Why.BEDTIME), PinGuard.Try(now + 35 * 60_000L, TimeLimit.Why.BEDTIME))
        assertEquals("2 wrong PIN tries between 8:00 AM and 8:35 AM", PinAlert.summary(tries, utc))
        val list = PinAlert.triesText(PinGuard.State(tries = tries), now, 0L, true, utc)
        assertTrue(list, list.contains("PIN pad is off") && list.contains("• 8:35 AM - during the bedtime lockdown"))
        assertTrue(PinAlert.triesText(PinGuard.State(), now, 0L, false, utc).contains("No wrong PINs"))
    }

    @Test
    fun the_day_can_start_later_than_midnight() {
        val twoAm = UsageLog.dayKey(now, 0)
        // at 6 AM-start, the small hours still belong to the day before
        val c = java.util.Calendar.getInstance().apply { clear(); set(2026, java.util.Calendar.OCTOBER, 24, 3, 0) }.timeInMillis
        assertEquals("20261023", UsageLog.dayKey(c, 6 * 60))
        assertEquals("20261024", UsageLog.dayKey(c, 0))
        assertTrue(twoAm.length == 8)
    }
}
