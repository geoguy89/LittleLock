package com.littlelock.app

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Screen time: a daily limit, a "lock now", and an extension the parent grants until a clock time. Plain numbers in, a decision
 * out, so every rule can be tested without a tablet.
 *
 *  - extended: until the chosen time everything is open, whatever else is set
 *  - locked now: the tablet stays locked until the parent extends or unlocks it
 *  - bedtime: every night from the start time until the morning time everything is off (on by default: 8 PM until 7 AM);
 *    Friday and Saturday nights can have their own, later times (off by default)
 *  - daily limit: when the minutes used today reach the limit the tablet locks (and stays locked until tomorrow or an extension)
 */
object TimeLimit {

    enum class Why { OPEN, LIMIT, FORCED, BEDTIME }

    data class Settings(
        val limitOn: Boolean = false,
        val limitMinutes: Int = 60,
        val usedMs: Long = 0L,
        val forceLock: Boolean = false,
        val extendedUntil: Long = 0L,
        val bedOn: Boolean = true,
        val bedStartMin: Int = DEFAULT_BED_START,            // minutes after midnight
        val bedEndMin: Int = DEFAULT_BED_END,                // minutes after midnight: the tablet wakes up at this time
        val summaryMin: Int = DEFAULT_SUMMARY,               // minutes after midnight: when the daily summary goes to Discord
        val dayStartMin: Int = 0,                            // minutes after midnight: when "today" (used time, app use) starts over
        val volumeMax: Int = VolumeLock.OFF,                 // the loudest the media volume may go, in percent (OFF = no volume lock); tablet-wide
        val bedWeekendOn: Boolean = false,                   // Friday and Saturday nights have their own times (else every night is the same)
        val bedWeekendStartMin: Int = DEFAULT_WEEKEND_START,
        val bedWeekendEndMin: Int = DEFAULT_WEEKEND_END,
        /** A wrong-PIN penalty with no daily limit: today's bedtime starts this many minutes early (worked out each time, not saved). */
        val bedEarlyMin: Int = 0
    ) {
        /** How long the nightly lockdown lasts, from the start time to the morning time (across midnight if need be). */
        val bedMinutes: Int get() = span(bedStartMin, bedEndMin)

        /** How long the Friday / Saturday night lockdown lasts. */
        val bedWeekendMinutes: Int get() = span(bedWeekendStartMin, bedWeekendEndMin)
    }

    private fun span(start: Int, end: Int) = (end - start + 24 * 60) % (24 * 60)

    /** A night is a weekend night when it starts on a Friday or a Saturday (no school the next morning). */
    fun isWeekendNight(dayOfWeek: Int): Boolean = dayOfWeek == Calendar.FRIDAY || dayOfWeek == Calendar.SATURDAY

    enum class BedProblem { SAME_TIME, TOO_SHORT }

    /** Why a bedtime of [start] to [end] can't be used, or null when it is fine. */
    fun bedProblem(start: Int, end: Int): BedProblem? = when {
        start == end -> BedProblem.SAME_TIME
        span(start, end) < MIN_BED -> BedProblem.TOO_SHORT
        else -> null
    }

    /** The first problem with either bedtime that is in use, or null. */
    fun bedProblem(s: Settings): BedProblem? = if (!s.bedOn) null
        else bedProblem(s.bedStartMin, s.bedEndMin) ?: if (s.bedWeekendOn) bedProblem(s.bedWeekendStartMin, s.bedWeekendEndMin) else null

    /** "8:00 PM to 7:00 AM every night", or with weekend times "8:00 PM to 7:00 AM Sun-Thu nights, 9:00 PM to 8:00 AM Fri & Sat nights". */
    fun bedText(s: Settings): String {
        if (!s.bedOn) return "off"
        val week = "${minuteOfDayText(s.bedStartMin)} to ${minuteOfDayText(s.bedEndMin)}"
        if (!s.bedWeekendOn) return "$week every night"
        return "$week Sun-Thu nights, ${minuteOfDayText(s.bedWeekendStartMin)} to ${minuteOfDayText(s.bedWeekendEndMin)} Fri & Sat nights"
    }

