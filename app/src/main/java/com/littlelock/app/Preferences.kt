package com.littlelock.app

import android.content.Context
import android.content.SharedPreferences
import java.util.Base64

/**
 * SharedPreferences helper for the app's settings and the (hashed) parent PIN. What belongs to one child (apps, look, name) is in [Profiles].
 */
object Preferences {

    private const val PREFS_NAME = "littlelock_prefs"
    private const val KEY_PIN = "pin"
    private const val KEY_WEBHOOK_URL = "webhook_url"
    private const val KEY_NOTIF_APP_LAUNCH = "notif_app_launch"
    private const val KEY_NOTIF_DAILY_SUMMARY = "notif_daily_summary"
    private const val KEY_NOTIF_BLOCKED_APPS = "notif_blocked_apps"
    private const val KEY_PIN_SET = "pin_set"
    private const val KEY_PIN_HASH = "pin_hash"
    private const val KEY_PIN_SALT = "pin_salt"
    private const val KEY_FAILED_ATTEMPTS = "pin_failed_attempts"
    private const val KEY_LOCKOUT_UNTIL = "pin_lockout_until"
    private const val KEY_KID_MODE = "kid_mode"
    private const val KEY_BLOCK_SHADE = "block_shade"
    private const val KEY_KIOSK = "kiosk"
    private const val KEY_USAGE_EVERY = "usage_every_h"
    private const val KEY_USAGE_LAST = "usage_last_sent"
    private const val KEY_USAGE_LAST_USED = "usage_last_used"
    private const val KEY_IDLE = "idle_minutes"
    private const val KEY_LIMIT_ON = "limit_on"
    private const val KEY_LIMIT_MIN = "limit_minutes"
    private const val KEY_USED_MS = "used_ms"
    private const val KEY_USED_DAY = "used_day"
    private const val KEY_FORCE_LOCK = "force_lock"
    private const val KEY_EXTENDED_UNTIL = "extended_until"
    private const val KEY_BED_ON = "bed_on"
    private const val KEY_BED_START = "bed_start_min"
    private const val KEY_BED_MINUTES = "bed_minutes"       // before 1.8: how long it lasted; now only read to carry that over
    private const val KEY_BED_END = "bed_end_min"
    private const val KEY_BED_WKND_ON = "bed_weekend_on"
    private const val KEY_BED_WKND_START = "bed_weekend_start_min"
    private const val KEY_BED_WKND_END = "bed_weekend_end_min"
    private const val KEY_SUMMARY_MIN = "summary_min"
    private const val KEY_DAY_START = "day_start_min"
    private const val KEY_VOLUME_MAX = "volume_max_pct"
    private const val KEY_NOTIF_WRONG_PIN = "notif_wrong_pin"
    private const val KEY_SHUFFLE_PIN = "shuffle_pin"
    private const val KEY_OWN_NAV = "own_nav_bar"
    private const val KEY_CLOSE_ON_HOME = "close_on_home"
    private const val KEY_CLEAR_BUTTON = "clear_apps_button"
    private const val KEY_LOCK_WARNING = "lock_warning"
    private const val KEY_PARENT_BUTTON = "parent_button"
    private const val KEY_REMOTE_ON = "remote_on"
    private const val KEY_DISCORD_TOKEN = "discord_bot_token"
    private const val KEY_DISCORD_CHANNEL = "discord_channel"
    private const val KEY_DISCORD_USERS = "discord_users"
    private const val KEY_DISCORD_LAST = "discord_last_id"

