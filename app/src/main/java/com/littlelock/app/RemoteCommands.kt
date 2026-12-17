package com.littlelock.app

import java.util.TimeZone
import kotlin.math.roundToInt

/**
 * The words a parent can send from their phone (through the optional Discord remote) to control the tablet, and what each one does.
 * Examples:  status   usage   lock now   unlock   extend 30   extend 1h   extend until 8:30pm   limit 90   limit off
 *            bedtime 8pm to 7am   weekend bedtime 9pm to 8am   bedtime off   reset time   summary at 9pm   summary now   new day at 6am   settings   help
 *            volume 40   volume lock   volume off   mute
 * A word that is a command but has something wrong after it is answered with how to write it; ordinary chat is ignored.
 */
object RemoteCommands {

    enum class PenaltyPart { STATUS, ON, OFF, TIERS, MESSAGE, CLEAR, LIMIT, FINAL, FROM_BEDTIME, FROM_LIMIT, TODAY_ON, TODAY_OFF }

    sealed class Command {
        object Status : Command()
        object Lock : Command()
        object Unlock : Command()
        object ResetUsed : Command()
        object Help : Command()
        object Usage : Command()
        object ShowSettings : Command()
        object SummaryNow : Command()
        data class ExtendMinutes(val minutes: Int) : Command()
        data class ExtendUntil(val hour: Int, val minute: Int) : Command()
        data class Limit(val minutes: Int?) : Command()      // null = no daily limit
        /** [startMin] / [endMin] are minutes after midnight; null keeps what is set. */
        data class Bedtime(val on: Boolean, val startMin: Int?, val endMin: Int?, val weekend: Boolean = false) : Command()
        data class SummaryAt(val minuteOfDay: Int) : Command()
        data class DayStart(val minuteOfDay: Int) : Command()
        /** The loudest the media volume may go, in percent; null takes the lock off. */
        data class Volume(val maxPct: Int?) : Command()
        /** Lock the volume where it is now. */
        object VolumeHere : Command()
        object VolumeShow : Command()
        /** null = say whether it is on. */
        data class WebFilter(val on: Boolean?) : Command()
        /** Ad blocking (through the web filter); null asks. */
        data class Ads(val on: Boolean?) : Command()
        /** Show (true) or hide (false) the lock button that opens the parent PIN pad; null asks. */
        data class ParentButton(val on: Boolean?) : Command()
        /** A one-time message over the child's screen, in the parent's own words (capitals kept). */
        data class Say(val text: String) : Command()
        /** The wrong-PIN penalty: [what] says which part; [tiers] in minutes, [message] the parent's words (null: the standard ones). */
        data class Penalty(val what: PenaltyPart, val tiers: List<Int>? = null, val message: String? = null, val limit: Int? = null) : Command()
        data class Block(val app: String) : Command()
        data class Allow(val app: String) : Command()
        object Apps : Command()
        /** What was sent back home lately (a game that closes as it starts shows here what it opened). */
        object Log : Command()
        /** PIN guessing: [reset] clears lockouts and turns the pad back on; otherwise the wrong tries of the last day. */
        data class Pin(val reset: Boolean) : Command()
        /** A command word with something wrong after it: [hint] shows how to write it. */
        data class Invalid(val hint: String) : Command()
    }

    /** The parts of the tablet that aren't screen time (see [TabletRemote]). */
    interface Tablet {
        fun run(c: Command): String
        fun settingsText(): String
    }

    /** Commands that only ask: safe for every tablet in the channel to answer. */
    fun isQuestion(c: Command): Boolean = c in listOf(Command.Status, Command.Usage, Command.ShowSettings, Command.Help, Command.SummaryNow,
        Command.VolumeShow, Command.Apps, Command.WebFilter(null), Command.Pin(false), Command.Log, Command.Ads(null), Command.ParentButton(null), Command.Penalty(PenaltyPart.STATUS))

    /** Something to do besides changing the settings. */
    enum class Action { SEND_SUMMARY_NOW }

    class Result(val settings: TimeLimit.Settings, val reply: String, val action: Action? = null)

