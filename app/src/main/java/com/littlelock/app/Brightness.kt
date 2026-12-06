package com.littlelock.app

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * The brightness slider on LittleLock's Back / Home bar. Changing the screen's brightness needs Android's "Modify system settings"
 * permission, which the parent grants once (or, as the device owner, LittleLock may set it anyway). Moving the slider switches
 * automatic brightness off, as the system's own slider does.
 */
object Brightness {

    private const val KEY_SLIDER = "brightness_slider"
    private const val MAX = 255

    /** The parent wants the slider on the bar (off by default). */
    fun isSliderOn(context: Context): Boolean = Preferences.getPrefs(context).getBoolean(KEY_SLIDER, false)

    fun setSliderOn(context: Context, on: Boolean) {
        Preferences.getPrefs(context).edit().putBoolean(KEY_SLIDER, on).apply()
    }

    /** May LittleLock change the brightness? */
    fun canSet(context: Context): Boolean = Kiosk.isOwner(context) || Settings.System.canWrite(context)

    /** Show the slider: wanted, and allowed. */
    fun showSlider(context: Context): Boolean = isSliderOn(context) && canSet(context)

    /** Slider position (0-100) to the system's brightness (1-255), on a curve so the low end isn't all crammed into the first notch. */
    fun toLevel(percent: Int): Int = (MAX * (percent.coerceIn(0, 100) / 100.0).pow(2.2)).roundToInt().coerceIn(1, MAX)

    fun toPercent(level: Int): Int = (100 * (level.coerceIn(0, MAX) / MAX.toDouble()).pow(1 / 2.2)).roundToInt().coerceIn(0, 100)

    fun currentPercent(context: Context): Int = try {
        toPercent(Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS))
    } catch (e: Exception) {
        50
    }

    fun set(context: Context, percent: Int) {
        val level = toLevel(percent).toString()
        try {
            if (Kiosk.isOwner(context)) {
                val dpm = context.getSystemService(DevicePolicyManager::class.java) ?: return
                val admin = ComponentName(context, DeviceAdminReceiver::class.java)
                dpm.setSystemSetting(admin, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL.toString())
                dpm.setSystemSetting(admin, Settings.System.SCREEN_BRIGHTNESS, level)
            } else if (Settings.System.canWrite(context)) {
                Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, level.toInt())
            }
        } catch (e: Exception) {
            android.util.Log.w("Brightness", "couldn't set the brightness: ${e.message}")
        }
    }
}
