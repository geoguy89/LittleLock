package com.littlelock.app

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import org.json.JSONArray
import org.json.JSONObject

/**
 * Stops PIN guessing. Plain numbers in, a decision out, so every rule can be tested without a tablet.
 *  - Growing lockouts: every [PER_ROUND] wrong PINs in a row lock the pad for longer (1, 5, 15, then 60 minutes each time). The count
 *    only starts over after the parent's PIN,  pin reset  from Discord, or a whole day with no wrong PIN - waiting out a lockout does not clear it.
 *  - While the tablet is locked (bedtime, locked from afar, time used up), [LOCKED_MAX] wrong PINs turn the pad off until that lock
 *    ends (the morning, for bedtime). The parent can still open the tablet from Discord, or send  pin reset.
 *  - Lockouts are timed on the tablet's running clock, so changing the time of day does not end one early.
 *  - Every wrong try is kept for a day, for  pin tries  and the summary sent when the lock ends.
 */
object PinGuard {

    const val PER_ROUND = 5
    const val LOCKED_MAX = 4
    val LOCKOUTS = longArrayOf(60_000L, 5 * 60_000L, 15 * 60_000L, 60 * 60_000L)
    private const val KEEP_MS = 24 * 60 * 60_000L
    private const val KEEP_MAX = 200