    /** Same groups as [TIME] (the last two stay empty) so [clock] reads both. */
    private val CLOCK_WORD = Regex("""(?:until|till|to|at|by)\s+(\d{1,2})(?::(\d{2}))?\s*(am|pm)?()()""")
    /** A time of day: "8pm", "8:30 pm" or "20:30" (a bare number is not a time). */
    private val TIME = Regex("""(\d{1,2})(?::(\d{2}))?\s*(am|pm)|(\d{1,2}):(\d{2})()""")
    private val HOURS = Regex("""(\d+(?:\.\d+)?)\s*(?:h|hr|hrs|hour|hours)\b""")
    private val MINUTES_UNIT = Regex("""(\d+)\s*(?:m|min|mins|minute|minutes)\b""")
    private val BARE_NUMBER = Regex("""^\d+$""")

    private const val EXTEND_HINT = "Try  extend 30  ·  extend 1h  ·  extend until 8:30pm"
    private const val LIMIT_HINT = "Try  limit 90  ·  limit 2h  ·  limit off  (5 minutes to 12 hours)"
    private const val BED_HINT = "Try  bedtime 8pm to 7am  ·  weekend bedtime 9pm to 8am  ·  weekend bedtime off  ·  bedtime off  ·  bedtime on"
    private const val SUMMARY_HINT = "Try  summary at 9pm  ·  summary now"
    private const val DAY_HINT = "Try  new day at 6am  (when used time and app use start over; midnight is the usual)"
    private const val VOLUME_HINT = "Try  volume 40  (no louder than 40%)  ·  volume lock  (no louder than it is now)  ·  volume off  ·  mute"
    private const val APP_HINT = "Try  allow youtube  ·  block youtube  ·  allowed"
    private const val PENALTY_HINT = "Try  penalty on  ·  penalty off  ·  penalty 30 60  (minutes for the 2nd try, then each try after)  ·  penalty message Your words here  ·  penalty message default  ·  penalty from bedtime (default)  ·  penalty from limit  ·  penalty limit 4  ·  penalty final Your words ({penalty} {left} {start} {end})  ·  penalty clear  ·  penalty"
    private const val PIN_HINT = "Try  pin tries  (wrong PINs today)  ·  pin reset  (turn the PIN pad back on)"
    private val PERCENT = Regex("""^(\d{1,3})\s*(?:%|percent|pct)?$""")

    /** What the message asks for, or null when it is not a command (so ordinary chat in the channel is ignored). */
    fun parse(raw: String): Command? {
        var t = raw.trim().lowercase()
        val prefixed = t.startsWith("!") || t.startsWith("/")
        t = t.removePrefix("!").removePrefix("/").trim()
        for (p in listOf("littlelock", "little lock", "ll")) if (t.startsWith("$p ")) { t = t.removePrefix(p).trim() }
        if (t.isEmpty()) return null
        val word = t.substringBefore(' ')
        val rest = t.substringAfter(' ', "").trim()
        return when (word) {
            "status", "time", "state" -> Command.Status
            "usage", "stats", "stat", "report", "apps" -> Command.Usage
            "settings", "config", "setup" -> Command.ShowSettings
            "help", "commands", "?" -> Command.Help
            "lock" -> if (rest.isEmpty() || rest in listOf("now", "tablet", "it")) Command.Lock else Command.Invalid("Send  lock now")
            "unlock" -> Command.Unlock
            "reset" -> if (rest.isEmpty() || rest in listOf("time", "used", "today", "timer", "time used")) Command.ResetUsed
                       else Command.Invalid("Send  reset time  to start today's used time over")
            "extend", "more", "add", "give" -> extend(rest) ?: Command.Invalid(EXTEND_HINT)
            "limit", "daily" -> limit(rest) ?: Command.Invalid(LIMIT_HINT)
            "bedtime", "bed", "night" -> bedtime(rest) ?: Command.Invalid(BED_HINT)
            "weekend", "weekends", "weeknight", "weeknights", "weekday", "weekdays", "school" ->
                bedtime("$word $rest") ?: if (rest.startsWith("bed")) Command.Invalid(BED_HINT) else unknown(word, prefixed)
            "summary" -> summary(rest) ?: Command.Invalid(SUMMARY_HINT)
            "volume", "vol" -> volume(rest) ?: Command.Invalid(VOLUME_HINT)
            "mute" ->if (rest.isEmpty() || rest in listOf("now", "it", "tablet", "sound")) Command.Volume(0) else Command.Invalid(VOLUME_HINT)
            "unmute" -> Command.Volume(null)
            "filter", "webfilter" -> filter(rest)
            "web" -> if (rest == "filter" || rest.startsWith("filter ")) filter(rest.removePrefix("filter").trim()) else unknown(word, prefixed)
            "block" -> if (rest.isEmpty()) Command.Invalid(APP_HINT) else Command.Block(rest)
            "allow", "unblock" -> if (rest.isEmpty()) Command.Invalid(APP_HINT) else Command.Allow(rest)
            "allowed", "blocked" -> Command.Apps
            "pin", "pins" -> pin(rest) ?: Command.Invalid(PIN_HINT)
            "log", "why", "bounced" -> Command.Log
            "parent" -> parentButton(rest) ?: unknown(word, prefixed)
            "say", "tell", "msg", "message", "notice", "announce" -> {
                val text = Regex("(?i)\\b$word\\b").find(raw)?.let { raw.substring(it.range.last + 1).trim() }.orEmpty()
                if (text.isEmpty()) Command.Invalid("Try  say Dinner's ready - come downstairs!") else Command.Say(text.take(Notice.MAX_LEN))
            }
            "penalty", "penalties" -> penalty(rest, raw) ?: Command.Invalid(PENALTY_HINT)
            "ads", "ad", "adblock" -> when (rest) {
                "on", "block", "blocked" -> Command.Ads(true)
                "off", "allow", "allowed" -> Command.Ads(false)
                "", "status", "?" -> Command.Ads(null)
                else -> unknown(word, prefixed)              // "ads are annoying" is chat, not a command
            }
            "newday", "dayreset", "rollover" -> dayStart(rest) ?: Command.Invalid(DAY_HINT)
            "new" -> if (rest.startsWith("day")) dayStart(rest.removePrefix("day").trim()) ?: Command.Invalid(DAY_HINT) else unknown(word, prefixed)
            "day" -> if (rest.startsWith("start") || rest.startsWith("reset")) dayStart(rest.substringAfter(' ', "").trim()) ?: Command.Invalid(DAY_HINT) else unknown(word, prefixed)
            else -> unknown(word, prefixed)
        }
    }

