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

    /**
     * AdGuard's free family filter: the same - adult sites blocked, safe search, YouTube's restricted mode - and the advertising
     * networks games load from too, so the ads shown between rounds mostly don't load. Used when [blocksAds] (the default).
     */
    const val ADS_HOST = "family.adguard-dns.com"
    private const val KEY_ADS = "web_filter_ads"

    /** Block ads as well (on by default). */
    fun blocksAds(context: Context): Boolean = Preferences.getPrefs(context).getBoolean(KEY_ADS, true)

    /** The resolver the tablet should use. */
    fun host(context: Context): String = if (blocksAds(context)) ADS_HOST else HOST

    /** Blocks ads too, or not; with the filter on it changes at once. False when Android refused. Call from a background thread. */
    fun setBlockAds(context: Context, on: Boolean): Boolean {
        Preferences.getPrefs(context).edit().putBoolean(KEY_ADS, on).apply()
        return !isOn(context) || write(context, true)
    }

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
            Settings.Global.getString(context.contentResolver, SPECIFIER) == host(context)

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
            if (on) Settings.Global.putString(cr, SPECIFIER, host(context))
            Settings.Global.putString(cr, MODE, if (on) "hostname" else "opportunistic")
        } else if (Kiosk.isOwner(context)) {
            val d = context.getSystemService(DevicePolicyManager::class.java)
            val a = ComponentName(context, DeviceAdminReceiver::class.java)
            val r = if (on) d.setGlobalPrivateDnsModeSpecifiedHost(a, host(context)) else d.setGlobalPrivateDnsModeOpportunistic(a)
            r == DevicePolicyManager.PRIVATE_DNS_SET_NO_ERROR
        } else {
            false
        }
    } catch (e: Exception) {
        android.util.Log.w("WebFilter", "couldn't change the filter: ${e.message}")
        false
    }
}