    fun getPrefs(context: Context): SharedPreferences {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    /** True once a parent PIN exists (hashed, or an old plain one from before 1.2 that is migrated on first use). */
    fun isPinSet(context: Context): Boolean {
        val prefs = getPrefs(context)
        return prefs.contains(KEY_PIN_HASH) || !prefs.getString(KEY_PIN, null).isNullOrEmpty()
    }

    /** Stores the PIN as a salted hash; the PIN itself is never written. */
    fun setPin(context: Context, pin: String) {
        require(PinHasher.isValidPin(pin)) { "PIN must be ${PinHasher.PIN_LENGTH} digits" }
        val salt = PinHasher.newSalt()
        getPrefs(context).edit()
            .putString(KEY_PIN_SALT, b64(salt))
            .putString(KEY_PIN_HASH, b64(PinHasher.hash(pin, salt)))
            .remove(KEY_PIN)
            .putBoolean(KEY_PIN_SET, true)
            .putInt(KEY_FAILED_ATTEMPTS, 0)
            .putLong(KEY_LOCKOUT_UNTIL, 0L)
            .apply()
        PinGuard.update(context) { PinGuard.clear(it) }
    }

    fun verifyPin(context: Context, pin: String): Boolean {
        val prefs = getPrefs(context)
        val hash = prefs.getString(KEY_PIN_HASH, null)
        val salt = prefs.getString(KEY_PIN_SALT, null)
        if (hash != null && salt != null) {
            return PinHasher.verify(pin, unb64(salt), unb64(hash))
        }
        // a PIN saved in plain text by version 1.1 or older: check it once, then store it hashed
        val legacy = prefs.getString(KEY_PIN, null)
        if (!legacy.isNullOrEmpty() && legacy == pin) {
            setPin(context, pin)
            return true
        }
        return false
    }

    /** Tell the parent in Discord when a wrong PIN is typed. On by default. */
    fun isWrongPinNotifEnabled(context: Context): Boolean = getPrefs(context).getBoolean(KEY_NOTIF_WRONG_PIN, true)

    fun setWrongPinNotifEnabled(context: Context, on: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_NOTIF_WRONG_PIN, on).apply()
    }

    /** The right PIN (or a new one): wrong-PIN lockouts and the "pad off" are cleared - see [PinGuard]. */
    fun resetFailedPins(context: Context) {
        getPrefs(context).edit().putInt(KEY_FAILED_ATTEMPTS, 0).putLong(KEY_LOCKOUT_UNTIL, 0L).apply()
        PinGuard.update(context) { PinGuard.clear(it) }
    }

    /** The PIN pad numbers in a new place every time, so nobody learns the PIN by watching (off by default). */
    fun isShufflePin(context: Context): Boolean = getPrefs(context).getBoolean(KEY_SHUFFLE_PIN, false)