    /** An unknown first word is only answered when it was clearly meant as a command (a "!" in front). */
    private fun unknown(word: String, prefixed: Boolean): Command? = if (prefixed) Command.Invalid("I don't know \"$word\". Send  help  for the list.") else null

    private fun pin(rest: String): Command? = when (rest) {
        "reset", "unlock", "clear", "on" -> Command.Pin(true)
        "", "tries", "try", "attempts", "log", "status", "?" -> Command.Pin(false)
        else -> null
    }

    /** "parent button off" / "parent button on" / "parent button"; null when it isn't about the button. */
    private fun parentButton(rest: String): Command? {
        val r = rest.removePrefix("pin").trim()
        if (r != "button" && !r.startsWith("button ")) return null
        return when (r.removePrefix("button").trim()) {
            "on", "show", "shown", "yes" -> Command.ParentButton(true)
            "off", "hide", "hidden", "no" -> Command.ParentButton(false)
            "", "status", "?" -> Command.ParentButton(null)
            else -> Command.Invalid("Try  parent button off  (hide it)  ·  parent button on  ·  parent button")
        }
    }

    /** The wrong-PIN penalty. The message keeps the parent's own capitals, so it is taken from [raw]. */
    private fun penalty(rest: String, raw: String): Command? = when {
        rest in listOf("", "status", "?") -> Command.Penalty(PenaltyPart.STATUS)
        rest in listOf("on", "yes") -> Command.Penalty(PenaltyPart.ON)
        rest in listOf("off", "no") -> Command.Penalty(PenaltyPart.OFF)
        rest in listOf("clear", "cancel", "forgive", "reset") -> Command.Penalty(PenaltyPart.CLEAR)
        rest in listOf("today on", "now on", "today yes") -> Command.Penalty(PenaltyPart.TODAY_ON)
        rest in listOf("today off", "now off", "today no", "tomorrow only", "only tomorrow") -> Command.Penalty(PenaltyPart.TODAY_OFF)
        rest in listOf("from bedtime", "off bedtime", "bedtime", "from bed", "bed") -> Command.Penalty(PenaltyPart.FROM_BEDTIME)
        rest in listOf("from limit", "off limit", "from daily limit", "daily limit", "from daily", "daily", "from time", "play time") -> Command.Penalty(PenaltyPart.FROM_LIMIT)
        rest.startsWith("limit") || rest.startsWith("tries") || rest.startsWith("attempts") ->
            rest.substringAfter(' ', "").trim().toIntOrNull()?.takeIf { it in 2..10 }?.let { Command.Penalty(PenaltyPart.LIMIT, limit = it) }
        rest == "final" || rest.startsWith("final ") -> {
            val i = Regex("(?i)\\bfinal\\b").find(raw)?.range?.last ?: raw.length
            val text = raw.substring((i + 1).coerceAtMost(raw.length)).trim()
            if (text.isEmpty()) null
            else Command.Penalty(PenaltyPart.FINAL, message = if (text.lowercase() in listOf("default", "standard", "reset")) null else text.take(600))
        }
        rest == "message" || rest.startsWith("message ") || rest == "msg" || rest.startsWith("msg ") -> {
            val i = Regex("(?i)\\b(message|msg)\\b").find(raw)?.range?.last ?: raw.length
            val text = raw.substring((i + 1).coerceAtMost(raw.length)).trim()
            if (text.isEmpty()) null
            else Command.Penalty(PenaltyPart.MESSAGE, message = if (text.lowercase() in listOf("default", "standard", "reset")) null else text.take(400))
        }
        else -> rest.split(' ', ',').filter { it.isNotBlank() }.map { minutesIn(it) ?: return null }
            .takeIf { it.size in 1..3 && it.all { m -> m in 1..TimeLimit.MAX_LIMIT } }?.let { Command.Penalty(PenaltyPart.TIERS, tiers = it) }
    }