    /** [bedEndsAt] is when the nightly lockdown ends while it is the reason for the lock (else 0). */
    class State(val locked: Boolean, val why: Why, val remainingMs: Long, val extendedUntil: Long, val bedEndsAt: Long = 0L)

    const val MIN_LIMIT = 5
    const val MAX_LIMIT = 720
    const val DEFAULT_BED_START = 20 * 60
    const val DEFAULT_BED_END = 7 * 60
    const val DEFAULT_SUMMARY = 23 * 60 + 59
    const val DEFAULT_WEEKEND_START = 21 * 60
    const val DEFAULT_WEEKEND_END = 8 * 60
    const val MIN_BED = 30
    const val MAX_BED = 23 * 60

    /** What is about to lock the tablet: bedtime starting, the daily limit running out, or the end of an extension. */
    enum class Coming { BEDTIME, LIMIT, EXTENSION_END }

    class Upcoming(val at: Long, val what: Coming)

    /** When tonight's (or, after it has started, tomorrow's) bedtime starts - the weekend time on Friday and Saturday nights; 0 when off. */
    fun nextBedStart(s: Settings, now: Long, tz: TimeZone = TimeZone.getDefault()): Long {
        if (!s.bedOn) return 0L
        for (dayOffset in 0..2) {
            val c = Calendar.getInstance(tz)
            c.timeInMillis = now
            c.add(Calendar.DAY_OF_YEAR, dayOffset)
            val weekend = s.bedWeekendOn && isWeekendNight(c.get(Calendar.DAY_OF_WEEK))
            val start = (if (weekend) s.bedWeekendStartMin else s.bedStartMin).coerceIn(0, 24 * 60 - 1)
            c.set(Calendar.HOUR_OF_DAY, start / 60)
            c.set(Calendar.MINUTE, start % 60)
            c.set(Calendar.SECOND, 0)
            c.set(Calendar.MILLISECOND, 0)
            if (c.timeInMillis > now) return c.timeInMillis
        }
        return 0L
    }

    /**
     * The next time the tablet will lock by itself, if it is open now: the end of an extension (when the tablet is locked after it),
     * otherwise bedtime starting or the daily limit running out (counting as if the child keeps playing), whichever comes first.
     */
    fun nextLock(s: Settings, now: Long, tz: TimeZone = TimeZone.getDefault()): Upcoming? {
        if (state(s, now, tz).locked) return null
        if (s.extendedUntil > now) {
            return if (state(s, s.extendedUntil, tz).locked) Upcoming(s.extendedUntil, Coming.EXTENSION_END) else null
        }
        val bed = nextBedStart(s, now, tz).takeIf { it > 0 }?.let { Upcoming(it - s.bedEarlyMin * 60_000L, Coming.BEDTIME) }
        val limit = if (s.limitOn) Upcoming(now + (s.limitMinutes * 60_000L - s.usedMs).coerceAtLeast(0L), Coming.LIMIT) else null
        return listOfNotNull(bed, limit).minByOrNull { it.at }
    }