    fun setShufflePin(context: Context, on: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_SHUFFLE_PIN, on).apply()
    }

    /** LittleLock's own Back and Home bar over the system's bottom strip and taskbar, in kid mode (off by default) - see [NavBar]. */
    fun isOwnNavBar(context: Context): Boolean = getPrefs(context).getBoolean(KEY_OWN_NAV, false)

    fun setOwnNavBar(context: Context, on: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_OWN_NAV, on).apply()
    }

    /** Back on the home screen, the child's apps are closed and never kept in Recents (on by default). */
    fun isCloseOnHome(context: Context): Boolean = getPrefs(context).getBoolean(KEY_CLOSE_ON_HOME, true)

    fun setCloseOnHome(context: Context, on: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_CLOSE_ON_HOME, on).apply()
    }

    /**
     * The lock button that opens the parent PIN pad shows (the default). Hidden (from Discord:  parent button off), the child sees no
     * way in at all; the parent still gets in by holding the empty corner for 10 seconds (see [Visitor.attachHolds]).
     */
    fun isParentButton(context: Context): Boolean = getPrefs(context).getBoolean(KEY_PARENT_BUTTON, true)

    fun setParentButton(context: Context, on: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_PARENT_BUTTON, on).apply()
    }

    /** The button is hidden right now (only in kid mode). */
    fun parentButtonHidden(context: Context): Boolean = !isParentButton(context) && isKidMode(context)

    /** The little clock and notes before bedtime / the end of the time (on by default) - see [LockWarning]. */
    fun isLockWarning(context: Context): Boolean = getPrefs(context).getBoolean(KEY_LOCK_WARNING, true)

    fun setLockWarning(context: Context, on: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_LOCK_WARNING, on).apply()
    }

    /** A "Clear apps" button on the home screen (off by default) - see [AppClearer]. */
    fun isClearAppsButton(context: Context): Boolean = getPrefs(context).getBoolean(KEY_CLEAR_BUTTON, false)

    fun setClearAppsButton(context: Context, on: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_CLEAR_BUTTON, on).apply()
    }

    /** Kid mode on: only allowed apps are shown and other apps are sent back home. On by default. */
    fun isKidMode(context: Context): Boolean = getPrefs(context).getBoolean(KEY_KID_MODE, true)

    fun setKidMode(context: Context, on: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_KID_MODE, on).apply()
    }

    /** Keep the child out of the notification shade and quick settings while kid mode is on. On by default. */
    fun isBlockShade(context: Context): Boolean = getPrefs(context).getBoolean(KEY_BLOCK_SHADE, true)

    fun setBlockShade(context: Context, on: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_BLOCK_SHADE, on).apply()
    }

    /** Stop playing sound and video when the screen goes off (kid mode). On by default. */
    fun isStopMedia(context: Context): Boolean = getPrefs(context).getBoolean("stop_media", true)

    fun setStopMedia(context: Context, on: Boolean) {
        getPrefs(context).edit().putBoolean("stop_media", on).apply()
    }

    /** Kiosk lockdown (needs the device-owner step, see [Kiosk]). On by default: if the parent set it up, they want it. */
    fun isKioskOn(context: Context): Boolean = getPrefs(context).getBoolean(KEY_KIOSK, true)

    fun setKioskOn(context: Context, on: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_KIOSK, on).apply()
    }

    /** Hours between usage updates posted to the Discord channel (0 = none). */
    fun getUsageEvery(context: Context): Int = getPrefs(context).getInt(KEY_USAGE_EVERY, 2)

    fun setUsageEvery(context: Context, hours: Int) {
        getPrefs(context).edit().putInt(KEY_USAGE_EVERY, hours.coerceIn(0, 24)).apply()
    }

    fun getUsageLast(context: Context): Long = getPrefs(context).getLong(KEY_USAGE_LAST, 0L)

    fun getUsageLastUsed(context: Context): Long = getPrefs(context).getLong(KEY_USAGE_LAST_USED, 0L)

    fun setUsageSent(context: Context, at: Long, usedMs: Long) {
        getPrefs(context).edit().putLong(KEY_USAGE_LAST, at).putLong(KEY_USAGE_LAST_USED, usedMs).apply()
    }

    /** Minutes without a touch before LittleLock puts the screen to sleep (0 = never). */
    fun getIdleMinutes(context: Context): Int = getPrefs(context).getInt(KEY_IDLE, Idle.DEFAULT_MINUTES)

    fun setIdleMinutes(context: Context, minutes: Int) {
        getPrefs(context).edit().putInt(KEY_IDLE, if (minutes in Idle.CHOICES) minutes else Idle.DEFAULT_MINUTES).apply()
    }

    /** When "today" starts over, as minutes after midnight (the parent can move it; midnight by default). */
    fun getDayStart(context: Context): Int = getPrefs(context).getInt(KEY_DAY_START, 0).coerceIn(0, 24 * 60 - 1)

    /** The day [now] belongs to, counting from the parent's "new day starts at" time. */
    fun today(context: Context, now: Long = System.currentTimeMillis()): String = UsageLog.dayKey(now, getDayStart(context))

    private fun dayKey(p: SharedPreferences, now: Long): String = UsageLog.dayKey(now, p.getInt(KEY_DAY_START, 0).coerceIn(0, 24 * 60 - 1))

    /** Daily summary time, as minutes after midnight (from the old hour / minute settings if those were used). */
    private fun summaryMin(p: SharedPreferences): Int =
        if (p.contains(KEY_SUMMARY_MIN)) p.getInt(KEY_SUMMARY_MIN, TimeLimit.DEFAULT_SUMMARY)
        else p.getInt("daily_summary_hour", 23) * 60 + p.getInt("daily_summary_minute", 59)

    fun getSummaryMin(context: Context): Int = summaryMin(getPrefs(context)).coerceIn(0, 24 * 60 - 1)

    /**
     * The screen-time settings; today's used time starts again at 0 each new day. With limits per child ([Profiles.limitsPerChild]) the
     * limit, bedtime, lock and extension are the child's own - [forId] names one, otherwise it is [Profiles.timeTarget]; the time the
     * daily summary goes out and when the day starts stay one setting for the tablet.
     */
    fun timeSettings(context: Context, now: Long = System.currentTimeMillis(), forId: String? = null): TimeLimit.Settings {
        val base = deviceTime(context, now)
        if (!Profiles.limitsPerChild(context)) return withPenalty(context, base, Penalty.TABLET, now)
        val child = forId?.let { Profiles.get(context, it) } ?: Profiles.timeTarget(context)
        val t = child.time
        return withPenalty(context, base.copy(
            limitOn = t.limitOn, limitMinutes = t.limitMinutes,
            usedMs = if (child.usedDay == today(context, now)) t.usedMs else if (Penalty.usesLimit(context, t.limitOn, t.bedOn)) Penalty.startingUsedMs(context, child.id, today(context, now)) else 0L,
            forceLock = t.forceLock, extendedUntil = t.extendedUntil,
            bedOn = t.bedOn, bedStartMin = t.bedStartMin, bedEndMin = t.bedEndMin,
            bedWeekendOn = t.bedWeekendOn, bedWeekendStartMin = t.bedWeekendStartMin, bedWeekendEndMin = t.bedWeekendEndMin
        ), child.id, now)
    }

    /** A wrong-PIN penalty for today that comes off bedtime (the default, see [Penalty.usesBedtime]): today's bedtime starts that much earlier. */
    private fun withPenalty(context: Context, s: TimeLimit.Settings, who: String, now: Long): TimeLimit.Settings =
        if (!Penalty.usesBedtime(context, s.limitOn, s.bedOn)) s else s.copy(bedEarlyMin = Penalty.pendingMinutes(context, who, today(context, now)))

    fun saveTimeSettings(context: Context, s: TimeLimit.Settings, now: Long = System.currentTimeMillis(), forId: String? = null) {
        if (!Profiles.limitsPerChild(context)) {
            saveDeviceTime(context, s, now)
            return
        }
        val child = forId?.let { Profiles.get(context, it) } ?: Profiles.timeTarget(context)
        saveDeviceTime(context, s, now, sharedOnly = true)
        Profiles.save(context, child.copy(usedDay = UsageLog.dayKey(now, s.dayStartMin.coerceIn(0, 24 * 60 - 1)),
            time = s.copy(summaryMin = TimeLimit.DEFAULT_SUMMARY, dayStartMin = 0)))
    }

    /** The tablet-wide screen-time settings (the only ones unless limits are per child). */
    fun deviceTime(context: Context, now: Long = System.currentTimeMillis()): TimeLimit.Settings {
        val p = getPrefs(context)
        val sameDay = p.getString(KEY_USED_DAY, "") == dayKey(p, now)
        val bedStart = p.getInt(KEY_BED_START, TimeLimit.DEFAULT_BED_START)
        return TimeLimit.Settings(
            limitOn = p.getBoolean(KEY_LIMIT_ON, false),
            limitMinutes = p.getInt(KEY_LIMIT_MIN, 60),
            usedMs = if (sameDay) p.getLong(KEY_USED_MS, 0L) else if (Penalty.usesLimit(context, p.getBoolean(KEY_LIMIT_ON, false), p.getBoolean(KEY_BED_ON, true))) Penalty.startingUsedMs(context, Penalty.TABLET, dayKey(p, now)) else 0L,   // a new day starts with any wrong-PIN penalty
            forceLock = p.getBoolean(KEY_FORCE_LOCK, false),
            extendedUntil = p.getLong(KEY_EXTENDED_UNTIL, 0L),
            bedOn = p.getBoolean(KEY_BED_ON, true),
            bedStartMin = p.getInt(KEY_BED_START, TimeLimit.DEFAULT_BED_START),
            bedEndMin = if (p.contains(KEY_BED_END)) p.getInt(KEY_BED_END, TimeLimit.DEFAULT_BED_END)
                        else if (p.contains(KEY_BED_MINUTES)) (bedStart + p.getInt(KEY_BED_MINUTES, 0)) % (24 * 60)    // carried over from "lasts N hours"
                        else TimeLimit.DEFAULT_BED_END,
            summaryMin = summaryMin(p),
            dayStartMin = p.getInt(KEY_DAY_START, 0),
            volumeMax = VolumeLock.clean(p.getInt(KEY_VOLUME_MAX, VolumeLock.OFF)),
            bedWeekendOn = p.getBoolean(KEY_BED_WKND_ON, false),
            bedWeekendStartMin = p.getInt(KEY_BED_WKND_START, TimeLimit.DEFAULT_WEEKEND_START),
            bedWeekendEndMin = p.getInt(KEY_BED_WKND_END, TimeLimit.DEFAULT_WEEKEND_END)
        )
    }

    private fun saveDeviceTime(context: Context, s: TimeLimit.Settings, now: Long, sharedOnly: Boolean = false) {
        if (sharedOnly) {
            getPrefs(context).edit()
                .putInt(KEY_SUMMARY_MIN, s.summaryMin.coerceIn(0, 24 * 60 - 1))
                .putInt(KEY_DAY_START, s.dayStartMin.coerceIn(0, 24 * 60 - 1))
                .putInt(KEY_VOLUME_MAX, VolumeLock.clean(s.volumeMax))
                .apply()
            return
        }
        getPrefs(context).edit()
            .putBoolean(KEY_LIMIT_ON, s.limitOn)
            .putInt(KEY_LIMIT_MIN, s.limitMinutes.coerceIn(TimeLimit.MIN_LIMIT, TimeLimit.MAX_LIMIT))
            .putLong(KEY_USED_MS, s.usedMs)
            .putString(KEY_USED_DAY, UsageLog.dayKey(now, s.dayStartMin.coerceIn(0, 24 * 60 - 1)))
            .putBoolean(KEY_FORCE_LOCK, s.forceLock)
            .putLong(KEY_EXTENDED_UNTIL, s.extendedUntil)
            .putBoolean(KEY_BED_ON, s.bedOn)
            .putInt(KEY_BED_START, s.bedStartMin.coerceIn(0, 24 * 60 - 1))
            .putInt(KEY_BED_END, s.bedEndMin.coerceIn(0, 24 * 60 - 1))
            .putBoolean(KEY_BED_WKND_ON, s.bedWeekendOn)
            .putInt(KEY_BED_WKND_START, s.bedWeekendStartMin.coerceIn(0, 24 * 60 - 1))
            .putInt(KEY_BED_WKND_END, s.bedWeekendEndMin.coerceIn(0, 24 * 60 - 1))
            .putInt(KEY_SUMMARY_MIN, s.summaryMin.coerceIn(0, 24 * 60 - 1))
            .putInt(KEY_DAY_START, s.dayStartMin.coerceIn(0, 24 * 60 - 1))
            .putInt(KEY_VOLUME_MAX, VolumeLock.clean(s.volumeMax))
            .apply()
    }

    /** The loudest the media volume may go, in percent, or [VolumeLock.OFF]. One setting for the whole tablet. */
    fun getVolumeMax(context: Context): Int = VolumeLock.clean(getPrefs(context).getInt(KEY_VOLUME_MAX, VolumeLock.OFF))

    /** Counts [deltaMs] of screen time for today (only while a limit is set and the tablet is open). */
    fun addUsedMs(context: Context, deltaMs: Long, now: Long = System.currentTimeMillis()): TimeLimit.Settings {
        if (Profiles.limitsPerChild(context) && Profiles.current(context) == null) return timeSettings(context, now)     // on the picker nobody is using time
        val s = TimeLimit.addUsage(timeSettings(context, now), deltaMs, now)
        saveTimeSettings(context, s, now)
        return s
    }

    /** Is the tablet locked by screen time right now? */
    fun isTimeLocked(context: Context, now: Long = System.currentTimeMillis()): Boolean {
        if (Profiles.limitsPerChild(context) && Profiles.current(context) == null) return false     // the picker stays open: each child's lock shows when they sign in
        return TimeLimit.state(timeSettings(context, now), now).locked
    }

    /** What this tablet is called in Discord ("" = the only tablet: it answers every command). */
    fun getTabletName(context: Context): String = getPrefs(context).getString("tablet_name", "") ?: ""

    fun setTabletName(context: Context, name: String) {
        getPrefs(context).edit().putString("tablet_name", name).apply()
    }

    /** A Discord note's title, with the tablet's name in front when it has one. */
    fun titled(context: Context, title: String): String = getTabletName(context).let { if (it.isEmpty()) title else "$it · $title" }

    fun isRemoteOn(context: Context): Boolean = getPrefs(context).getBoolean(KEY_REMOTE_ON, false)

    fun setRemoteOn(context: Context, on: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_REMOTE_ON, on).apply()
    }

    fun getDiscordToken(context: Context): String = getPrefs(context).getString(KEY_DISCORD_TOKEN, "") ?: ""

    fun getDiscordChannel(context: Context): String = getPrefs(context).getString(KEY_DISCORD_CHANNEL, "") ?: ""

    fun getDiscordUsers(context: Context): String = getPrefs(context).getString(KEY_DISCORD_USERS, "") ?: ""

    fun setDiscordRemote(context: Context, token: String, channel: String, users: String) {
        getPrefs(context).edit()
            .putString(KEY_DISCORD_TOKEN, token.trim())
            .putString(KEY_DISCORD_CHANNEL, channel.trim())
            .putString(KEY_DISCORD_USERS, users.trim())
            .remove(KEY_DISCORD_LAST)                    // a changed channel starts fresh: nothing old is replayed
            .apply()
    }

    fun getDiscordLast(context: Context): String = getPrefs(context).getString(KEY_DISCORD_LAST, "") ?: ""

    fun setDiscordLast(context: Context, id: String) {
        getPrefs(context).edit().putString(KEY_DISCORD_LAST, id).apply()
    }

    private fun b64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    private fun unb64(text: String): ByteArray = Base64.getDecoder().decode(text)

    fun getWebhookUrl(context: Context): String? {
        return getPrefs(context).getString(KEY_WEBHOOK_URL, null)
    }

    fun setWebhookUrl(context: Context, url: String?) {
        getPrefs(context).edit().putString(KEY_WEBHOOK_URL, url).apply()
    }

    fun isAppLaunchNotifEnabled(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_NOTIF_APP_LAUNCH, true)
    }

    fun setAppLaunchNotifEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_NOTIF_APP_LAUNCH, enabled).apply()
    }

    fun isDailySummaryEnabled(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_NOTIF_DAILY_SUMMARY, true)
    }

    fun setDailySummaryEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_NOTIF_DAILY_SUMMARY, enabled).apply()
    }

    fun isBlockedAppsNotifEnabled(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_NOTIF_BLOCKED_APPS, true)
    }

    fun setBlockedAppsNotifEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_NOTIF_BLOCKED_APPS, enabled).apply()
    }

    // ------------------------------------------------------------------ what was used, app by app (see [UsageLog])

    private const val KEY_USAGE_LOG = "usage_log"
    private const val KEY_SUMMARY_DUE = "summary_due"
    private const val KEY_SUMMARY_PENDING = "summary_pending"
    private const val KEY_UPDATE_SEEN = "update_seen_tag"

    @Synchronized
    fun usageData(context: Context): UsageData = UsageLog.parse(getPrefs(context).getString(KEY_USAGE_LOG, null))

    /** Adds time in front and/or openings for [pkg] to today. */
    @Synchronized
    fun recordUsage(context: Context, pkg: String, ms: Long, opens: Int, now: Long = System.currentTimeMillis()) {
        val before = usageData(context)
        val after = UsageLog.add(before, today(context, now), pkg, ms, opens)
        if (after !== before) getPrefs(context).edit().putString(KEY_USAGE_LOG, UsageLog.serialize(after)).apply()
    }

    /** How many times an app was opened today (every app counts, however it is named). */
    fun getDailyLaunchCount(context: Context, now: Long = System.currentTimeMillis()): Int =
        UsageLog.totalOpens(usageData(context), today(context, now))

    /** "• YouTube Kids - 1 h 5 min, opened 3 times" lines for today, for the Discord notes. */
    fun usageToday(context: Context, now: Long = System.currentTimeMillis(), bold: Boolean = true): String =
        UsageLog.itemised(usageData(context), today(context, now), { appLabel(context, it) }, bold = bold)

    /** The app's name as the child sees it (the package name when it has been removed). */
    fun appLabel(context: Context, pkg: String): String = try {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) {
        pkg
    }

    /** The moment the next daily summary is meant for: it reports the day that moment falls on, even when it runs late. */
    fun getSummaryDue(context: Context): Long = getPrefs(context).getLong(KEY_SUMMARY_DUE, 0L)

    fun setSummaryDue(context: Context, at: Long) {
        getPrefs(context).edit().putLong(KEY_SUMMARY_DUE, at).apply()
    }

    /** The day of a summary that Discord hasn't accepted yet (no internet): it is built again from the log and retried. */
    fun getPendingSummary(context: Context): String? = getPrefs(context).getString(KEY_SUMMARY_PENDING, null)

    fun setPendingSummary(context: Context, text: String?) {
        getPrefs(context).edit().apply { if (text == null) remove(KEY_SUMMARY_PENDING) else putString(KEY_SUMMARY_PENDING, text) }.apply()
    }

    /** The release tag the parent has already been told about (so the notice shows once). */
    fun getUpdateSeen(context: Context): String = getPrefs(context).getString(KEY_UPDATE_SEEN, "") ?: ""

    /** Why the last self-update didn't install (shown in parent settings so it can be put right); "" when it did or none was tried. */
    fun getUpdateError(context: Context): String = getPrefs(context).getString("update_error", "") ?: ""

    fun setUpdateError(context: Context, why: String) {
        getPrefs(context).edit().putString("update_error", why).apply()
    }

    fun setUpdateSeen(context: Context, tag: String) {
        getPrefs(context).edit().putString(KEY_UPDATE_SEEN, tag).apply()
    }
}