    private fun filter(rest: String): Command = when (rest) {
        "on", "yes" -> Command.WebFilter(true)
        "off", "no" -> Command.WebFilter(false)
        "", "status", "?" -> Command.WebFilter(null)
        else -> Command.Invalid("Try  filter on  ·  filter off")
    }

    private fun extend(rest: String): Command? {
        // "until 8:30pm", or a bare clock time ("8:30pm", "8pm", "20:30") - until then, not that many minutes
        val m = CLOCK_WORD.find(rest) ?: TIME.find(rest)
        if (m != null) return clock(m)?.let { Command.ExtendUntil(it / 60, it % 60) }
        val minutes = minutesIn(rest) ?: return null
        return if (minutes in 1..MAX_EXTEND_MINUTES) Command.ExtendMinutes(minutes) else null
    }

    /** Minutes after midnight for a matched clock time, or null when it is not a real time. */
    private fun clock(m: MatchResult): Int? {
        var h = (m.groupValues[1].ifEmpty { m.groupValues[4] }).toIntOrNull() ?: return null
        val min = (m.groupValues[2].ifEmpty { m.groupValues[5] }.ifEmpty { "0" }).toIntOrNull() ?: return null
        val ap = m.groupValues[3]
        if (ap.isNotEmpty() && h !in 1..12) return null
        if (ap == "pm" && h < 12) h += 12
        if (ap == "am" && h == 12) h = 0
        return if (h in 0..23 && min in 0..59) h * 60 + min else null
    }

    private fun limit(rest: String): Command? {
        if (rest in listOf("off", "none", "no", "0")) return Command.Limit(null)
        val minutes = minutesIn(rest) ?: return null
        return if (minutes in TimeLimit.MIN_LIMIT..TimeLimit.MAX_LIMIT) Command.Limit(minutes) else null
    }

    /**
     * "bedtime off", "bedtime on", "bedtime 8pm to 7am", "bedtime 8pm-7am", "bedtime start 9pm", "bedtime ends 7:30am".
     * (The older "bedtime 8pm 6h" still works: it ends 6 hours after it starts.)
     */
    private fun bedtime(text: String): Command? {
        // "weekend" (Friday and Saturday nights) or "weeknights" / "school nights" (the usual times) may come first or after "bedtime"
        var rest = text.trim()
        var weekend = false
        val scope = rest.substringBefore(' ')
        if (scope in WEEKEND_WORDS || scope in WEEKNIGHT_WORDS) {
            weekend = scope in WEEKEND_WORDS
            rest = rest.substringAfter(' ', "").trim()
            for (w in listOf("nights", "night", "bedtime", "bed")) if (rest == w || rest.startsWith("$w ")) rest = rest.removePrefix(w).trim()
        }
        if (rest.isEmpty()) return null
        val c = bedtimeTimes(rest) ?: return null
        return if (weekend) c.copy(weekend = true) else c
    }

