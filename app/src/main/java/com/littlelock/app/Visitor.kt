package com.littlelock.app

import android.content.Context
import android.app.Activity
import android.content.Intent
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View

/**
 * Visitor Wi-Fi: on a sleepover, the other adult can add their Wi-Fi without the parent's PIN and without reaching LittleLock's
 * settings or the tablet's. Holding the lock button for [HOLD_MS] opens [VisitorWifiActivity], which can only hand a network to Android.
 * (A tap still opens the parent's PIN pad.)
 *
 * Without the device-owner role Android asks "Save this network?" in a small window of its own (from the Settings app). For a
 * couple of minutes after the visitor asked, that one window - and nothing else of the Settings app - is let through kid mode.
 */
object Visitor {

    private const val KEY_ON = "visitor_wifi_on"
    const val HOLD_MS = 3_000L
    const val DIALOG_MS = 2 * 60_000L

    fun isOn(context: Context): Boolean = Preferences.getPrefs(context).getBoolean(KEY_ON, true)

    fun setOn(context: Context, on: Boolean) {
        Preferences.getPrefs(context).edit().putBoolean(KEY_ON, on).apply()
    }

    /**
     * The lock button's holds. Shown: holding it [HOLD_MS] opens the Wi-Fi screen (when visitor Wi-Fi is on); letting go sooner is an
     * ordinary tap, and after the hold the tap is swallowed. Hidden by the parent ([Preferences.parentButtonHidden]): a tap does
     * nothing; letting go after [HOLD_MS] opens the Wi-Fi screen, and holding [PARENT_HOLD_MS] opens [openParent] - the parent's way in
     * when the button is hidden (and the tablet may be offline, so it can't be brought back from Discord).
     */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    fun attachHolds(button: View, activity: Activity, openParent: () -> Unit) {
        var opened = false
        var downAt = 0L
        fun wifi() {
            opened = true
            button.isPressed = false
            button.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            activity.startActivity(Intent(activity, VisitorWifiActivity::class.java))
        }
        val wifiNow = Runnable { wifi() }
        val parentNow = Runnable {
            opened = true
            button.isPressed = false
            button.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            openParent()
        }
        button.setOnTouchListener { v, e ->
            val hidden = Preferences.parentButtonHidden(activity)
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    opened = false
                    downAt = e.eventTime
                    if (hidden) v.postDelayed(parentNow, PARENT_HOLD_MS)
                    else if (isOn(activity)) v.postDelayed(wifiNow, HOLD_MS)
                    hidden                                   // hidden: the button takes no ordinary tap
                }
                MotionEvent.ACTION_UP -> {
                    v.removeCallbacks(wifiNow)
                    v.removeCallbacks(parentNow)
                    if (hidden && !opened && isOn(activity) && e.eventTime - downAt >= HOLD_MS) wifi()
                    opened || hidden
                }
                MotionEvent.ACTION_CANCEL -> {
                    v.removeCallbacks(wifiNow)
                    v.removeCallbacks(parentNow)
                    opened || hidden
                }
                else -> opened || hidden
            }
        }
    }

    /** Holding the hidden button this long opens the parent's PIN pad. */
    const val PARENT_HOLD_MS = 10_000L

    // ------------------------------------------------------------------ Android's own "Save this network?" window

    @Volatile private var dialogPackage: String? = null
    @Volatile private var dialogUntil = 0L

    /** A visitor just asked Android to save a network: its window (from [pkg]) may show for a little while. [now] is elapsedRealtime. */
    fun allowDialog(pkg: String, now: Long) {
        dialogPackage = pkg
        dialogUntil = now + DIALOG_MS
    }

    fun endDialog() {
        dialogPackage = null
        dialogUntil = 0L
    }

    /** Is this window Android's "Save this network?" that a visitor asked for (and not some other part of the Settings app)? */
    fun allows(pkg: String?, className: String?, now: Long): Boolean =
        pkg != null && pkg == dialogPackage && now < dialogUntil && isDialogClass(className)

    fun isDialogClass(className: String?): Boolean = className == null || className.startsWith("android.") ||
        className.contains("AddAppNetworks", ignoreCase = true) || className.contains("WifiDialog", ignoreCase = true)

    /** Checks what was typed before it goes to Android; null when fine. */
    fun problem(ssid: String, password: String): Problem? = when {
        ssid.isBlank() -> Problem.NO_NAME
        ssid.toByteArray().size > 32 -> Problem.NAME_TOO_LONG
        password.isNotEmpty() && password.length !in 8..63 -> Problem.BAD_PASSWORD
        else -> null
    }

    enum class Problem { NO_NAME, NAME_TOO_LONG, BAD_PASSWORD }
}
