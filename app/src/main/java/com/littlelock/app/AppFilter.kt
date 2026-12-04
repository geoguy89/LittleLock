package com.littlelock.app

import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings

/**
 * Decides which apps the child sees. Only apps the parent allowed are shown - an app that isn't on the list
 * (Settings, the Play Store, a browser...) never appears, however it got installed.
 */
object AppFilter {

    /** Apps that let a child change the device or install things - flagged in the parent's list. */
    val RISKY_PACKAGES = setOf(
        "com.android.settings",
        "com.android.vending",
        "com.google.android.packageinstaller",
        "com.android.packageinstaller"
    )

    /** What the child's home screen shows: allowed apps only, never LittleLock itself, sorted by name. */
    fun visibleApps(all: List<AppInfo>, allowed: Set<String>, ownPackage: String): List<AppInfo> =
        choosableApps(all, ownPackage).filter { it.packageName in allowed }

    /** What the parent can pick from: every launchable app except LittleLock, one entry per app, sorted by name. */
    fun choosableApps(all: List<AppInfo>, ownPackage: String): List<AppInfo> =
        all.filter { it.packageName != ownPackage }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }

    /** Screens that control the tablet: its settings, other home screens, installing and removing apps. Discord can't open these. */
    fun systemControls(pm: PackageManager): Set<String> {
        val intents = listOf(Settings.ACTION_SETTINGS, Settings.ACTION_WIFI_SETTINGS, Settings.ACTION_APPLICATION_SETTINGS,
            Settings.ACTION_ACCESSIBILITY_SETTINGS).map { Intent(it) } + Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return intents.flatMap { pm.queryIntentActivities(it, 0) }.map { it.activityInfo.packageName }.toSet() +
            setOf("com.android.settings", "com.google.android.packageinstaller", "com.android.packageinstaller")
    }

    /** Is [pkg] one of [controls], or another of the maker's settings apps (Amazon's Fire tablets have several)? */
    fun isSystemControl(pkg: String, controls: Set<String>): Boolean = pkg in controls || pkg.split('.').any { it == "settings" }

    /** The apps a parent means by [name]: the exact name (or package) if there is one, otherwise every app with those words in its name. */
    fun match(apps: List<AppInfo>, name: String): List<AppInfo> {
        val n = name.trim()
        if (n.isEmpty()) return emptyList()
        val exact = apps.filter { it.label.equals(n, ignoreCase = true) || it.packageName.equals(n, ignoreCase = true) }
        return exact.ifEmpty { apps.filter { it.label.contains(n, ignoreCase = true) } }
    }

    /** Every app with a launcher icon on this device. */
    fun launchableApps(pm: PackageManager): List<AppInfo> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(intent, 0).map { info ->
            AppInfo(info.loadLabel(pm).toString(), info.activityInfo.packageName)
        }
    }
}