    private val WEEKEND_WORDS = setOf("weekend", "weekends", "fri", "friday", "fridays")
    private val WEEKNIGHT_WORDS = setOf("weeknight", "weeknights", "weekday", "weekdays", "school", "schoolnight", "schoolnights")

    private fun bedtimeTimes(rest: String): Command.Bedtime? {
        if (rest in listOf("off", "none", "no")) return Command.Bedtime(false, null, null)
        if (rest in listOf("on", "yes")) return Command.Bedtime(true, null, null)
        val matches = TIME.findAll(rest).toList()
        val times = matches.map { clock(it) ?: return null }
        return when (times.size) {
            1 -> {
                val before = rest.substring(0, matches[0].range.first)
                val onlyEnd = Regex("""\b(end|ends|wake|wakes|until|till|morning|open|opens)\b""").containsMatchIn(before)
                val extra = rest.removeRange(matches[0].range).replace("for", "").trim()
                val len = if (extra.isEmpty() || onlyEnd) null else minutesIn(extra) ?: return null
                when {
                    onlyEnd -> Command.Bedtime(true, null, times[0])
                    len != null -> if (len in TimeLimit.MIN_BED..TimeLimit.MAX_BED) Command.Bedtime(true, times[0], (times[0] + len) % (24 * 60)) else null
                    else -> Command.Bedtime(true, times[0], null)
                }
            }
            2 -> Command.Bedtime(true, times[0], times[1])
            else -> null
        }
    }

    private fun summary(rest: String): Command? {
        if (rest in listOf("now", "today", "send", "send now", "")) return Command.SummaryNow
        val m = TIME.find(rest) ?: return null
        return clock(m)?.let { Command.SummaryAt(it) }
    }

    private fun dayStart(rest: String): Command? {
        val r = rest.removePrefix("at").removePrefix("to").trim()
        if (r == "midnight") return Command.DayStart(0)
        val m = TIME.find(r) ?: return null
        return clock(m)?.let { Command.DayStart(it) }
    }

    /**
     * "volume" (what it is), "volume 40", "volume 40%", "volume lock 40", "volume max 40", "volume limit 40", "volume lock" (where
     * it is now), "volume off" / "volume unlock" (no lock).
     */
    private fun volume(rest: String): Command? {
        if (rest.isEmpty() || rest in listOf("status", "now?", "?", "level")) return Command.VolumeShow
        if (rest in listOf("off", "unlock", "free", "none", "no", "unlocked")) return Command.Volume(null)
        var r = rest
        for (w in listOf("lock", "locked", "max", "limit", "cap", "at", "to")) if (r == w || r.startsWith("$w ")) r = r.removePrefix(w).trim()
        if (r.isEmpty() || r in listOf("here", "now", "it", "this", "current")) return Command.VolumeHere
        r = r.removePrefix("at").removePrefix("to").trim()
        val pct = PERCENT.find(r)?.groupValues?.get(1)?.toIntOrNull() ?: return null
        return if (pct in 0..100) Command.Volume(pct) else null
    }

    /** "1h 30m", "90", "1.5 hours", "45 min" -> minutes. A bare number means minutes. */
    private fun minutesIn(text: String): Int? {
        val t = text.trim()
        val h = HOURS.find(t)
        val m = MINUTES_UNIT.find(t)
        if (h != null || m != null) {
            return ((h?.groupValues?.get(1)?.toDouble() ?: 0.0) * 60).roundToInt() + (m?.groupValues?.get(1)?.toIntOrNull() ?: 0)
        }
        return if (BARE_NUMBER.matches(t)) t.toIntOrNull() else null
    }

    const val MAX_EXTEND_MINUTES = 12 * 60

