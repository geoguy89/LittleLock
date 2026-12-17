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
