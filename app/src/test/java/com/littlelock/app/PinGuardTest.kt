package com.littlelock.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinGuardTest {

    private val t0 = 1_800_000_000_000L
    private val open = TimeLimit.State(false, TimeLimit.Why.OPEN, 0L, 0L)
    private val bedEnds = t0 + 9 * 3_600_000L
    private val bed = TimeLimit.State(true, TimeLimit.Why.BEDTIME, 0L, 0L, bedEnds)
    private val forced = TimeLimit.State(true, TimeLimit.Why.FORCED, 0L, 0L)

    /** [ms] after the start, without a restart. */
    private fun at(ms: Long, boot: Int = 1, elapsed: Long = 10_000L + ms) = PinGuard.Clock(t0 + ms, elapsed, boot)

    private fun wrongs(n: Int, lock: TimeLimit.State, s0: PinGuard.State = PinGuard.State(), c: PinGuard.Clock = at(0)): Pair<PinGuard.State, List<PinGuard.Event>> {
        var s = s0
        val events = mutableListOf<PinGuard.Event>()
        repeat(n) { val (n2, e) = PinGuard.wrong(s, c, lock); s = n2; events += e }
        return s to events
    }

    @Test
    fun every_five_wrong_pins_lock_the_pad_for_longer() {
        val (s5, e5) = wrongs(5, open)
        assertEquals(listOf(PinGuard.Event.FIRST, PinGuard.Event.NONE, PinGuard.Event.NONE, PinGuard.Event.NONE, PinGuard.Event.LOCKOUT), e5)
        assertEquals(60_000L, PinGuard.lockoutRemaining(s5, at(0)))
        assertEquals(0L, PinGuard.lockoutRemaining(s5, at(60_000L)))
        // waiting it out does not start the count over: the next five give 5 minutes, then 15, then an hour (and an hour after that)
        assertEquals(5 * 60_000L, PinGuard.lockoutRemaining(wrongs(5, open, s5, at(60_000L)).first, at(60_000L)))
        assertEquals(listOf(60_000L, 300_000L, 900_000L, 3_600_000L, 3_600_000L), (5..25 step 5).map { PinGuard.lockoutFor(it) })
    }

    @Test
    fun the_right_pin_clears_everything() {
        val (s, _) = wrongs(8, bed)
        val c = PinGuard.clear(s)
        assertEquals(0, c.wrong)
        assertEquals(0L, PinGuard.lockoutRemaining(c, at(0)))
        assertFalse(PinGuard.isBlocked(c, t0, bed))
    }

    @Test
    fun four_wrong_pins_at_bedtime_turn_the_pad_off_until_morning() {
        val (s, events) = wrongs(PinGuard.LOCKED_MAX, bed)
        assertEquals(PinGuard.Event.BLOCKED, events.last())
        assertEquals(bedEnds, s.blockedUntil)
        assertTrue(PinGuard.isBlocked(s, t0 + 3_600_000L, bed))
        assertFalse(PinGuard.isBlocked(s, bedEnds, open))                 // morning: the tablet is open and so is the pad
        assertFalse(PinGuard.isBlocked(PinGuard.tidy(s, open), t0, bed))   // and it does not come back at the next bedtime
    }

    @Test
    fun locked_from_afar_the_pad_stays_off_until_the_tablet_is_unlocked() {
        val (s, _) = wrongs(PinGuard.LOCKED_MAX, forced)
        assertEquals(Long.MAX_VALUE, s.blockedUntil)
        assertTrue(PinGuard.isBlocked(s, t0 + 86_400_000L, forced))
        assertFalse(PinGuard.isBlocked(s, t0, open))
    }

    @Test
    fun wrong_pins_while_open_never_turn_the_pad_off() {
        val (s, _) = wrongs(4, open)
        assertEquals(0L, s.blockedUntil)
        assertEquals(0, s.wrongLocked)
    }

    @Test
    fun changing_the_clock_does_not_end_a_lockout() {
        val (s, _) = wrongs(5, open)
        // the wall clock jumps a day ahead but the tablet has only run 10 seconds more
        assertEquals(50_000L, PinGuard.lockoutRemaining(s, PinGuard.Clock(t0 + 86_400_000L, 20_000L, 1)))
        // restarted (the running clock starts over): the wall clock counts, and a clock set back gives the whole lockout again
        assertEquals(30_000L, PinGuard.lockoutRemaining(s, PinGuard.Clock(t0 + 30_000L, 1_000L, 2)))
        assertEquals(60_000L, PinGuard.lockoutRemaining(s, PinGuard.Clock(t0 - 3_600_000L, 1_000L, 2)))
    }

    @Test
    fun tries_are_kept_for_a_day_and_summed_up_once() {
        val (s, _) = wrongs(4, bed)
        assertEquals(4, PinGuard.unreported(s)!!.size)
        val reported = s.copy(reportedUpTo = t0)
        assertEquals(null, PinGuard.unreported(reported))
        val later = PinGuard.wrong(reported, at(25 * 3_600_000L), open).first
        assertEquals(1, later.tries.size)                                 // the day-old ones are gone
        assertEquals(1, later.wrong)                                      // and after a quiet day the count starts over
    }

    @Test
    fun discord_pin_commands() {
        assertEquals(RemoteCommands.Command.Pin(true), RemoteCommands.parse("pin reset"))
        assertEquals(RemoteCommands.Command.Pin(false), RemoteCommands.parse("pin tries"))
        assertEquals(RemoteCommands.Command.Pin(false), RemoteCommands.parse("pin"))
        assertTrue(RemoteCommands.isQuestion(RemoteCommands.Command.Pin(false)))
        assertFalse(RemoteCommands.isQuestion(RemoteCommands.Command.Pin(true)))
        assertTrue(RemoteCommands.parse("pin banana") is RemoteCommands.Command.Invalid)
    }
}
