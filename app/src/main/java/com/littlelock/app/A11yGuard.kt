package com.littlelock.app

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import android.provider.Settings

/**
 * Keeps LittleLock's accessibility service - everything that blocks apps, closes them at bedtime and answers Discord - switched on.
 *  - **Self-repair**: when it finds the service switched off, it switches it back on (and tells the parent). Checked when LittleLock\'s
 *    screens come up, after a restart or an update, and every 15 minutes by an alarm (which works even while the service is off).
 *  - **No shortcut**: it takes LittleLock out of Android's accessibility shortcuts (holding both volume keys, the floating
 *    accessibility button), which a child can press by chance - or on purpose - to switch it off.
 * Both need Android's WRITE_SECURE_SETTINGS, granted once from a computer ([adbCommand]) - the same step as the web filter.
 */
object A11yGuard {

    private const val KEY_REPAIRED_SENT = "a11y_repaired_sent"

    /** The one command that allows it (and the web filter). */
    fun adbCommand(ownPackage: String): String = "adb shell pm grant $ownPackage ${Manifest.permission.WRITE_SECURE_SETTINGS}"

    fun canRepair(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    private fun component(context: Context) = ComponentName(context, AccessibilityMonitorService::class.java)

    /** The ways Android writes a service in its settings: "pkg/.Cls" and "pkg/pkg.Cls". */
    private fun names(context: Context): Set<String> = component(context).let { setOf(it.flattenToString(), it.flattenToShortString()) }

    /** Is LittleLock's service in Android's list of switched-on accessibility services? */
    fun isEnabled(context: Context): Boolean = isListed(Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), names(context))

    fun isListed(list: String?, names: Set<String>): Boolean = (list ?: "").split(':').any { it in names }

    /** [list] with [entry] added (once). */
    fun withEntry(list: String?, entry: String, names: Set<String>): String {
        val items = (list ?: "").split(':').filter { it.isNotBlank() }
        return if (items.any { it in names }) items.joinToString(":") else (items + entry).joinToString(":")
    }

    /** [list] with every form of our service taken out. */
    fun withoutEntry(list: String?, names: Set<String>): String = (list ?: "").split(':').filter { it.isNotBlank() && it !in names }.joinToString(":")

    /**
     * Switches the service back on if it is off (only in kid mode, and only with the permission). True when it repaired something.
     * Android binds the service again by itself within a few seconds.
     */
    fun repair(context: Context, why: String = ""): Boolean {
        if (!Preferences.isKidMode(context) || !canRepair(context) || isEnabled(context)) return false
        return try {
            val cr = context.contentResolver
            val list = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, withEntry(list, component(context).flattenToString(), names(context)))
            Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
            tellParent(context, why)
            true
        } catch (e: Exception) {
            ErrorLog.add(context, "couldn't switch the accessibility service back on: ${e.message}")
            false
        }
    }

    /** Android's accessibility shortcut settings (volume keys, the floating button, quick settings). */
    private val SHORTCUT_KEYS = listOf("accessibility_shortcut_target_service", "accessibility_button_targets", "accessibility_qs_targets",
        "accessibility_gesture_targets")

    /** Takes LittleLock out of every accessibility shortcut, so pressing one can't switch it off. True when something changed. */
    fun removeShortcuts(context: Context): Boolean {
        if (!Preferences.isKidMode(context) || !canRepair(context)) return false
        var changed = false
        val cr = context.contentResolver
        for (key in SHORTCUT_KEYS) {
            try {
                val v = Settings.Secure.getString(cr, key) ?: continue
                if (!isListed(v, names(context))) continue
                Settings.Secure.putString(cr, key, withoutEntry(v, names(context)))
                changed = true
            } catch (e: Exception) {
                // a key this Android doesn't have
            }
        }
        return changed
    }

    /** Both checks at once - called from LittleLock's screens, after a restart or update, and by the alarm. */
    fun check(context: Context, why: String) {
        removeShortcuts(context)
        repair(context, why)
    }

    private fun tellParent(context: Context, why: String) {
        val p = Preferences.getPrefs(context)
        val now = System.currentTimeMillis()
        ErrorLog.add(context, "the accessibility service was off - switched back on" + if (why.isEmpty()) "" else " ($why)")
        if (now - p.getLong(KEY_REPAIRED_SENT, 0L) < 10 * 60_000L) return
        p.edit().putLong(KEY_REPAIRED_SENT, now).apply()
        val url = Preferences.getWebhookUrl(context) ?: return
        Thread { DiscordWebhookService.sendNote(url, Preferences.titled(context, "🛠 LittleLock repaired itself"),
            "LittleLock's accessibility service had been switched off - it switched it back on by itself" +
                (if (why.isEmpty()) "." else " (noticed $why).") + " Blocking, bedtime and Discord commands work again.") }.start()
    }

    // ------------------------------------------------------------------ the 15-minute alarm

    /** Sets (or keeps) the alarm that checks every 15 minutes, even while the service is off. */
    fun schedule(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(context, 7, Intent(context, Receiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        am.setInexactRepeating(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + AlarmManager.INTERVAL_FIFTEEN_MINUTES,
            AlarmManager.INTERVAL_FIFTEEN_MINUTES, pi)
    }

    /** The alarm, a restart and LittleLock being updated all end up here. */
    class Receiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            val why = when (intent?.action) {
                Intent.ACTION_MY_PACKAGE_REPLACED -> "after an update"
                Intent.ACTION_BOOT_COMPLETED -> "after a restart"
                else -> "on the 15-minute check"
            }
            check(context, why)
            schedule(context)
        }
    }
}