    /** When the nightly lockdown that covers [now] ends, or 0 when [now] is not inside one. */
    fun bedEnd(s: Settings, now: Long, tz: TimeZone = TimeZone.getDefault()): Long {
        if (!s.bedOn) return 0L
        var end = 0L
        for (dayOffset in intArrayOf(0, -1)) {                      // tonight's window, or last night's that runs past midnight
            val c = Calendar.getInstance(tz)
            c.timeInMillis = now
            c.add(Calendar.DAY_OF_YEAR, dayOffset)
            val weekend = s.bedWeekendOn && isWeekendNight(c.get(Calendar.DAY_OF_WEEK))
            val start = (if (weekend) s.bedWeekendStartMin else s.bedStartMin).coerceIn(0, 24 * 60 - 1)
            val len = (if (weekend) s.bedWeekendMinutes else s.bedMinutes).coerceIn(MIN_BED, MAX_BED) * 60_000L
            c.set(Calendar.HOUR_OF_DAY, start / 60)
            c.set(Calendar.MINUTE, start % 60)
            c.set(Calendar.SECOND, 0)
            c.set(Calendar.MILLISECOND, 0)
            val begin = c.timeInMillis
            if (now >= begin && now < begin + len) end = maxOf(end, begin + len)    // two nights can overlap: the later end wins
        }
        return end
    }

    fun state(s: Settings, now: Long, tz: TimeZone = TimeZone.getDefault()): State {
        val limitMs = s.limitMinutes * 60_000L
        if (s.extendedUntil > now) {
            return State(false, Why.OPEN, if (s.limitOn) (limitMs - s.usedMs).coerceAtLeast(0) else Long.MAX_VALUE, s.extendedUntil)
        }
        if (s.forceLock) return State(true, Why.FORCED, 0L, s.extendedUntil)
        if (s.bedOn && s.bedEarlyMin > 0) {
            // a wrong-PIN penalty: tonight's bedtime starts early
            val start = nextBedStart(s, now, tz)
            if (start > 0 && now >= start - s.bedEarlyMin * 60_000L) return State(true, Why.BEDTIME, 0L, s.extendedUntil, bedEnd(s, start, tz))
        }
        val bedEnds = bedEnd(s, now, tz)
        if (bedEnds > 0) return State(true, Why.BEDTIME, 0L, s.extendedUntil, bedEnds)
        if (s.limitOn && s.usedMs >= limitMs) return State(true, Why.LIMIT, 0L, s.extendedUntil)
        return State(false, Why.OPEN, if (s.limitOn) limitMs - s.usedMs else Long.MAX_VALUE, s.extendedUntil)
    }

    /** Count [deltaMs] of screen time - only while the tablet is open and a limit is set. */
    fun addUsage(s: Settings, deltaMs: Long, now: Long, tz: TimeZone = TimeZone.getDefault()): Settings =
        if (!s.limitOn || state(s, now, tz).locked || deltaMs <= 0) s else s.copy(usedMs = s.usedMs + deltaMs)

    /** The next time the clock shows [hour]:[minute], strictly after [now] (today if it is still ahead, otherwise tomorrow). */
    fun nextOccurrence(now: Long, hour: Int, minute: Int, tz: TimeZone = TimeZone.getDefault()): Long {
        val c = Calendar.getInstance(tz)
        c.timeInMillis = now
        c.set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
        c.set(Calendar.MINUTE, minute.coerceIn(0, 59))
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        if (c.timeInMillis <= now) c.add(Calendar.DAY_OF_YEAR, 1)
        return c.timeInMillis
    }

    /** "8:00 PM" for a time given as minutes after midnight. */
    fun minuteOfDayText(minutes: Int): String {
        val h = (minutes / 60) % 24
        val ap = if (h < 12) "AM" else "PM"
        return "${if (h % 12 == 0) 12 else h % 12}:${"%02d".format(minutes % 60)} $ap"
    }

    fun clockText(ms: Long, tz: TimeZone = TimeZone.getDefault()): String =
        SimpleDateFormat("h:mm a", Locale.US).apply { timeZone = tz }.format(ms)

    /** "1 h 5 min", "23 min", "under a minute". */
    fun durationText(ms: Long): String {
        val minutes = (ms / 60_000L).toInt()
        return when {
            minutes <= 0 -> "under a minute"
            minutes < 60 -> "$minutes min"
            minutes % 60 == 0 -> "${minutes / 60} h"
            else -> "${minutes / 60} h ${minutes % 60} min"
        }
    }
}