    fun help(): String = """**Commands** (type them in this channel)
**Info** - status (open or locked, time left) · usage (every app used today) · settings (what is set now)
**Lock** - lock now · unlock
**Volume lock** - volume 40 (no louder than 40%) · volume lock (no louder than now) · mute · volume off
**Apps** - allow youtube · block youtube · allowed (which apps are open)
**Web filter** - filter on · filter off
**Ads** - ads on (block ads in games and apps) · ads off · ads (is it on?)
**PIN pad** - pin tries (wrong PINs today) · pin reset (clear a lockout, turn the pad back on)
**Why did it close?** - log (what was sent back home lately, and from which app)
**Message** - say Dinner's ready! (shows over whatever is on the screen until OK is tapped; you hear when it was seen)
**Parent button** - parent button off (hide the lock button; hold the empty corner 10 s to get in) · parent button on
**Wrong-PIN penalty** - penalty on · penalty off · penalty from bedtime (default: tomorrow's bedtime starts earlier) · penalty from limit (off the daily limit instead) · penalty today on (default: tries while the tablet is open cost today) · penalty today off (always tomorrow) · penalty 30 60 (minutes off tomorrow: the 2nd wrong try, then each one after) · penalty message Your words · penalty message default · penalty clear · penalty · penalty limit 4 (tries before the final message; the pad is then off until tomorrow) · penalty final Your words ({penalty} {left} {start} {end} filled in) · penalty final default
**Several tablets** - put the tablet's name first: max lock now · all lock now
**Extend playtime** - extend 30 · extend 1h · extend until 8:30pm
**Daily limit** - limit 90 · limit 2h · limit off
**Bedtime** - bedtime 8pm to 7am · bedtime off · bedtime on
**Weekend bedtime** (Fri & Sat nights) - weekend bedtime 9pm to 8am · weekend bedtime off (same as school nights)
**Start over** - reset time (today's used time back to 0)
**Daily summary** - summary now · summary at 9pm
**New day** - new day at 6am (when used time and app use start over)"""