    /** The time now, three ways: the wall clock, the time since the tablet started, and how many times it has started. */
    class Clock(val wall: Long, val elapsed: Long, val boot: Int) {
        companion object {
            fun now(context: Context) = Clock(System.currentTimeMillis(), SystemClock.elapsedRealtime(),
                try { Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1) } catch (e: Exception) { -1 })
        }
    }

    /** One wrong PIN: when, and whether the tablet was locked (and why) at the time. */
    data class Try(val at: Long, val why: TimeLimit.Why, val digits: String = "")

    data class State(
        val wrong: Int = 0,                  // wrong PINs in a row (since the right PIN or a reset): drives the growing lockouts
        val wrongLocked: Int = 0,            // wrong PINs during the lock now in force
        val lockLenMs: Long = 0L,            // the lockout now running (0 = none) and when it began, on both clocks
        val lockAtWall: Long = 0L,
        val lockAtElapsed: Long = 0L,
        val lockBoot: Int = -1,
        val blockedUntil: Long = 0L,         // the pad is off until this wall time while the tablet stays locked (MAX = until the lock ends)
        val limitUntil: Long = 0L,           // the wrong-PIN penalty's attempt limit was reached: the pad is off until this wall time (the new day)
        val tries: List<Try> = emptyList(),
        val reportedUpTo: Long = 0L          // tries up to this time are already in a summary
    )

    enum class Event { NONE, FIRST, LOCKOUT, BLOCKED }

    /** How long until the pad takes a PIN again because of a lockout (0 = now). */
    fun lockoutRemaining(s: State, c: Clock): Long {
        if (s.lockLenMs <= 0L) return 0L
        val sameStart = s.lockBoot == c.boot && c.elapsed >= s.lockAtElapsed      // not restarted since the lockout began
        val passed = if (sameStart) c.elapsed - s.lockAtElapsed
            else (c.wall - s.lockAtWall).coerceAtLeast(0L)          // restarted since: the wall clock (set back = the whole lockout again)
        return (s.lockLenMs - passed).coerceAtLeast(0L)
    }

    /** True when the pad is off because of wrong PINs during the lock [lock] that is in force now. */
    fun isBlocked(s: State, now: Long, lock: TimeLimit.State): Boolean = (lock.locked && s.blockedUntil > now) || s.limitUntil > now

    /** When the tablet is open again, the "pad off" from the last lock goes. */
    fun tidy(s: State, lock: TimeLimit.State): State =
        if (!lock.locked && (s.blockedUntil != 0L || s.wrongLocked != 0)) s.copy(blockedUntil = 0L, wrongLocked = 0) else s

    /** A wrong PIN at [c] while the tablet is in [lock]: the new state and what to tell the parent. */
    fun wrong(s0: State, c: Clock, lock: TimeLimit.State, digits: String = ""): Pair<State, Event> {
        val s = tidy(s0, lock)
        val quietDay = s.tries.lastOrNull()?.let { c.wall - it.at >= KEEP_MS } ?: false    // no wrong PIN for a day: start the count over
        val wrong = (if (quietDay) 0 else s.wrong) + 1
        val wrongLocked = if (lock.locked) s.wrongLocked + 1 else 0
        val tries = (s.tries + Try(c.wall, lock.why, digits)).filter { c.wall - it.at < KEEP_MS }.takeLast(KEEP_MAX)
        var n = s.copy(wrong = wrong, wrongLocked = wrongLocked, tries = tries)
        var event = if (wrong == 1 || wrongLocked == 1) Event.FIRST else Event.NONE
        if (wrong % PER_ROUND == 0) {
            n = n.copy(lockLenMs = lockoutFor(wrong), lockAtWall = c.wall, lockAtElapsed = c.elapsed, lockBoot = c.boot)
            event = Event.LOCKOUT
        }
        if (lock.locked && wrongLocked >= LOCKED_MAX && s.blockedUntil == 0L) {
            n = n.copy(blockedUntil = if (lock.why == TimeLimit.Why.BEDTIME && lock.bedEndsAt > 0) lock.bedEndsAt else Long.MAX_VALUE)
            event = Event.BLOCKED
        }
        return n to event
    }

    /** The lockout after the [wrong]th wrong PIN in a row (a multiple of [PER_ROUND]). */
    fun lockoutFor(wrong: Int): Long = LOCKOUTS[(wrong / PER_ROUND - 1).coerceIn(0, LOCKOUTS.lastIndex)]

    /** The right PIN, or  pin reset: every count and lock is cleared (the list of tries stays for the summary). */
    fun clear(s: State): State = s.copy(wrong = 0, wrongLocked = 0, lockLenMs = 0L, blockedUntil = 0L, limitUntil = 0L)

    /** The wrong tries not yet in a summary, or null when there are fewer than [min]. */
    fun unreported(s: State, min: Int = 2): List<Try>? = s.tries.filter { it.at > s.reportedUpTo }.takeIf { it.size >= min }

    // ------------------------------------------------------------------ saved on the tablet

    private const val KEY = "pin_guard"

    fun load(context: Context): State = parse(Preferences.getPrefs(context).getString(KEY, null))

    fun save(context: Context, s: State) {
        Preferences.getPrefs(context).edit().putString(KEY, toJson(s)).apply()
    }

    @Synchronized
    fun update(context: Context, change: (State) -> State): State {
        val n = change(load(context))
        save(context, n)
        return n
    }

    fun toJson(s: State): String = JSONObject()
        .put("wrong", s.wrong).put("wrongLocked", s.wrongLocked)
        .put("lockLen", s.lockLenMs).put("lockWall", s.lockAtWall).put("lockElapsed", s.lockAtElapsed).put("lockBoot", s.lockBoot)
        .put("blocked", s.blockedUntil).put("limit", s.limitUntil).put("reported", s.reportedUpTo)
        .put("tries", JSONArray().apply { s.tries.forEach { put(JSONObject().put("at", it.at).put("why", it.why.name).put("pin", it.digits)) } })
        .toString()

    fun parse(raw: String?): State = try {
        if (raw.isNullOrEmpty()) State() else JSONObject(raw).let { o ->
            val arr = o.optJSONArray("tries") ?: JSONArray()
            State(
                wrong = o.optInt("wrong"), wrongLocked = o.optInt("wrongLocked"),
                lockLenMs = o.optLong("lockLen"), lockAtWall = o.optLong("lockWall"), lockAtElapsed = o.optLong("lockElapsed"),
                lockBoot = o.optInt("lockBoot", -1), blockedUntil = o.optLong("blocked"), limitUntil = o.optLong("limit"), reportedUpTo = o.optLong("reported"),
                tries = (0 until arr.length()).mapNotNull { i ->
                    arr.optJSONObject(i)?.let { t -> Try(t.optLong("at"), runCatching { TimeLimit.Why.valueOf(t.optString("why")) }.getOrDefault(TimeLimit.Why.OPEN), t.optString("pin")) }
                }
            )
        }
    } catch (e: Exception) {
        State()
    }
}
