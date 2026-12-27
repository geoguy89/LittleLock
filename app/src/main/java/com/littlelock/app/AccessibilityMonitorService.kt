package com.littlelock.app

import android.accessibilityservice.AccessibilityService
import android.app.ActivityManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.PowerManager
import android.widget.FrameLayout
import android.widget.TextView
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.graphics.Rect
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import android.view.accessibility.AccessibilityWindowInfo
import android.view.inputmethod.InputMethodManager
import android.util.Log

/**
 * Accessibility service that keeps kid mode in force and reports usage.
 *  - In kid mode, an app the parent didn't allow that comes to the front is sent straight back to the LittleLock
 *    home screen (see [Enforcer]); keyboards and the system UI are never blocked, and nothing is blocked while the
 *    parent is signed in.
 *  - Counts app launches and sends the optional Discord notifications.
 */
class AccessibilityMonitorService : AccessibilityService() {

    private companion object {
        private const val TAG = "AccessibilityMonitor"
        // Parts of the system that are not "an app the child opened" (they never count as use)
        private val SYSTEM_PACKAGES = setOf(
            "android",
            "com.android.systemui",
            "com.android.launcher",
            "com.android.launcher3",
            "com.android.settings",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller",
            "com.google.android.gms",
            "com.google.android.play.games",
            "com.google.android.googlequicksearchbox",
            "com.google.android.apps.nexuslauncher",
            "com.google.android.apps.turbo",
            "com.google.android.setupwizard"
        )

        private fun isSystemPackage(packageName: String): Boolean = SYSTEM_PACKAGES.contains(packageName)
    }

    /** The app the child is using right now (null on the home screen, the time-up page, the notification shade...). */
    private var appInFront: String? = null
    private var imeCache: Set<String> = emptySet()
    private var imeCachedAt = 0L

    private var lastPackageName: String? = null
    private var lastForeground: String? = null
    private var cover: View? = null
    private val navBar by lazy { NavBar.Overlay(this) }
    /** A one-time message from the parent over the screen (see [Notice]). */
    private val notice by lazy { Notice.Overlay(this) }

    /** Shows the parent's waiting message now (called when it arrives from Discord). */
    fun showNotice() = handler.post { notice.showPending() }
    /** The little clock, notes and dimming before the tablet locks (see [LockWarning]). */
    private val lockWarning by lazy {
        LockWarning(this) { System.currentTimeMillis().let { now -> TimeLimit.nextLock(Preferences.timeSettings(this, now), now) } }
    }
    /** True while "Clear apps" is driving Recents: nothing is sent home meanwhile. */
    @Volatile private var clearing = false
    private var lastTick = 0L
    private var timeUpShown = false
    private var killedForLock = false
    private var polling = false
    private var lastPoll = 0L
    private var lastFilterFix = 0L
    private var remoteWorker = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val coverTimeout = Runnable { hideCover() }
    private val timeTick = object : Runnable {
        override fun run() {
            try {
                tickTime()
            } catch (e: Exception) {
                Log.w(TAG, "time tick: ${e.message}")
            }
            handler.postDelayed(this, 5000)
        }
    }
    private var lastBlocked: String? = null
    private var lastBlockedAt = 0L
    private var volumeWatch: android.database.ContentObserver? = null

    /** The volume lock holds in kid mode; a parent signed in on the tablet can turn it up. */
    private fun holdVolume(): Boolean = Preferences.isKidMode(this) && !ParentSession.isUnlocked()

