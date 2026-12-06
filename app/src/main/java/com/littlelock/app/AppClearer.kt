package com.littlelock.app

import android.app.ActivityManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.view.accessibility.AccessibilityNodeInfo

/**
 * "Clear apps": closes everything the child had running, except LittleLock. Android 14 and newer no longer let one app close
 * another, so it is done in the ways that still work:
 *  - LittleLock is the device owner: each allowed app is hidden and at once shown again, which makes Android stop it completely.
 *  - Otherwise the accessibility service opens Recents and presses its "Clear all" (behind a plain cover), then comes home.
 *    On Android 13 and older the apps' background processes are also closed directly.
 */
object AppClearer {

    /** The running accessibility service (it does the Recents part), or null when it is off. */
    @Volatile var service: AccessibilityMonitorService? = null

    /** Is this node Recents' "Clear all" button? By its words (any capitalisation) or by Launcher3's view id. */
    fun isClearAll(text: CharSequence?, description: CharSequence?, viewId: String?): Boolean {
        fun says(s: CharSequence?) = s?.toString()?.trim()?.lowercase()?.let { it == "clear all" || it == "close all" || it == "clear all apps" } == true
        return says(text) || says(description) || viewId?.substringAfter('/')?.let { it == "clear_all" || it == "clear_all_button" } == true
    }

    /** The "Clear all" button under [root] (or the clickable view holding it), or null. */
    fun findClearAll(root: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        root ?: return null
        val queue = ArrayDeque<AccessibilityNodeInfo>().apply { add(root) }
        var seen = 0
        while (queue.isNotEmpty() && seen++ < 2000) {
            val n = queue.removeFirst()
            if (isClearAll(n.text, n.contentDescription, n.viewIdResourceName)) {
                var c: AccessibilityNodeInfo? = n
                while (c != null && !c.isClickable) c = c.parent
                return c ?: n
            }
            for (i in 0 until n.childCount) n.getChild(i)?.let { queue.add(it) }
        }
        return null
    }

    /** The first scrollable view under [root] (Recents' list, to bring "Clear all" into reach), or null. */
    fun findScrollable(root: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        root ?: return null
        val queue = ArrayDeque<AccessibilityNodeInfo>().apply { add(root) }
        var seen = 0
        while (queue.isNotEmpty() && seen++ < 2000) {
            val n = queue.removeFirst()
            if (n.isScrollable) return n
            for (i in 0 until n.childCount) n.getChild(i)?.let { queue.add(it) }
        }
        return null
    }

    /** Device owner: hiding a package stops it completely; it is shown again at once. True when it worked for every app. */
    fun stopAsOwner(context: Context, packages: Collection<String>): Boolean {
        val dpm = context.getSystemService(DevicePolicyManager::class.java) ?: return false
        val admin = ComponentName(context, DeviceAdminReceiver::class.java)
        var ok = true
        packages.forEach { pkg ->
            try {
                if (!dpm.isApplicationHidden(admin, pkg)) {
                    dpm.setApplicationHidden(admin, pkg, true)
                    dpm.setApplicationHidden(admin, pkg, false)
                }
            } catch (e: Exception) {
                ok = false
            }
        }
        return ok
    }

    /** Android 13 and older still let LittleLock close other apps' background processes (later versions ignore this). */
    fun killBackground(context: Context, packages: Collection<String>) {
        val am = context.getSystemService(ActivityManager::class.java) ?: return
        packages.forEach { pkg ->
            try {
                am.killBackgroundProcesses(pkg)
            } catch (e: Exception) {
                // not running
            }
        }
    }
}