    /** Applies [c] to the screen-time [s] at time [now]; returns the new settings and the answer to send back. */
    fun apply(s: TimeLimit.Settings, c: Command, now: Long, tz: TimeZone = TimeZone.getDefault(), launches: Int = 0, apps: String = "",
              volumeNow: Int = VolumeLock.OFF, tablet: Tablet? = null): Result = when (c) {
        is Command.WebFilter, is Command.Block, is Command.Allow, Command.Apps, is Command.Pin, Command.Log, is Command.Ads, is Command.ParentButton, is Command.Penalty, is Command.Say -> Result(s, tablet?.run(c) ?: "🤔 That can't be changed from here.")
        Command.VolumeShow -> Result(s, volumeText(s, volumeNow))
        Command.VolumeHere ->
            if (volumeNow == VolumeLock.OFF) Result(s, "🤔 I couldn't read the tablet's volume. Send a number instead, like  volume 40.")
            else Result(s.copy(volumeMax = volumeNow), "🔊 Volume locked at $volumeNow% - it can be turned down, but not up past that. Send  volume off  to free it.")
        is Command.Volume -> when (c.maxPct) {
            null -> Result(s.copy(volumeMax = VolumeLock.OFF), "🔊 The volume lock is off - the volume can be turned up again.")
            0 -> Result(s.copy(volumeMax = 0), "🔇 Muted. The volume stays off until you send  volume 40  or  volume off.")
            else -> Result(s.copy(volumeMax = c.maxPct), "🔊 Volume locked at ${c.maxPct}% - it can be turned down, but not up past that." +
                if (volumeNow != VolumeLock.OFF && volumeNow > c.maxPct) " (It was at $volumeNow%, so it was turned down.)" else "")
        }
        Command.Help -> Result(s, help())
        Command.Status -> Result(s, status(s, now, tz))
        Command.Usage -> Result(s, usage(s, now, tz, launches, apps))
        Command.ShowSettings -> Result(s, settingsText(s) + (tablet?.let { "\n" + it.settingsText() } ?: ""))
        is Command.Invalid -> Result(s, "🤔 ${c.hint}")
        Command.SummaryNow -> Result(s, "📊 Sending today's summary so far...", Action.SEND_SUMMARY_NOW)
        Command.Lock -> {
            val n = s.copy(forceLock = true, extendedUntil = 0L)
            Result(n, "🔒 Locked now. Nothing can be opened until you send  unlock  or  extend 30.")
        }
        Command.Unlock -> {
            val n = s.copy(forceLock = false, extendedUntil = 0L)
            val st = TimeLimit.state(n, now, tz)
            Result(n, when {
                st.locked && st.why == TimeLimit.Why.BEDTIME -> "🔓 The manual lock is off, but it is bedtime - the tablet is still locked until ${TimeLimit.clockText(st.bedEndsAt, tz)}. Send  extend 30  to open it for a while."
                st.locked -> "🔓 The manual lock is off, but today's limit is used up - the tablet is still locked. Send  extend 30  to open it for a while."
                else -> "🔓 Unlocked. ${remaining(n, st)}"
            })
        }
        Command.ResetUsed -> Result(s.copy(usedMs = 0L), "↺ Today's used time is back to 0 min.")
        is Command.Limit -> {
            val n = if (c.minutes == null) s.copy(limitOn = false) else s.copy(limitOn = true, limitMinutes = c.minutes)
            Result(n, if (c.minutes == null) "📏 No daily limit now. Used so far today: ${TimeLimit.durationText(s.usedMs)}." else "📏 Daily limit set to ${TimeLimit.durationText(c.minutes * 60_000L)}. ${remaining(n, TimeLimit.state(n, now, tz))}")
        }
        is Command.Bedtime -> if (c.weekend) {
            val start = c.startMin ?: s.bedWeekendStartMin
            val end = c.endMin ?: s.bedWeekendEndMin
            val n = if (c.on) s.copy(bedOn = true, bedWeekendOn = true, bedWeekendStartMin = start, bedWeekendEndMin = end) else s.copy(bedWeekendOn = false)
            when {
                !c.on -> Result(n, "🌙 No separate weekend bedtime - Friday and Saturday nights now follow the usual times. Bedtime: ${TimeLimit.bedText(n)}.")
                start == end -> Result(s, "🤔 Weekend bedtime can't start and end at the same time. $BED_HINT")
                n.bedWeekendMinutes < TimeLimit.MIN_BED -> Result(s, "🤔 Weekend bedtime has to last at least ${TimeLimit.MIN_BED} minutes. $BED_HINT")
                else -> Result(n, "🌙 Weekend bedtime (Friday and Saturday nights): ${TimeLimit.minuteOfDayText(start)} to ${TimeLimit.minuteOfDayText(end)} (${TimeLimit.durationText(n.bedWeekendMinutes * 60_000L)}). Bedtime: ${TimeLimit.bedText(n)}.")
            }
        } else {
            val start = c.startMin ?: s.bedStartMin
            val end = c.endMin ?: s.bedEndMin
            val n = s.copy(bedOn = c.on, bedStartMin = start, bedEndMin = end)
            val nights = if (n.bedWeekendOn) "School nights (Sunday to Thursday)" else "Every night"
            when {
                !c.on -> Result(n, "🌙 Bedtime lockdown is off.")
                start == end -> Result(s, "🤔 Bedtime can't start and end at the same time. $BED_HINT")
                n.bedMinutes < TimeLimit.MIN_BED -> Result(s, "🤔 Bedtime has to last at least ${TimeLimit.MIN_BED} minutes. $BED_HINT")
                else -> Result(n, "🌙 Bedtime lockdown. $nights: ${TimeLimit.minuteOfDayText(start)} to ${TimeLimit.minuteOfDayText(end)} (${TimeLimit.durationText(n.bedMinutes * 60_000L)})." +
                    if (n.bedWeekendOn) " Friday and Saturday nights: ${TimeLimit.minuteOfDayText(n.bedWeekendStartMin)} to ${TimeLimit.minuteOfDayText(n.bedWeekendEndMin)}." else "")
            }
        }
        is Command.SummaryAt -> Result(s.copy(summaryMin = c.minuteOfDay), "📊 The daily summary will be sent at ${TimeLimit.minuteOfDayText(c.minuteOfDay)} each day.")
        is Command.DayStart -> Result(s.copy(dayStartMin = c.minuteOfDay),
            "🔁 A new day (used time and app use start over) begins at ${TimeLimit.minuteOfDayText(c.minuteOfDay)}${if (c.minuteOfDay == 0) " - midnight" else ""}.")
        is Command.ExtendMinutes -> {
            val until = now + c.minutes * 60_000L
            Result(s.copy(extendedUntil = until), "⏰ Playtime extended by ${TimeLimit.durationText(c.minutes * 60_000L)} - the tablet is open until ${TimeLimit.clockText(until, tz)}, then it locks again.")
        }
        is Command.ExtendUntil -> {
            val until = TimeLimit.nextOccurrence(now, c.hour, c.minute, tz)
            Result(s.copy(extendedUntil = until), "⏰ Playtime extended - the tablet is open until ${TimeLimit.clockText(until, tz)}, then it locks again.")
        }
    }

