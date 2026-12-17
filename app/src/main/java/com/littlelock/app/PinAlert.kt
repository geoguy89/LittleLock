package com.littlelock.app

import android.content.Context
import java.util.TimeZone

/**
 * Tells the parent in Discord about wrong PINs: every try, with the digits typed (and the lockout or penalty it brought), and a summary
 * of all the tries when a lock ends.
 */
object PinAlert {

    private fun during(why: TimeLimit.Why) = when (why) {
        TimeLimit.Why.BEDTIME -> "during the bedtime lockdown"
        TimeLimit.Why.FORCED -> "while the tablet was locked"
        TimeLimit.Why.LIMIT -> "after today's time ran out"
        TimeLimit.Why.OPEN -> "while the tablet was open"
    }

    /** The words of the alert for [event], or null when this try needs no message of its own. */
    fun text(event: PinGuard.Event, s: PinGuard.State, lock: TimeLimit.State, now: Long, tz: TimeZone = TimeZone.getDefault()): String? = when (event) {
        PinGuard.Event.NONE -> null
        PinGuard.Event.FIRST -> if (!lock.locked) null else
            "(The first one ${during(lock.why)}: after ${PinGuard.LOCKED_MAX} wrong tries the PIN pad turns off until the lock ends.)"
        PinGuard.Event.LOCKOUT -> "${s.wrong} wrong PINs in a row (${during(lock.why)}) - the PIN pad is locked for " +
            "${TimeLimit.durationText(s.lockLenMs)}. Each lockout is longer; send  pin reset  to clear it."
        PinGuard.Event.BLOCKED -> "${s.wrongLocked} wrong PINs ${during(lock.why)} - the PIN pad is off " +
            (if (s.blockedUntil == Long.MAX_VALUE) "until the tablet is unlocked" else "until ${TimeLimit.clockText(s.blockedUntil, tz)}") +
            ". Send  pin reset  to turn it back on, or  extend 30  /  unlock  to open the tablet."
    }

    /** "12 wrong PIN tries between 9:40 PM and 10:15 PM" for [tries]. */
    fun summary(tries: List<PinGuard.Try>, tz: TimeZone = TimeZone.getDefault()): String {
        val first = TimeLimit.clockText(tries.first().at, tz)
        val last = TimeLimit.clockText(tries.last().at, tz)
        return "${tries.size} wrong PIN ${if (tries.size == 1) "try" else "tries"}" + if (first == last) " at $first" else " between $first and $last"
    }

    /** For  pin tries: every wrong PIN of the last day, newest last. */
    fun triesText(s: PinGuard.State, now: Long, remaining: Long, blocked: Boolean, tz: TimeZone = TimeZone.getDefault()): String {
        val state = when {
            blocked -> "🔒 The PIN pad is off until the lock ends (send  pin reset  to turn it on)."
            remaining > 0 -> "⏳ The PIN pad is locked for ${TimeLimit.durationText(remaining + 59_999)} more."
            else -> "🔑 The PIN pad is working."
        }
        if (s.tries.isEmpty()) return "$state No wrong PINs in the last day."
        val lines = s.tries.takeLast(30).joinToString("\n") { t ->
            "• ${TimeLimit.clockText(t.at, tz)} - " + (if (t.digits.isEmpty()) "" else "**${t.digits}** - ") + during(t.why)
        }
        return "$state ${summary(s.tries, tz)} in the last day:\n$lines"
    }

    /**
     * A wrong PIN was typed: count it, and tell the parent - every try, with the digits that were typed, which pad it was, what the
     * tablet was doing, and any lockout or wrong-PIN penalty it brought.
     */
    fun wrongPin(context: Context, digits: String = "", strike: Penalty.Strike? = null, pad: String = "the parent PIN pad") {
        val now = System.currentTimeMillis()
        val lock = TimeLimit.state(Preferences.timeSettings(context, now), now)
        var event = PinGuard.Event.NONE
        val s = PinGuard.update(context) { val (n, e) = PinGuard.wrong(it, PinGuard.Clock.now(context), lock, digits); event = e; n }
        val url = Preferences.getWebhookUrl(context)
        if (url.isNullOrEmpty() || !Preferences.isWrongPinNotifEnabled(context)) return
        val body = tryText(digits, pad, s, lock, now) + (text(event, s, lock, now)?.let { "\n$it" } ?: "") +
            (strike?.let { "\n" + strikeText(it) } ?: "")
        val title = if (event == PinGuard.Event.LOCKOUT || event == PinGuard.Event.BLOCKED) "🔒 PIN pad locked" else "🔑 Wrong PIN"
        Thread { DiscordWebhookService.sendNote(url, Preferences.titled(context, title), body) }.start()
    }

    /** "🔑 **4 8 2 0** was typed on the parent PIN pad at 9:41 PM, during the bedtime lockdown - wrong try 3 today." */
    fun tryText(digits: String, pad: String, s: PinGuard.State, lock: TimeLimit.State, now: Long, tz: TimeZone = TimeZone.getDefault()): String {
        val typed = if (digits.isEmpty()) "A wrong PIN" else "**${digits.toCharArray().joinToString(" ")}**"
        return "$typed was typed on $pad at ${TimeLimit.clockText(now, tz)}, ${during(lock.why)} - wrong try ${s.wrong} in a row."
    }

    /** What the wrong-PIN penalty did with this try. */
    fun strikeText(k: Penalty.Strike): String = when {
        k.final -> "🚫 Attempt limit reached - the final message was shown and the PIN pad is off until tomorrow. " +
            "${TimeLimit.durationText(k.tomorrowTotal * 60_000L)} comes off tomorrow's play time in all" +
            (if (k.minutes > 0) " (${TimeLimit.durationText(k.minutes * 60_000L)} for this try)" else "") + ". Send  pin reset  to turn the pad back on,  penalty clear  to forgive."
        k.warn -> "⚠️ The warning was shown (wrong-PIN penalty is on)."
        else -> "⏬ ${TimeLimit.durationText(k.minutes * 60_000L)} comes off tomorrow's play time" +
            " (${TimeLimit.durationText(k.tomorrowTotal * 60_000L)} in all so far). Send  penalty clear  to let it go."
    }

    /** The lock just ended (morning, extension, unlock): sum up the wrong PINs typed while it lasted, if there were several. */
    fun lockEnded(context: Context) {
        val now = System.currentTimeMillis()
        val lock = TimeLimit.state(Preferences.timeSettings(context, now), now)
        var tries: List<PinGuard.Try>? = null
        PinGuard.update(context) { s ->
            tries = PinGuard.unreported(s)
            PinGuard.tidy(s, lock).copy(reportedUpTo = now)
        }
        val list = tries ?: return
        val url = Preferences.getWebhookUrl(context)
        if (url.isNullOrEmpty() || !Preferences.isWrongPinNotifEnabled(context)) return
        Thread { DiscordWebhookService.sendNote(url, Preferences.titled(context, "📋 Wrong PINs"), "While the tablet was locked: ${summary(list)}. Send  pin tries  for the list.") }.start()
    }
}
