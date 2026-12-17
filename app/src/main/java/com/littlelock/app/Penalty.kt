package com.littlelock.app

import android.content.Context

/**
 * Wrong-PIN penalty (off until the parent turns it on, from Discord): the first wrong parent PIN of the day only brings up a warning -
 * the parent's own words, or [defaultMessage]. Every further wrong try that day takes time off **tomorrow's** daily limit: the first
 * of [tiers] (30 minutes) for the next try, then the last (1 hour) for each one after. By default it comes off tomorrow's bedtime (the
 * tablet locks down that much earlier); the parent can choose the daily limit instead ([Target]), where it counts as time already used.
 *
 * Who loses the time: the child signed in (with limits per child), otherwise the tablet.
 */
object Penalty {

    private const val KEY_ON = "penalty_on"
    private const val KEY_TIERS = "penalty_tiers"
    private const val KEY_MSG = "penalty_message"
    private const val KEY_DAY = "penalty_strike_day"           // the day the strikes below were counted
    private const val KEY_STRIKES = "penalty_strikes"
    private const val PENDING = "penalty_pending_"             // + who: "day|minutes" taken off that day
    private const val KEY_LIMIT = "penalty_attempt_limit"
    private const val KEY_FINAL = "penalty_final_message"
    private const val KEY_TARGET = "penalty_target"
    const val DEFAULT_LIMIT = 4

    val DEFAULT_TIERS = listOf(30, 60)
    const val TABLET = "tablet"

    fun isOn(context: Context): Boolean = prefs(context).getBoolean(KEY_ON, false)

