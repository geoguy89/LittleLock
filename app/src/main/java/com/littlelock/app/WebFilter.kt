package com.littlelock.app

import android.Manifest
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings

/**
 * The web filter: the whole tablet looks up names through a family-safe resolver (Android's own "Private DNS"), so adult sites don't
 * open in any app, and Google, Bing and YouTube answer in their safe / restricted versions. Android only lets an app set that once the
 * parent has allowed it from a computer ([adbCommand]), or when LittleLock is the device owner ([Kiosk]).
 */
object WebFilter {

    /** CleanBrowsing's free family filter. */
    const val HOST = "family-filter-dns.cleanbrowsing.org"

    private const val KEY_ON = "web_filter"
    private const val MODE = "private_dns_mode"
    private const val SPECIFIER = "private_dns_specifier"

    fun adbCommand(ownPackage: String): String = "adb shell pm grant $ownPackage ${Manifest.permission.WRITE_SECURE_SETTINGS}"

    fun isOn(context: Context): Boolean = Preferences.getPrefs(context).getBoolean(KEY_ON, false)

    private fun granted(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    /** Has the one-time computer step been done? */
    fun canSet(context: Context): Boolean = granted(context) || Kiosk.isOwner(context)

    /** Is the tablet really using the filter right now? */
    fun isActive(context: Context): Boolean =
        Settings.Global.getString(context.contentResolver, MODE) == "hostname" &&
            Settings.Global.getString(context.contentResolver, SPECIFIER) == HOST

    /** Turns the filter on or off; false when Android refused (then nothing is changed). Call from a background thread. */
    fun set(context: Context, on: Boolean): Boolean {
        if (!write(context, on)) return false
        Preferences.getPrefs(context).edit().putBoolean(KEY_ON, on).apply()
        return true
    }

    /** Puts the filter back if something switched it off. Call from a background thread. */
    fun enforce(context: Context) {
        if (isOn(context) && !isActive(context)) write(context, true)
    }

    private fun write(context: Context, on: Boolean): Boolean = try {
        if (granted(context)) {
            val cr = context.contentResolver
            if (on) Settings.Global.putString(cr, SPECIFIER, HOST)
            Settings.Global.putString(cr, MODE, if (on) "hostname" else "opportunistic")
        } else if (Kiosk.isOwner(context)) {
            val d = context.getSystemService(DevicePolicyManager::class.java)
            val a = ComponentName(context, DeviceAdminReceiver::class.java)
            val r = if (on) d.setGlobalPrivateDnsModeSpecifiedHost(a, HOST) else d.setGlobalPrivateDnsModeOpportunistic(a)
            r == DevicePolicyManager.PRIVATE_DNS_SET_NO_ERROR
        } else {
            false
        }
    } catch (e: Exception) {
        android.util.Log.w("WebFilter", "couldn't change the filter: ${e.message}")
        false
    }
}