    private val handler = Handler(Looper.getMainLooper())
    private var shield: View? = null
    private val shieldTick = object : Runnable {
        override fun run() {
            updateShield()
            updateNavBar()
            handler.postDelayed(this, 2000)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return

        // windows came or went: is the notification shade / quick settings one of them? (whatever the phone calls it)
        if (event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
            // (not while "Clear apps" is in Recents: on some tablets Recents looks like the shade, and closing it ended the clearing)
            if (!clearing && shieldWanted() && shadeWindowOpen()) closeShade()
            updateNavBar()                           // the taskbar may have grown or come back: cover all of it
            return
        }

        // Only care about window state changed events (app launches)
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return

        val packageName = event.packageName?.toString() ?: return
        val className = event.className?.toString()
        // LittleLock's own overlays (the Back / Home bar, the bedtime clock, a message, a toast) are not "LittleLock in front": they must
        // not make it forget the app the child is in - a pop-up that app opens (autofill while typing, a sign-in) would be sent home then
        if (packageName == this.packageName && !Enforcer.isOwnScreen(className, packageName)) return
        // the keyboard - whichever app it comes from - is never "an app", and never sent home (emoji, clipboard, suggestions...)
        if (packageName in keyboardPackages() || isKeyboardWindow(event)) return
        lastForeground = packageName
        if (clearing) noteClearEvent(packageName, className)

        // LittleLock itself is in front again: the cover that hid the other app can go
        if (packageName == this.packageName) {
            if (cover != null) handler.postDelayed({ hideCover() }, 450)
            updateNavBar()                                // the bar shows on LittleLock's own screens, whatever the system's bar does
            appInFront = null
            lastPackageName = null          // the next app opened from the home screen is a new opening, even the same one again
            return
        }

        // "Clear apps" is using Recents right now (behind the cover): leave it be
        if (clearing) return

        // Android's own "Save this network?" window that a visitor asked for (see Visitor): let it through, even at bedtime
        if (Visitor.allows(packageName, className, SystemClock.elapsedRealtime())) return

        // Time's up: nothing but the time-up page may be in front (the system's own windows and keyboards still work)
        if (timeLocked() && packageName != "com.android.systemui" && packageName != "android" && packageName !in keyboardPackages()) {
            showTimeUp()
            return
        }

        // the notification shade / quick settings opened anyway: close it again
        val said = (event.text?.joinToString(" ") ?: "") + " " + (event.contentDescription ?: "")
        if (ShadeGuard.isShade(packageName, className, said) && shieldWanted()) {
            closeShade()
            return
        }

        // only an app's own screen is "an app opened": a system window of another app - the taskbar redrawn when the tablet is turned,
        // the navigation bar, a floating overlay - is never sent home (it closed the game the child was in)
        if (!Enforcer.isAppWindow(windowType(event), className)) return

        if (notAllowed(packageName, className)) {
            sendHome(packageName, event)
            return
        }

        // the system's own windows and keyboards are never "the app being used"
        // (nor is a pop-up the game in front opened - a Play Store sheet, a sign-in: the game stays "the app being used")
        if (isSystemPackage(packageName) || packageName in keyboardPackages() ||
            (Enforcer.isCompanion(packageName) && packageName !in Profiles.allowedNow(this))) {
            Log.d(TAG, "Filtering system package: $packageName")
            return
        }

        // an app popping up its own dialogs or screens is still the same use of it
        appInFront = packageName
        if (packageName == lastPackageName) return

        Log.d(TAG, "New app launch detected: $packageName ($className)")
        lastPackageName = packageName

        // Record the opening (with the time it stays in front, see tickTime) in the usage log - it does not depend on Discord or the internet
        if (Preferences.isKidMode(this) && !ParentSession.isUnlocked()) Preferences.recordUsage(this, packageName, 0L, 1)

        // Send Discord notification if enabled
        if (Preferences.isAppLaunchNotifEnabled(this)) {
            val webhookUrl = Preferences.getWebhookUrl(this)
            if (!webhookUrl.isNullOrEmpty()) {
                val appName = event.text?.firstOrNull()?.toString() ?: packageName
                DiscordWebhookService.sendAppLaunchNotification(
                    this,
                    webhookUrl,
                    appName,
                    packageName
                )
            }
        }
    }

    private fun notAllowed(pkg: String, cls: String? = null): Boolean {
        val allowed = Profiles.allowedNow(this)
        // a permission question or Google sign-in that the game in front just opened is part of using that game
        val inAllowedApp = appInFront?.let { it in allowed } == true
        return Enforcer.shouldSendHome(pkg, packageName, allowed, keyboardPackages(), Preferences.isKidMode(this), ParentSession.isUnlocked(), inAllowedApp, cls)
    }

    /** The parent just blocked an app from afar: if the child is in it, it closes now rather than the next time it is opened. */
    private fun recheckFront() {
        val pkg = appInFront ?: return
        if (!notAllowed(pkg)) return
        showCover()
        startActivity(Intent(this, LauncherActivity::class.java).addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
    }

    /** Back to the LittleLock home screen, and (at most once a minute per app) tell the parent. */
    private fun sendHome(packageName: String, event: AccessibilityEvent) {
        Log.i(TAG, "Not allowed in kid mode: $packageName - back to the home screen")
        BlockLog.add(this, BlockLog.Entry(System.currentTimeMillis(), packageName, event.className?.toString().orEmpty(), appInFront.orEmpty()))
        showCover()                                     // hide the other app at once; spamming Home only meets the cover
        startActivity(Intent(this, LauncherActivity::class.java).addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        val now = SystemClock.elapsedRealtime()
        if (packageName == lastBlocked && now - lastBlockedAt < 60_000) return
        lastBlocked = packageName
        lastBlockedAt = now
        val webhookUrl = Preferences.getWebhookUrl(this)
        if (Preferences.isBlockedAppsNotifEnabled(this) && !webhookUrl.isNullOrEmpty()) {
            val appName = event.text?.firstOrNull()?.toString() ?: packageName
            DiscordWebhookService.sendBlockedAppNotification(this, webhookUrl, appName, packageName)
        }
    }

    /** Keyboards must keep working inside allowed apps. */
    /**
     * Every keyboard on the tablet: the enabled ones, the installed ones and the default one. Asked of Android at most once a minute -
     * but an empty answer (Android busy, an error) is never kept, or every keyboard pop-up would send the child home for a minute.
     */
    private fun keyboardPackages(): Set<String> {
        val now = SystemClock.elapsedRealtime()
        if (imeCachedAt != 0L && now - imeCachedAt < 60_000L) return imeCache
        val found = try {
            val imm = getSystemService(InputMethodManager::class.java)
            val default = android.provider.Settings.Secure.getString(contentResolver, android.provider.Settings.Secure.DEFAULT_INPUT_METHOD)
                ?.substringBefore('/')
            ((imm?.enabledInputMethodList ?: emptyList()) + (imm?.inputMethodList ?: emptyList())).map { it.packageName }.toSet() +
                listOfNotNull(default?.takeIf { it.isNotBlank() })
        } catch (e: Exception) {
            emptySet()
        }
        if (found.isNotEmpty()) {
            imeCache = found
            imeCachedAt = now
        }
        return imeCache
    }

    /** The kind of window this event came from (AccessibilityWindowInfo.TYPE_...), or null when Android doesn't list it. */
    private fun windowType(event: AccessibilityEvent): Int? = try {
        if (event.windowId == -1) null else windows.firstOrNull { it.id == event.windowId }?.type
    } catch (e: Exception) {
        null
    }

    /** Is the window this event came from a keyboard (Android says so), whatever app drew it? */
    private fun isKeyboardWindow(event: AccessibilityEvent): Boolean = try {
        event.windowId != -1 && windows.any { it.id == event.windowId && it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
    } catch (e: Exception) {
        false
    }

    override fun onInterrupt() {
        Log.d(TAG, "Accessibility service interrupted")
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        AppClearer.service = this
        A11yGuard.removeShortcuts(this)                 // a shortcut that could switch this service off: gone
        A11yGuard.schedule(this)
        Log.d(TAG, "Accessibility service connected")
        handler.removeCallbacks(shieldTick)
        handler.post(shieldTick)
        handler.removeCallbacks(timeTick)
        lastTick = 0L
        handler.post(timeTick)
        try {
            androidx.core.content.ContextCompat.registerReceiver(this, screenOff, android.content.IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_SCREEN_ON) },
                androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        } catch (e: Exception) {
            Log.w(TAG, "screen-off receiver: ${e.message}")
        }
        VolumeLock.unwatch(this, volumeWatch)
        volumeWatch = try {
            VolumeLock.watch(this, handler) { holdVolume() }
        } catch (e: Exception) {
            Log.w(TAG, "volume watch: ${e.message}")
            null
        }
        handler.postDelayed({ notice.showPending() }, 1500)        // still unseen after a restart: show it again
        returnHomeAfterUpdate()
    }

    /** The screen going off starts the idle count for the profiles - the tablet may sleep too deeply to tick while it is off. */
    private val screenOff = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: Intent?) {
            val svc = this@AccessibilityMonitorService
            if (intent?.action == Intent.ACTION_SCREEN_ON) {
                svc.notice.showPending()                       // a message sent while the screen was off is waiting
                // woken after the idle time ran out: the next child sees the picker / default profile at once
                if (Preferences.isKidMode(svc) && !ParentSession.isUnlocked() && Profiles.tickIdle(svc, false)) {
                    startActivity(Intent(svc, LauncherActivity::class.java).addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                }
                return
            }
            Profiles.markIdle(svc)
            if (Preferences.isKidMode(svc) && !ParentSession.isUnlocked() && Preferences.isStopMedia(svc)) MediaStop.stopPlaying(svc)
        }
    }

    /** A self-update restarts LittleLock; bring the child's home screen back instead of leaving a blank screen. */
    private fun returnHomeAfterUpdate() {
        val code = try {
            packageManager.getPackageInfo(packageName, 0).longVersionCode
        } catch (e: Exception) {
            return
        }
        val seen = Preferences.getPrefs(this).getLong("seen_version_code", 0L)
        if (seen == code) return
        Preferences.getPrefs(this).edit().putLong("seen_version_code", code).apply()
        if (seen != 0L && Preferences.isKidMode(this)) {
            startActivity(Intent(this, LauncherActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
        }
    }

    override fun onDestroy() {
        if (AppClearer.service === this) AppClearer.service = null
        handler.removeCallbacks(shieldTick)
        handler.removeCallbacks(timeTick)
        hideCover()
        removeShield()
        navBar.update(false)                         // the bar and its probe
        lockWarning.hideAll()
        notice.hide()
        try { unregisterReceiver(screenOff) } catch (_: IllegalArgumentException) {}
        VolumeLock.unwatch(this, volumeWatch)
        volumeWatch = null
        remoteWorker.shutdown()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ clear apps

    /** What happened while "Clear apps" ran: the windows that came to the front, for the report if it fails. */
    private val clearLog = mutableListOf<String>()
    /** Recents (some window other than LittleLock's) came to the front, and LittleLock has not come back since. */
    @Volatile private var recentsUp = false
    private var swipes = 0

    private fun noteClearEvent(pkg: String, cls: String?) {
        if (clearLog.size < 12) clearLog += "$pkg/${cls?.substringAfterLast('.') ?: "-"}"
        recentsUp = pkg != packageName
    }

    /**
     * Closes every app the child had running, except LittleLock (see [AppClearer]). As device owner it is instant. Otherwise Recents
     * is opened and its "Clear all" pressed (or each app card's own "close"); where Recents can't be read, each card is swiped up and
     * away as a finger would. If nothing works, the parent gets a description in Discord, so the tablet can be supported.
     */
    fun clearApps() {
        if (clearing) return
        val apps = Profiles.allowedEverywhere(this) - packageName - keyboardPackages()
        if (Kiosk.isOwner(this) && AppClearer.stopAsOwner(this, apps)) {
            Toast.makeText(this, R.string.clear_apps_done, Toast.LENGTH_SHORT).show()
            return
        }
        AppClearer.killBackground(this, apps)
        clearing = true
        clearLog.clear()
        recentsUp = false
        swipes = 0
        hideCover()
        handler.removeCallbacks(clearTimeout)
        handler.postDelayed(clearTimeout, 25_000L)
        val opened = performGlobalAction(GLOBAL_ACTION_RECENTS)
        clearLog += "recents opened: $opened"
        handler.postDelayed({ clearStep(0, closed = 0) }, 900)
    }

    private val clearTimeout = Runnable { if (clearing) clearDone(AppClearer.Outcome.NOT_FOUND) }

    /** The roots of the windows on screen (Recents is an app window on most tablets, a system one on some), not LittleLock's own. */
    private fun recentsRoots(): List<AccessibilityNodeInfo> =
        (try { windows.sortedBy { if (it.type == AccessibilityWindowInfo.TYPE_APPLICATION) 0 else 1 }.mapNotNull { it.root } } catch (e: Exception) { emptyList() } +
            listOfNotNull(rootInActiveWindow))
            .filter { it.packageName?.toString() != packageName }

    /** One look at Recents: press "Clear all" if it can be read, else close one app card; after a few looks, swipe the cards away. */
    private fun clearStep(attempt: Int, closed: Int) {
        if (!clearing) return
        val roots = recentsRoots()
        val button = roots.firstNotNullOfOrNull { AppClearer.findClearAll(it) }
        if (button != null) {
            clearLog += "clear all found"
            button.performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS)     // Launcher3 scrolls "Clear all" into view for this
            handler.postDelayed({
                if (!button.performAction(AccessibilityNodeInfo.ACTION_CLICK)) button.parent?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                handler.postDelayed({ clearDone(AppClearer.Outcome.CLEARED) }, 1500)    // let the "all gone" animation finish first
            }, 400)
            return
        }
        val close = roots.firstNotNullOfOrNull { AppClearer.findCloseAction(it) }
        if (close != null && closed < AppClearer.MAX_STEPS) {
            close.first.performAction(close.second)
            handler.postDelayed({ clearStep(attempt + 1, closed + 1) }, 450)
            return
        }
        if (closed > 0) {
            clearDone(AppClearer.Outcome.CLEARED)
            return
        }
        if (attempt < 3) {
            // "Clear all" may sit at the far end of the list: scroll once and look again
            roots.firstNotNullOfOrNull { AppClearer.findScrollable(it) }?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
            handler.postDelayed({ clearStep(attempt + 1, closed) }, 350)
            return
        }
        clearLog += "windows: " + windowsSummary()
        if (recentsUp) swipeCards() else clearDone(AppClearer.Outcome.NOT_FOUND)
    }

    /**
     * Recents is up but can't be read (some tablets hide it from accessibility): swipe up across the middle of the screen, where the
     * app cards are, as a finger would - each swipe throws one card away and the next slides into its place. Stops when Recents closes
     * (Android leaves it once it is empty) or after [AppClearer.SWIPE_POSITIONS] rounds.
     */
    private fun swipeCards() {
        if (!clearing) return
        if (!recentsUp || swipes >= AppClearer.SWIPE_POSITIONS.size * 3) {
            clearDone(if (swipes > 0) AppClearer.Outcome.SWIPED else AppClearer.Outcome.NOT_FOUND)
            return
        }
        val dm = resources.displayMetrics
        val x = dm.widthPixels * AppClearer.SWIPE_POSITIONS[swipes % AppClearer.SWIPE_POSITIONS.size]
        val path = android.graphics.Path().apply {
            moveTo(x, dm.heightPixels * 0.55f)
            lineTo(x, dm.heightPixels * 0.05f)
        }
        val gesture = android.accessibilityservice.GestureDescription.Builder()
            .addStroke(android.accessibilityservice.GestureDescription.StrokeDescription(path, 0, 180)).build()
        swipes++
        val sent = dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(g: android.accessibilityservice.GestureDescription?) { handler.postDelayed({ swipeCards() }, 500) }
            override fun onCancelled(g: android.accessibilityservice.GestureDescription?) { handler.postDelayed({ swipeCards() }, 500) }
        }, handler)
        if (!sent) {
            clearLog += "swipes not allowed"
            clearDone(AppClearer.Outcome.NOT_FOUND)
        }
    }

    /** The windows Android lists, in short: type, app, and whether their content could be read. */
    private fun windowsSummary(): String = try {
        windows.joinToString("; ") { w ->
            val r = Rect().also { w.getBoundsInScreen(it) }
            "${w.type}:${w.root?.packageName ?: "unreadable"} ${r.width()}x${r.height()}"
        }
    } catch (e: Exception) {
        "?"
    }

    private fun clearDone(outcome: AppClearer.Outcome, seen: List<AccessibilityNodeInfo> = emptyList()) {
        handler.removeCallbacks(clearTimeout)
        if (outcome == AppClearer.Outcome.NOT_FOUND) {
            val url = Preferences.getWebhookUrl(this)
            if (!url.isNullOrEmpty()) {
                val report = clearLog.joinToString("\n") + "\n" + AppClearer.describe(seen.ifEmpty { recentsRoots() })
                Thread { DiscordWebhookService.sendNote(url, Preferences.titled(this, "🧹 Clear apps"),
                    "I couldn't find a way to clear Recents on this tablet. What happened (for fixing it):\n${report.take(1900)}") }.start()
            }
        }
        if (lastForeground != packageName) {
            startActivity(Intent(this, LauncherActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
        handler.postDelayed({
            clearing = false
            Toast.makeText(this, if (outcome == AppClearer.Outcome.NOT_FOUND) R.string.clear_apps_not_found else R.string.clear_apps_done,
                Toast.LENGTH_SHORT).show()
        }, 600)
    }

    // ------------------------------------------------------------------ screen time

    private fun timeLocked(): Boolean = Preferences.isKidMode(this) && !ParentSession.isUnlocked() && Preferences.isTimeLocked(this)

    private fun isScreenOn(): Boolean = getSystemService(PowerManager::class.java)?.isInteractive != false

    /** Every few seconds: count screen time, lock when time is up (and close the apps), and look for a command from the parent. */
    private fun tickTime() {
        val now = System.currentTimeMillis()
        val kid = Preferences.isKidMode(this)
        val parent = ParentSession.isUnlocked()
        // each part on its own: one that fails (and is reported, see ErrorLog) must never stop the lock or the Discord remote
        step("used time") {
            if (lastTick != 0L && kid && !parent && isScreenOn()) {
                val delta = (now - lastTick).coerceIn(0L, 15_000L)
                Preferences.addUsedMs(this, delta, now)
                appInFront?.let { Preferences.recordUsage(this, it, delta, 0, now) }     // how long each app is in front
            }
        }
        lastTick = now
        step("lock") {
            if (kid && !parent && Preferences.isTimeLocked(this, now)) {
                // what is really on the screen, not only what the last window event said: an app still in front (a video playing
                // on, say) is paused and covered again, every tick, until the good-night page is what shows
                val front = frontPackage()
                val appShowing = front != null && front != packageName && front != "com.android.systemui" && front != "android" &&
                    front !in keyboardPackages() && !clearing && !Visitor.allows(front, null, SystemClock.elapsedRealtime())   // (visitor Wi-Fi's own window may show)
                if (!timeUpShown || appShowing || (lastForeground != null && lastForeground != packageName)) {
                    if (appShowing) MediaStop.stopPlaying(this)
                    showTimeUp()
                } else if (!killedForLock) scheduleClose()
            } else {
                // the lock ended by the clock (bedtime over, extension used, unlocked from afar): don't leave the time-up page sitting there
                // the lock is really over (not just a parent signed in): sum up the wrong PINs typed during it, and turn the pad back on
                if (timeUpShown && !Preferences.isTimeLocked(this, now)) PinAlert.lockEnded(this)
                if (timeUpShown && kid && isScreenOn()) {
                    startActivity(Intent(this, LauncherActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                }
                timeUpShown = false
                killedForLock = false
            }
        }
        step("warning") { lockWarning.update(kid && !parent && isScreenOn() && Preferences.isLockWarning(this)) }
        step("volume") { if (kid && !parent) VolumeLock.enforce(this, Preferences.getVolumeMax(this)) }     // the backstop to the volume watch
        step("sleep") { sleepWhenIdle(now, kid && !parent) }
        step("profiles") {
            if (kid && !parent && Profiles.tickIdle(this, isScreenOn() && appInFront != null, now)) {
                // nothing was happening for the parent's idle time: the tablet goes back to the default profile (or the picker)
                startActivity(Intent(this, LauncherActivity::class.java).addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            }
        }
        step("usage update") { if (kid) sendUsageUpdate(now) }
        step("summary") { DailySummaryScheduler.maintain(this, now) }
        step("discord") { pollRemote(now) }
        step("web filter") {
            if (now - lastFilterFix > 60_000L && WebFilter.isOn(this) && !WebFilter.isActive(this)) {
                lastFilterFix = now
                remoteWorker.execute { WebFilter.enforce(applicationContext) }
            }
        }
    }

    /** Runs one part of the tick; if it fails, the rest still runs and the parent hears about it (see [ErrorLog]). */
    private inline fun step(name: String, block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            Log.w(TAG, "tick $name: ${e.message}")
            ErrorLog.add(this, "$name: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    /** The app whose window is active on screen right now (null when it can't be told). */
    private fun frontPackage(): String? = try {
        windows.firstOrNull { it.isActive && it.type == AccessibilityWindowInfo.TYPE_APPLICATION }?.root?.packageName?.toString()
            ?: rootInActiveWindow?.packageName?.toString()
    } catch (e: Exception) {
        null
    }

    private var sleptAt = 0L

    /** Every few hours (the parent chooses) a short usage note goes to the Discord channel - only when the tablet was used since the last one. */
    private fun sendUsageUpdate(now: Long) {
        val hours = Preferences.getUsageEvery(this)
        val url = Preferences.getWebhookUrl(this)
        if (hours <= 0 || url.isNullOrEmpty()) return
        val last = Preferences.getUsageLast(this)
        if (last == 0L) {                                      // first time: start counting from now
            Preferences.setUsageSent(this, now, Preferences.timeSettings(this, now).usedMs)
            return
        }
        if (now - last < hours * 3_600_000L) return
        val s = Preferences.timeSettings(this, now)
        if (s.usedMs == Preferences.getUsageLastUsed(this)) {  // nothing happened since the last note
            Preferences.setUsageSent(this, now, s.usedMs)
            return
        }
        Preferences.setUsageSent(this, now, s.usedMs)
        val left = if (s.limitOn) " ${TimeLimit.durationText((s.limitMinutes * 60_000L - s.usedMs).coerceAtLeast(0))} left." else ""
        val apps = Preferences.usageToday(this, now)
        val text = "Used today: ${TimeLimit.durationText(s.usedMs)}.$left Apps opened today: ${Preferences.getDailyLaunchCount(this)}." +
            if (apps.isEmpty()) "" else "\n$apps"
        Thread { DiscordWebhookService.sendNote(url, Preferences.titled(this, "📊 Usage update"), text) }.start()
    }

    /** Nobody touching LittleLock for the chosen minutes: put the screen to sleep (once - it is woken by a touch or the power button). */
    private fun sleepWhenIdle(now: Long, kidMode: Boolean) {
        val on = isScreenOn()
        if (!on) {
            Idle.touch(now)                                    // a wake-up starts a fresh count
            return
        }
        if (!kidMode || now - sleptAt < 30_000L) return
        val inFront = lastForeground == null || lastForeground == packageName
        if (Idle.shouldSleep(Preferences.getIdleMinutes(this), Idle.lastTouch, now, inFront, on)) {
            sleptAt = now
            performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
        }
    }

    /** The time-up page over everything (behind a plain cover so no app flashes through), then the apps are closed. */
    private fun showTimeUp() {
        if (!timeUpShown) {
            timeUpShown = true
            MediaStop.stopPlaying(this)                    // whatever was playing stops with the lock (and before the faded volume is put back)
            val url = Preferences.getWebhookUrl(this)
            if (Preferences.isBlockedAppsNotifEnabled(this) && !url.isNullOrEmpty()) {
                val state = TimeLimit.state(Preferences.timeSettings(this), System.currentTimeMillis())
                DiscordWebhookService.sendNote(url, Preferences.titled(this, "⏰ Time's up"), when (state.why) {
                    TimeLimit.Why.FORCED -> "The tablet was locked."
                    TimeLimit.Why.BEDTIME -> "Bedtime lockdown started."
                    else -> "Today's screen time is used up."
                })
            }
        }
        showCover()
        startActivity(Intent(this, TimeUpActivity::class.java).addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        scheduleClose()
    }

    /** A moment later (the apps are in the background by then) close what the child was using. */
    private fun scheduleClose() {
        if (killedForLock) return
        killedForLock = true
        handler.postDelayed({
            val am = getSystemService(ActivityManager::class.java)
            Profiles.allowedEverywhere(this).forEach { pkg ->
                try {
                    am?.killBackgroundProcesses(pkg)
                } catch (e: Exception) {
                    Log.w(TAG, "couldn't close $pkg: ${e.message}")
                }
            }
        }, 1500)
    }

    /** Looks in the parent's Discord channel for commands (if the remote is on), at most every 30 seconds. */
    private fun pollRemote(now: Long) {
        if (polling && now - lastPoll > 90_000L) {
            // a check that never came back (a network that hung): start the Discord remote over rather than wait forever
            polling = false
            remoteWorker.shutdownNow()
            remoteWorker = java.util.concurrent.Executors.newSingleThreadExecutor()
            ErrorLog.add(this, "discord: a check was stuck for 90 seconds - started over")
        }
        if (!Preferences.isRemoteOn(this) || polling || now - lastPoll < 30_000L) return
        val token = Preferences.getDiscordToken(this)
        val channel = Preferences.getDiscordChannel(this)
        val users = DiscordRemote.users(Preferences.getDiscordUsers(this))
        if (token.isBlank() || channel.isBlank()) return
        polling = true
        lastPoll = now
        val app = applicationContext
        remoteWorker.execute {
            try {
                val last = Preferences.getDiscordLast(app)
                val msgs = DiscordWebhookService.fetchMessages(token, channel, last.ifEmpty { null })
                if (msgs != null) {
                    if (last.isEmpty()) {
                        // the first look: remember where the channel stands and run nothing that is already there
                        Preferences.setDiscordLast(app, if (msgs.isEmpty()) "1" else DiscordRemote.newest(msgs))
                    } else {
                        val o = DiscordRemote.handle(msgs, users, last, Preferences.timeSettings(app), System.currentTimeMillis(), launches = Preferences.getDailyLaunchCount(app), apps = Preferences.usageToday(app, bold = false),
                            volumeNow = VolumeLock.currentPercent(app), tablet = Preferences.getTabletName(app), tools = TabletRemote(app))
                        if (o.replies.isNotEmpty()) handler.post { recheckFront() }
                        val before = Preferences.timeSettings(app)
                        Preferences.saveTimeSettings(app, o.settings)
                        if (o.settings.volumeMax != before.volumeMax && Preferences.isKidMode(app) && !ParentSession.isUnlocked()) VolumeLock.enforce(app, o.settings.volumeMax)
                        if (o.settings.summaryMin != before.summaryMin) DailySummaryScheduler.scheduleDailySummary(app)
                        if (RemoteCommands.Action.SEND_SUMMARY_NOW in o.actions) DailySummaryScheduler.sendToday(app)
                        Preferences.setDiscordLast(app, o.lastId)
                        // with limits per child the commands changed one child's time: say whose
                        val who = if (Profiles.limitsPerChild(app)) Profiles.timeTarget(app).name else ""
                        o.replies.forEach { DiscordWebhookService.postBotMessage(token, channel, if (who.isEmpty()) it else "($who) $it") }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "remote: ${e.message}")
            } finally {
                polling = false
            }
        }
    }

    // ------------------------------------------------------------------ the cover

    /**
     * A plain, quiet full-screen cover (no words or colours to put anyone off), drawn at once when another app (or the phone's own home screen) comes up in kid mode,
     * so nothing underneath can be tapped while LittleLock is brought back. It takes every touch; it goes away when LittleLock is in
     * front again (or after a few seconds at most).
     */
    private fun showCover() {
        handler.removeCallbacks(coverTimeout)
        handler.postDelayed(coverTimeout, 2500)
        if (cover != null) return
        try {
            val wm = getSystemService(WindowManager::class.java) ?: return
            val v = FrameLayout(this).apply {
                setBackgroundColor(0xFF1E1E24.toInt())
                setOnTouchListener { _, _ -> true }
            }
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.OPAQUE
            )
            wm.addView(v, params)
            cover = v
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't put up the cover: ${e.message}")
        }
    }

    private fun hideCover() {
        handler.removeCallbacks(coverTimeout)
        val v = cover ?: return
        cover = null
        try {
            getSystemService(WindowManager::class.java)?.removeView(v)
        } catch (e: Exception) {
            // already gone
        }
    }

    private fun shieldWanted(): Boolean = ShadeGuard.shieldWanted(
        Preferences.isKidMode(this), ParentSession.isUnlocked(), Preferences.isBlockShade(this))

    /** Any system-UI window covering a good part of the screen is the shade (or quick settings) pulled down. */
    private fun shadeWindowOpen(): Boolean = try {
        val h = resources.displayMetrics.heightPixels
        val screenW = resources.displayMetrics.widthPixels
        windows.any { w ->
            val r = Rect()
            w.getBoundsInScreen(r)
            ShadeGuard.isShadeWindow(w.root?.packageName?.toString(), r.height(), h, w.type == AccessibilityWindowInfo.TYPE_SYSTEM,
                r.width(), screenW, w.title?.toString())
        }
    } catch (e: Exception) {
        false
    }

    private fun closeShade() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
        } else {
            performGlobalAction(GLOBAL_ACTION_BACK)
        }
    }

    /** LittleLock's own Back / Home bar over the system's bottom strip and taskbar, while kid mode is on and the parent is out. */
    fun updateNavBar() {
        val ownScreen = appInFront == null              // no app of the child in front: LittleLock's own screens (home, bedtime...)
        navBar.update(NavBar.wanted(Preferences.isOwnNavBar(this), Preferences.isKidMode(this), ParentSession.isUnlocked()), ownScreen)
    }

    /** Puts the shield over the status bar while it is wanted, and takes it away when it isn't. */
    private fun updateShield() {
        if (shieldWanted()) addShield() else removeShield()
    }

    /**
     * A transparent strip over the status bar that takes the touch, so pulling the shade down does nothing. It is an
     * accessibility overlay, which this service may draw without any extra permission.
     */
    private fun addShield() {
        if (shield != null) return
        try {
            val wm = getSystemService(WindowManager::class.java) ?: return
            val barId = resources.getIdentifier("status_bar_height", "dimen", "android")
            val bar = if (barId > 0) resources.getDimensionPixelSize(barId) else (28 * resources.displayMetrics.density).toInt()
            val view = View(this).apply { setOnTouchListener { _, _ -> true } }
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                ShadeGuard.shieldHeightPx(bar),
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            ).apply { gravity = Gravity.TOP }
            wm.addView(view, params)
            shield = view
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't put up the status-bar shield: ${e.message}")
        }
    }

    private fun removeShield() {
        val view = shield ?: return
        shield = null
        try {
            getSystemService(WindowManager::class.java)?.removeView(view)
        } catch (e: Exception) {
            // already gone
        }
    }
}
