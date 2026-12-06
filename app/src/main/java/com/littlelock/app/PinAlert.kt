package com.littlelock.app

import android.content.Context
import java.util.TimeZone

/**
 * Tells the parent in Discord about wrong PINs without a message for every try: the first wrong PIN (of a run, or of a lock), each
 * time the pad locks, when it turns off for the rest of a lock, and a summary of all the tries when the lock ends.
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
        PinGuard.Event.FIRST -> "A wrong PIN was typed ${during(lock.why)}, at ${TimeLimit.clockText(now, tz)}. " +
            "I'll only tell you again if the PIN pad locks." + if (lock.locked) " After ${PinGuard.LOCKED_MAX} wrong tries it turns off until the lock ends." else ""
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
        val lines = s.tries.takeLast(30).joinToString("\n") { "• ${TimeLimit.clockText(it.at, tz)} - ${during(it.why)}" }
        return "$state ${summary(s.tries, tz)} in the last day:\n$lines"
    }

    /** A wrong PIN was typed: count it, and tell the parent if this one matters. */
    fun wrongPin(context: Context) {
        val now = System.currentTimeMillis()
        val lock = TimeLimit.state(Preferences.timeSettings(context, now), now)
        var event = PinGuard.Event.NONE
        val s = PinGuard.update(context) { val (n, e) = PinGuard.wrong(it, PinGuard.Clock.now(context), lock); event = e; n }
        val body = text(event, s, lock, now) ?: return
        val url = Preferences.getWebhookUrl(context)
        if (url.isNullOrEmpty() || !Preferences.isWrongPinNotifEnabled(context)) return
        val title = if (event == PinGuard.Event.FIRST) "🔑 Wrong PIN" else "🔒 PIN pad locked"
        Thread { DiscordWebhookService.sendNote(url, Preferences.titled(context, title), body) }.start()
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