    fun setOn(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_ON, on).apply()
    }

    fun tiers(context: Context): List<Int> = parseTiers(prefs(context).getString(KEY_TIERS, null)) ?: DEFAULT_TIERS

    fun setTiers(context: Context, tiers: List<Int>) {
        prefs(context).edit().putString(KEY_TIERS, tiers.joinToString(",")).apply()
    }

    /** "30,60" -> [30, 60]; null when it isn't one to three numbers of minutes between 1 and 12 hours. */
    fun parseTiers(raw: String?): List<Int>? {
        val list = raw?.split(',', ' ')?.filter { it.isNotBlank() }?.map { it.trim().toIntOrNull() ?: return null } ?: return null
        return list.takeIf { it.size in 1..3 && it.all { m -> m in 1..TimeLimit.MAX_LIMIT } }
    }

    /** The warning the child sees after the first wrong PIN: the parent's words, or the standard ones. */
    fun message(context: Context): String = prefs(context).getString(KEY_MSG, null)?.takeIf { it.isNotBlank() } ?: defaultMessage(tiers(context))

    fun customMessage(context: Context): String? = prefs(context).getString(KEY_MSG, null)?.takeIf { it.isNotBlank() }

    /** [text] null or blank: back to the standard words. */
    fun setMessage(context: Context, text: String?) {
        prefs(context).edit().apply { if (text.isNullOrBlank()) remove(KEY_MSG) else putString(KEY_MSG, text.trim()) }.apply()
    }

    fun defaultMessage(tiers: List<Int>): String {
        val first = TimeLimit.durationText(tiers.first() * 60_000L)
        val rest = TimeLimit.durationText(tiers.last() * 60_000L)
        return if (tiers.size == 1 || tiers.first() == tiers.last())
            "That isn't the parent PIN. Please stop: every wrong try from now on takes $first off your play time tomorrow."
        else "That isn't the parent PIN. Please stop: the next wrong try takes $first off your play time tomorrow, and every try after that takes $rest more."
    }

    /** What the [strike]th wrong try of the day costs, in minutes (the 1st only warns). */
    fun minutesFor(strike: Int, tiers: List<Int>): Int = if (strike <= 1) 0 else tiers[(strike - 2).coerceAtMost(tiers.lastIndex)]

    /** What a wrong parent PIN led to: the warning (the first of the day), or [minutes] off tomorrow (and [tomorrowTotal] so far). */
    data class Strike(val warn: Boolean, val minutes: Int, val tomorrowTotal: Int, val who: String, val final: Boolean = false)

    /** A wrong parent PIN was typed: count it, and take its time off tomorrow. Null when the penalty is off. */
    fun strike(context: Context, now: Long = System.currentTimeMillis()): Strike? {
        if (!isOn(context)) return null
        val p = prefs(context)
        val today = Preferences.today(context, now)
        val strikes = (if (p.getString(KEY_DAY, "") == today) p.getInt(KEY_STRIKES, 0) else 0) + 1
        p.edit().putString(KEY_DAY, today).putInt(KEY_STRIKES, strikes).apply()
        val who = who(context)
        val minutes = minutesFor(strikes, tiers(context))
        val tomorrow = Preferences.today(context, now + 24 * 60 * 60_000L)
        val before = pendingMinutes(context, who, tomorrow)
        val total = before + minutes
        if (minutes > 0) p.edit().putString(PENDING + who, "$tomorrow|$total").apply()
        val final = strikes >= attemptLimit(context)
        if (final) {
            // the attempt limit: the PIN pad is off until the new day starts (a parent's  pin reset  turns it back on)
            val until = nextDayStart(context, now)
            PinGuard.update(context) { it.copy(limitUntil = until) }
        }
        return Strike(strikes == 1, minutes, total, who, final)
    }

    /** What the penalty comes off: tomorrow's bedtime (the default - the tablet locks down that much earlier) or the daily limit. */
    enum class Target { BEDTIME, LIMIT }

    fun target(context: Context): Target =
        if (prefs(context).getString(KEY_TARGET, null) == Target.LIMIT.name) Target.LIMIT else Target.BEDTIME

    fun setTarget(context: Context, t: Target) {
        prefs(context).edit().putString(KEY_TARGET, t.name).apply()
    }

    /**
     * Does the penalty start bedtime early, given what is set? The parent's choice when that one is set up, otherwise the other one -
     * so a penalty always does something when there is a bedtime or a daily limit.
     */
    fun usesBedtime(context: Context, limitOn: Boolean, bedOn: Boolean): Boolean = when (target(context)) {
        Target.BEDTIME -> bedOn
        Target.LIMIT -> bedOn && !limitOn
    }

    /** Does it come off the daily limit (as time already used when the new day starts)? */
    fun usesLimit(context: Context, limitOn: Boolean, bedOn: Boolean): Boolean = limitOn && !usesBedtime(context, limitOn, bedOn)

    /** How many wrong parent PINs a day before the pad turns off until tomorrow, with the final message (2 to 10; 4 by default). */
    fun attemptLimit(context: Context): Int = prefs(context).getInt(KEY_LIMIT, DEFAULT_LIMIT).coerceIn(2, 10)

    fun setAttemptLimit(context: Context, n: Int) {
        prefs(context).edit().putInt(KEY_LIMIT, n.coerceIn(2, 10)).apply()
    }

    /** When the next day starts (the parent's "new day at", midnight by default). */
    fun nextDayStart(context: Context, now: Long): Long {
        val m = Preferences.getDayStart(context)
        return TimeLimit.nextOccurrence(now, m / 60, m % 60)
    }

    /** What tomorrow looks like after [totalMinutes] off: the play time left (null: no daily limit), when the tablet wakes, when it would shut off. */
    data class Tomorrow(val penaltyMin: Int, val leftMin: Int?, val limitMin: Int?, val startAt: Long, val endAt: Long?,
                        val bedAt: Long? = null, val lockAt: Long? = null)

    fun tomorrow(context: Context, now: Long, totalMinutes: Int): Tomorrow {
        val s = Preferences.timeSettings(context, now).copy(bedEarlyMin = 0)
        val dayStart = nextDayStart(context, now)
        // the tablet opens at the new day - or, if that falls in the night's bedtime, when bedtime ends
        val start = TimeLimit.bedEnd(s, dayStart).takeIf { it > 0 } ?: dayStart
        // bedtime (the default) or the daily limit, as the parent chose - see [usesBedtime]
        val byLimit = usesLimit(context, s.limitOn, s.bedOn)
        val left = if (byLimit) (s.limitMinutes - totalMinutes).coerceAtLeast(0) else null
        // no daily limit: the penalty starts tomorrow's bedtime early instead
        val bed = if (usesBedtime(context, s.limitOn, s.bedOn)) TimeLimit.nextBedStart(s, start).takeIf { it > 0 } else null
        val lock = bed?.let { maxOf(start, it - totalMinutes * 60_000L) }
        return Tomorrow(totalMinutes, left, if (byLimit) s.limitMinutes else null, start, left?.let { start + it * 60_000L }, bed, lock)
    }

    /** The final message, the parent's own (with {penalty} {left} {start} {end} filled in) or the standard one. */
    fun finalMessage(context: Context, t: Tomorrow, tz: java.util.TimeZone = java.util.TimeZone.getDefault()): String {
        val penalty = TimeLimit.durationText(t.penaltyMin * 60_000L)
        val left = t.leftMin?.let { TimeLimit.durationText(it * 60_000L) } ?: "your usual"
        val start = TimeLimit.clockText(t.startAt, tz)
        val end = t.endAt?.let { TimeLimit.clockText(it, tz) } ?: "-"
        val lock = (t.endAt ?: t.lockAt)?.let { TimeLimit.clockText(it, tz) } ?: "-"
        customFinal(context)?.let {
            return it.replace("{penalty}", penalty).replace("{left}", left).replace("{start}", start).replace("{end}", end).replace("{lock}", lock)
        }
        return defaultFinal(t, tz)
    }

    fun defaultFinal(t: Tomorrow, tz: java.util.TimeZone = java.util.TimeZone.getDefault()): String {
        val penalty = TimeLimit.durationText(t.penaltyMin * 60_000L)
        val tomorrow = when {
            t.leftMin == null && t.lockAt != null && t.bedAt != null ->
                " Tomorrow the tablet locks down at ${TimeLimit.clockText(t.lockAt, tz)} instead of ${TimeLimit.clockText(t.bedAt, tz)}."
            t.leftMin == null -> ""
            t.leftMin <= 0 -> " Tomorrow you have no play time left at all."
            else -> " Tomorrow you'll only have ${TimeLimit.durationText(t.leftMin * 60_000L)} of play time" +
                (if (t.limitMin != null) " instead of ${TimeLimit.durationText(t.limitMin * 60_000L)}" else "") +
                ": if you start playing at ${TimeLimit.clockText(t.startAt, tz)}, the tablet shuts off at ${TimeLimit.clockText(t.endAt!!, tz)}."
        }
        return "You've been penalized $penalty.$tomorrow\n\nThe PIN pad is off until tomorrow. The only person to blame is you - and your parent has been told about the penalty."
    }

    fun customFinal(context: Context): String? = prefs(context).getString(KEY_FINAL, null)?.takeIf { it.isNotBlank() }

    fun setFinalMessage(context: Context, text: String?) {
        prefs(context).edit().apply { if (text.isNullOrBlank()) remove(KEY_FINAL) else putString(KEY_FINAL, text.trim()) }.apply()
    }

    /** The child (with limits per child) or the tablet whose time is at stake. */
    fun who(context: Context): String = if (Profiles.limitsPerChild(context)) Profiles.timeTarget(context).id else TABLET

    /** Minutes taken off [day] for [who] (0 when none). */
    fun pendingMinutes(context: Context, who: String, day: String): Int {
        val raw = prefs(context).getString(PENDING + who, null) ?: return 0
        val (d, m) = raw.split('|').let { (it.getOrNull(0) ?: "") to (it.getOrNull(1)?.toIntOrNull() ?: 0) }
        return if (d == day) m else 0
    }

    /** The used time a new day starts with: today's penalty, if any (never more than the whole day). */
    fun startingUsedMs(context: Context, who: String, day: String): Long = pendingMinutes(context, who, day) * 60_000L

    /** Forget every penalty still to come, and today's count. */
    fun clear(context: Context) {
        val e = prefs(context).edit().remove(KEY_STRIKES)
        prefs(context).all.keys.filter { it.startsWith(PENDING) }.forEach { e.remove(it) }
        e.apply()
    }

    /** "On: 30 min, then 1 h per try. 1 h 30 min comes off tomorrow." for  penalty  and  settings. */
    fun statusText(context: Context, now: Long = System.currentTimeMillis()): String {
        if (!isOn(context)) return "off"
        val t = tiers(context)
        val tomorrow = Preferences.today(context, now + 24 * 60 * 60_000L)
        val due = pendingMinutes(context, who(context), tomorrow)
        val steps = stepsText(t)
        val from = if (target(context) == Target.BEDTIME) "off tomorrow's bedtime" else "off tomorrow's daily limit"
        return "on ($from) - $steps; after ${attemptLimit(context)} wrong tries a day the PIN pad turns off until tomorrow" +
            if (due > 0) ". So far: ${effectText(context, due, now)}" else ""
    }

    /**
     * What [totalMinutes] off does tomorrow, in words for the parent: time off the daily limit, or (no limit) bedtime starting early -
     * or nothing at all when there is neither.
     */
    fun effectText(context: Context, totalMinutes: Int, now: Long = System.currentTimeMillis()): String {
        val d = TimeLimit.durationText(totalMinutes * 60_000L)
        val t = tomorrow(context, now, totalMinutes)
        return when {
            t.limitMin != null -> "$d comes off tomorrow's play time" + (t.endAt?.let { " (if it's used from ${TimeLimit.clockText(t.startAt)}, it shuts off at ${TimeLimit.clockText(it)})" } ?: "")
            t.lockAt != null -> "tomorrow's bedtime starts $d early: it locks down at ${TimeLimit.clockText(t.lockAt)} instead of ${TimeLimit.clockText(t.bedAt!!)}"
            else -> "$d - but with no daily limit and no bedtime it changes nothing (set one: limit 2h)"
        }
    }

    /** "30 min, then 1 h per wrong try after the warning". */
    fun stepsText(t: List<Int>): String = if (t.size == 1 || t.first() == t.last()) "${TimeLimit.durationText(t.first() * 60_000L)} per wrong try after the warning"
        else t.joinToString(", then ") { TimeLimit.durationText(it * 60_000L) } + " per wrong try after the warning" +
            if (t.size > 2) " (the last one for every try after that)" else ""

    private fun prefs(context: Context) = Preferences.getPrefs(context)
}