    private fun remaining(s: TimeLimit.Settings, st: TimeLimit.State): String =
        if (!s.limitOn) "No daily limit." else "${TimeLimit.durationText(st.remainingMs)} left today."

    /** What is set right now, in plain words. */
    fun settingsText(s: TimeLimit.Settings): String = listOf(
        "⚙️ **Current settings**",
        "Daily limit: " + if (s.limitOn) TimeLimit.durationText(s.limitMinutes * 60_000L) else "none",
        "Bedtime lockdown: " + TimeLimit.bedText(s),
        "Daily summary sent at: ${TimeLimit.minuteOfDayText(s.summaryMin)}",
        "A new day starts at: ${TimeLimit.minuteOfDayText(s.dayStartMin)}",
        "Volume lock: " + VolumeLock.text(s.volumeMax)
    ).joinToString("\n")

    fun volumeText(s: TimeLimit.Settings, volumeNow: Int): String {
        val now = if (volumeNow == VolumeLock.OFF) "" else "The volume is at $volumeNow%. "
        return "🔊 ${now}Volume lock: ${VolumeLock.text(s.volumeMax)}." + if (s.volumeMax == VolumeLock.OFF) " Send  volume 40  to keep it at 40% or lower." else ""
    }

    /** The usage numbers right now, on request (the scheduled update does the same on a timer). */
    fun usage(s: TimeLimit.Settings, now: Long, tz: TimeZone = TimeZone.getDefault(), launches: Int = 0, apps: String = ""): String {
        val st = TimeLimit.state(s, now, tz)
        val left = if (s.limitOn) " ${TimeLimit.durationText(st.remainingMs)} left of ${TimeLimit.durationText(s.limitMinutes * 60_000L)}." else " No daily limit."
        return "📊 Used today: ${TimeLimit.durationText(s.usedMs)}.$left Apps opened today: $launches.\n${status(s, now, tz)}" + if (apps.isEmpty()) "" else "\n$apps"
    }

    /** " Next lock: 8:00 PM - bedtime (in 1 h 20 min)." - whatever comes first; "" when nothing will lock it. */
    fun nextLockText(s: TimeLimit.Settings, now: Long, tz: TimeZone = TimeZone.getDefault()): String {
        val up = TimeLimit.nextLock(s, now, tz) ?: return ""
        if (up.at - now > 24 * 60 * 60_000L) return ""
        val what = when (up.what) {
            TimeLimit.Coming.BEDTIME -> "bedtime"
            TimeLimit.Coming.LIMIT -> "the daily limit runs out, if it is used nonstop"
            TimeLimit.Coming.EXTENSION_END -> "the extension ends"
        }
        return " Next lock: ${TimeLimit.clockText(up.at, tz)} - $what (in ${TimeLimit.durationText(up.at - now)})."
    }

    fun status(s: TimeLimit.Settings, now: Long, tz: TimeZone = TimeZone.getDefault()): String {
        val st = TimeLimit.state(s, now, tz)
        return when {
            st.locked && st.why == TimeLimit.Why.FORCED -> "🔒 Locked (you locked it). Used today: ${TimeLimit.durationText(s.usedMs)}. Send  unlock  to open it."
            st.locked && st.why == TimeLimit.Why.BEDTIME -> "🌙 Bedtime lockdown until ${TimeLimit.clockText(st.bedEndsAt, tz)}. Send  extend 30  to open it for a while."
            st.locked -> "🔒 Locked - today's ${TimeLimit.durationText(s.limitMinutes * 60_000L)} limit is used up. Send  extend 30  to open it for a while."
            st.extendedUntil > now -> "🔓 Open until ${TimeLimit.clockText(st.extendedUntil, tz)} (extended). Used today: ${TimeLimit.durationText(s.usedMs)}." + nextLockText(s, now, tz)
            s.limitOn -> "🔓 Open. ${TimeLimit.durationText(st.remainingMs)} left of ${TimeLimit.durationText(s.limitMinutes * 60_000L)} today." + nextLockText(s, now, tz)
            else -> "🔓 Open, no daily limit. Used today: ${TimeLimit.durationText(s.usedMs)}." + nextLockText(s, now, tz)
        }
    }
}
