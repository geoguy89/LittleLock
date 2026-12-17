package com.littlelock.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PenaltyTest {

    private val ctx get() = TestApps.context
    private val day = 24 * 60 * 60_000L

    @Test
    fun off_by_default_then_a_warning_then_time_off_tomorrow() {
        assertNull(Penalty.strike(ctx))                                   // off: nothing happens
        Penalty.setOn(ctx, true)
        val now = 1_800_000_000_000L
        val first = Penalty.strike(ctx, now)!!
        assertTrue(first.warn)
        assertEquals(0, first.minutes)
        assertEquals(30, Penalty.strike(ctx, now + 1000)!!.minutes)      // the next try: 30 minutes
        val third = Penalty.strike(ctx, now + 2000)!!
        assertEquals(60, third.minutes)                                   // then an hour for every try
        assertEquals(90, third.tomorrowTotal)
        assertEquals(60, Penalty.strike(ctx, now + 3000)!!.minutes)
        // tomorrow starts with it as time already used
        val tomorrow = Preferences.today(ctx, now + day)
        assertEquals(150 * 60_000L, Penalty.startingUsedMs(ctx, Penalty.TABLET, tomorrow))
        assertEquals(0L, Penalty.startingUsedMs(ctx, Penalty.TABLET, Preferences.today(ctx, now)))   // not today
        Penalty.clear(ctx)
        assertEquals(0L, Penalty.startingUsedMs(ctx, Penalty.TABLET, tomorrow))
    }

    @Test
    fun the_new_day_begins_with_the_penalty_used_up() {
        Penalty.setOn(ctx, true)
        Preferences.saveTimeSettings(ctx, TimeLimit.Settings(limitOn = true, limitMinutes = 120, bedOn = false))
        val now = System.currentTimeMillis()
        repeat(3) { Penalty.strike(ctx, now) }                           // warning, 30, 60
        val t = Preferences.timeSettings(ctx, now + day)
        assertEquals(90 * 60_000L, t.usedMs)
        assertEquals(30 * 60_000L, TimeLimit.state(t, now + day).remainingMs)
    }

    @Test
    fun after_four_tries_the_final_message_and_the_pad_is_off_until_tomorrow() {
        Penalty.setOn(ctx, true)
        Preferences.saveTimeSettings(ctx, TimeLimit.Settings(limitOn = true, limitMinutes = 240, bedOn = true, bedStartMin = 20 * 60, bedEndMin = 7 * 60))
        val now = System.currentTimeMillis()
        val strikes = (1..4).map { Penalty.strike(ctx, now)!! }
        assertEquals(listOf(false, false, false, true), strikes.map { it.final })
        assertEquals(150, strikes.last().tomorrowTotal)                    // 30 + 1 h + 1 h = 2 h 30 min
        assertTrue(PinGuard.load(ctx).limitUntil > now)                     // the pad is off...
        val open = TimeLimit.State(false, TimeLimit.Why.OPEN, 0L, 0L)
        assertTrue(PinGuard.isBlocked(PinGuard.load(ctx), now, open))     // ...even in the daytime
        assertTrue(PinGuard.load(ctx).limitUntil <= now + day)             // ...until the new day
        Preferences.resetFailedPins(ctx)                                    // the parent's PIN or  pin reset
        assertFalse(PinGuard.isBlocked(PinGuard.load(ctx), now, open))
    }

    @Test
    fun the_final_message_says_what_tomorrow_looks_like() {
        val utc = java.util.TimeZone.getTimeZone("UTC")
        val seven = 7 * 60 * 60_000L
        val t = Penalty.Tomorrow(penaltyMin = 150, leftMin = 90, limitMin = 240, startAt = seven, endAt = seven + 90 * 60_000L)
        val m = Penalty.defaultFinal(t, utc)
        assertTrue(m, m.contains("penalized 2 h 30 min") && m.contains("only have 1 h 30 min of play time instead of 4 h"))
        assertTrue(m, m.contains("start playing at 7:00 AM, the tablet shuts off at 8:30 AM"))
        assertTrue(m, m.contains("only person to blame is you") && m.contains("parent has been told"))
        Penalty.setFinalMessage(ctx, "No more! {penalty} gone, {left} left, off at {end}.")
        assertEquals("No more! 2 h 30 min gone, 1 h 30 min left, off at 8:30 AM.", Penalty.finalMessage(ctx, t, utc))
        assertEquals(RemoteCommands.Command.Penalty(RemoteCommands.PenaltyPart.LIMIT, limit = 4), RemoteCommands.parse("penalty limit 4"))
        assertEquals(RemoteCommands.Command.Penalty(RemoteCommands.PenaltyPart.FINAL, message = "Done for today, {left} left!"),
            RemoteCommands.parse("penalty final Done for today, {left} left!"))
    }

    @Test
    fun with_no_daily_limit_the_penalty_starts_bedtime_early() {
        val utc = java.util.TimeZone.getTimeZone("UTC")
        val day0 = java.util.Calendar.getInstance(utc).apply { clear(); set(2026, java.util.Calendar.MARCH, 5) }.timeInMillis   // a Thursday
        fun at(d: Int, h: Int, m: Int = 0) = day0 + d * day + h * 3_600_000L + m * 60_000L
        val s = TimeLimit.Settings(bedOn = true, bedStartMin = 20 * 60, bedEndMin = 7 * 60, bedEarlyMin = 150)
        assertFalse(TimeLimit.state(s, at(0, 17, 29), utc).locked)
        val st = TimeLimit.state(s, at(0, 17, 30), utc)                           // 8 PM - 2 h 30 min
        assertTrue(st.locked)
        assertEquals(TimeLimit.Why.BEDTIME, st.why)
        assertEquals(at(1, 7), st.bedEndsAt)                                       // still wakes at 7 AM
        assertEquals(at(0, 17, 30), TimeLimit.nextLock(s, at(0, 12), utc)!!.at)   // the countdown and  status  know
        val t = Penalty.Tomorrow(150, null, null, at(1, 7), null, bedAt = at(1, 20), lockAt = at(1, 17, 30))
        val m = Penalty.defaultFinal(t, utc)
        assertTrue(m, m.contains("Tomorrow the tablet locks down at 5:30 PM instead of 8:00 PM."))
        Penalty.setFinalMessage(ctx, "Locks at {lock}.")
        assertEquals("Locks at 5:30 PM.", Penalty.finalMessage(ctx, t, utc))
    }

    @Test
    fun the_penalty_day_gets_the_early_bedtime_and_the_used_time_stays_honest() {
        Penalty.setOn(ctx, true)
        Preferences.saveTimeSettings(ctx, TimeLimit.Settings(limitOn = false, bedOn = true, bedStartMin = 20 * 60, bedEndMin = 7 * 60))
        val now = System.currentTimeMillis()
        repeat(3) { Penalty.strike(ctx, now) }                                     // warning, 30, 60
        val tomorrow = Preferences.timeSettings(ctx, now + day)
        assertEquals(90, tomorrow.bedEarlyMin)
        assertEquals(0L, tomorrow.usedMs)                                          // not counted as used (there is no limit)
        assertEquals(0, Preferences.timeSettings(ctx, now).bedEarlyMin)           // not today
        // with a daily limit as well, bedtime still takes it (the parent's choice): an earlier bedtime, nothing used up
        Preferences.saveTimeSettings(ctx, TimeLimit.Settings(limitOn = true, limitMinutes = 120, bedOn = true, bedStartMin = 20 * 60, bedEndMin = 7 * 60))
        val both = Preferences.timeSettings(ctx, now + day)
        assertEquals(90, both.bedEarlyMin)
        assertEquals(0L, both.usedMs)
    }

    @Test
    fun bedtime_by_default_or_the_daily_limit_if_the_parent_chooses() {
        assertEquals(Penalty.Target.BEDTIME, Penalty.target(ctx))
        assertTrue(Penalty.usesBedtime(ctx, limitOn = true, bedOn = true))         // both set: bedtime (the default)
        assertTrue(Penalty.usesLimit(ctx, limitOn = true, bedOn = false))          // no bedtime: the daily limit
        Penalty.setTarget(ctx, Penalty.Target.LIMIT)
        assertTrue(Penalty.usesLimit(ctx, limitOn = true, bedOn = true))           // the parent's choice
        assertTrue(Penalty.usesBedtime(ctx, limitOn = false, bedOn = true))        // no limit: bedtime
        Penalty.setOn(ctx, true)
        Preferences.saveTimeSettings(ctx, TimeLimit.Settings(limitOn = true, limitMinutes = 120, bedOn = true, bedStartMin = 20 * 60, bedEndMin = 7 * 60))
        val now = System.currentTimeMillis()
        repeat(2) { Penalty.strike(ctx, now) }                                     // warning, 30
        val t = Preferences.timeSettings(ctx, now + day)
        assertEquals(0, t.bedEarlyMin)
        assertEquals(30 * 60_000L, t.usedMs)
        assertEquals(RemoteCommands.Command.Penalty(RemoteCommands.PenaltyPart.FROM_BEDTIME), RemoteCommands.parse("penalty from bedtime"))
        assertEquals(RemoteCommands.Command.Penalty(RemoteCommands.PenaltyPart.FROM_LIMIT), RemoteCommands.parse("penalty from limit"))
        assertEquals(RemoteCommands.Command.Penalty(RemoteCommands.PenaltyPart.LIMIT, limit = 4), RemoteCommands.parse("penalty limit 4"))
    }

    @Test
    fun while_open_it_costs_today_bedtime_moves_earlier_tonight() {
        Penalty.setOn(ctx, true)
        Preferences.saveTimeSettings(ctx, TimeLimit.Settings(limitOn = false, bedOn = true, bedStartMin = 20 * 60, bedEndMin = 7 * 60))
        val now = System.currentTimeMillis()
        Penalty.strike(ctx, now, open = true)                                        // warning
        val k = Penalty.strike(ctx, now, open = true)!!                              // 30 min
        assertTrue(k.today)
        assertEquals(30, Preferences.timeSettings(ctx, now).bedEarlyMin)             // tonight, not tomorrow
        assertEquals(0, Preferences.timeSettings(ctx, now + day).bedEarlyMin)
        val locked = Penalty.strike(ctx, now, open = false)!!                         // typed while locked: tomorrow
        assertFalse(locked.today)
        assertEquals(60, Preferences.timeSettings(ctx, now + day).bedEarlyMin)
        Penalty.setTodayOn(ctx, false)
        assertFalse(Penalty.strike(ctx, now, open = true)!!.today)                    // switched off: always tomorrow
    }

    @Test
    fun while_open_with_the_daily_limit_it_is_used_up_now_and_given_back_on_clear() {
        Penalty.setOn(ctx, true)
        Penalty.setTarget(ctx, Penalty.Target.LIMIT)
        val now = System.currentTimeMillis()
        Preferences.saveTimeSettings(ctx, TimeLimit.Settings(limitOn = true, limitMinutes = 120, bedOn = false), now)
        Penalty.strike(ctx, now, open = true)
        Penalty.strike(ctx, now, open = true)                                         // 30 min off today
        assertEquals(30 * 60_000L, Preferences.timeSettings(ctx, now).usedMs)
        val o = Penalty.outlook(ctx, now, 30, today = true)
        assertEquals(90, o.leftMin)
        Penalty.clear(ctx, now)
        assertEquals(0L, Preferences.timeSettings(ctx, now).usedMs)                   // forgiven: the time comes back
        assertEquals(mapOf("20261218" to 30), Penalty.parsePending("20261218|30"))   // the older one-day form still reads
        assertEquals(mapOf("a" to 1, "b" to 2), Penalty.parsePending("a|1;b|2"))
    }

    @Test
    fun tiers_and_the_standard_message() {
        assertEquals(listOf(15, 45), Penalty.parseTiers("15,45"))
        assertNull(Penalty.parseTiers("0"))
        assertEquals(0, Penalty.minutesFor(1, listOf(30, 60)))
        assertEquals(30, Penalty.minutesFor(2, listOf(30, 60)))
        assertEquals(60, Penalty.minutesFor(5, listOf(30, 60)))
        val m = Penalty.defaultMessage(listOf(30, 60))
        assertTrue(m, m.contains("30 min") && m.contains("1 h"))
        Penalty.setMessage(ctx, "No more tries, buddy!")
        assertEquals("No more tries, buddy!", Penalty.message(ctx))
        Penalty.setMessage(ctx, null)
        assertTrue(Penalty.message(ctx).startsWith("That isn't the parent PIN"))
    }

    @Test
    fun discord_commands() {
        assertEquals(RemoteCommands.Command.Penalty(RemoteCommands.PenaltyPart.ON), RemoteCommands.parse("penalty on"))
        assertEquals(RemoteCommands.Command.Penalty(RemoteCommands.PenaltyPart.TIERS, tiers = listOf(30, 60)), RemoteCommands.parse("penalty 30 60"))
        assertEquals(RemoteCommands.Command.Penalty(RemoteCommands.PenaltyPart.TIERS, tiers = listOf(15, 60)), RemoteCommands.parse("penalty 15m 1h"))
        // the message keeps the parent's capitals
        assertEquals(RemoteCommands.Command.Penalty(RemoteCommands.PenaltyPart.MESSAGE, message = "Stop! Ask Dad instead."),
            RemoteCommands.parse("penalty message Stop! Ask Dad instead."))
        assertEquals(RemoteCommands.Command.Penalty(RemoteCommands.PenaltyPart.MESSAGE, message = null), RemoteCommands.parse("penalty message default"))
        assertTrue(RemoteCommands.parse("penalty banana") is RemoteCommands.Command.Invalid)
        assertEquals(RemoteCommands.Command.ParentButton(false), RemoteCommands.parse("parent button off"))
        assertEquals(RemoteCommands.Command.ParentButton(true), RemoteCommands.parse("parent button on"))
        assertNull(RemoteCommands.parse("parent teacher night"))           // chat
        assertTrue(RemoteCommands.isQuestion(RemoteCommands.Command.ParentButton(null)))
        assertFalse(RemoteCommands.isQuestion(RemoteCommands.Command.ParentButton(false)))
    }

    @Test
    fun the_parent_button_is_shown_by_default_and_hidden_only_in_kid_mode() {
        assertTrue(Preferences.isParentButton(ctx))
        Preferences.setKidMode(ctx, true)
        Preferences.setParentButton(ctx, false)
        assertTrue(Preferences.parentButtonHidden(ctx))
        Preferences.setKidMode(ctx, false)
        assertFalse(Preferences.parentButtonHidden(ctx))
    }
}
