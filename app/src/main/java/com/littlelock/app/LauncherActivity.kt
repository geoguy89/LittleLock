package com.littlelock.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.os.BatteryManager
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.littlelock.app.databinding.ActivityLauncherBinding

/**
 * The child's home screen: a grid of the apps the parent allowed, nothing else - with the child's name and picture and the
 * parent's choice of tile size, colours and wallpaper for that child.
 * When several children share the tablet ([Profiles]) it can instead show "who is using the tablet?", and a child's own
 * profile has an Exit button and no way into parent settings.
 * The lock button at the top opens parent settings behind the parent PIN (first run: the parent sets the PIN).
 */
class LauncherActivity : AppCompatActivity() {

    private lateinit var binding: ActivityLauncherBinding
    private var visibleApps: List<AppInfo> = emptyList()
    private var themedAccent = ""

    /** Switch build: the battery level in the top bar (hidden when the battery doesn't report one) */
    private val battery = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = showBattery(intent)
    }

    private val childPin = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        refresh()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        Accent.apply(this)
        themedAccent = Accent.current(this).key
        super.onCreate(savedInstanceState)
        binding = ActivityLauncherBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.applySystemBarInsets()

        binding.btnSettings.setOnClickListener { openParentArea() }
        // held 3 seconds: a visiting adult adds Wi-Fi; hidden by the parent, held 10 seconds: the parent's PIN pad
        Visitor.attachHolds(binding.btnSettings, this) { openParentArea() }
        binding.btnClearApps.setOnClickListener {
            val svc = AppClearer.service
            if (svc == null) Toast.makeText(this, R.string.clear_apps_no_service, Toast.LENGTH_LONG).show() else svc.clearApps()
        }
        binding.btnExit.setOnClickListener {
            if (Profiles.shouldRevert(this)) Profiles.leave(this) else Profiles.showPicker(this)
            refresh()
        }

        // this is the home screen: Back has nowhere to go
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {}
        })

        if (savedInstanceState == null) {
            DailySummaryScheduler.scheduleDailySummary(this)
            if (!Preferences.isPinSet(this)) openParentArea()
        }
    }

    override fun onUserInteraction() {
        Idle.touch()
    }

    override fun onResume() {
        super.onResume()
        Idle.touch()
        // coming back to the home screen ends the parent's unlocked window: the lock is back without a manual relock
        ParentSession.lock()
        if (Preferences.isKidMode(this) && !ParentSession.isUnlocked() && Preferences.isTimeLocked(this)) {
            // time is up: Home leads to the time-up page, not to the apps
            startActivity(Intent(this, TimeUpActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            return
        }
        // the tablet sat idle for the parent's time while this was away: back to the default profile (or the picker)
        if (Preferences.isKidMode(this)) Profiles.tickIdle(this, busy = false)
        refresh()
        syncKiosk()
        closeApps()
        // the accessibility service switched off (a shortcut pressed, a force stop...): switch it back on, if Android lets LittleLock
        A11yGuard.check(applicationContext, "on the home screen")
        A11yGuard.schedule(applicationContext)
        // kid mode with no accessibility service running: nothing is watched - tell the parent
        if (Preferences.isKidMode(this) && AppClearer.service == null) window.decorView.postDelayed({
            if (AppClearer.service == null) ErrorLog.serviceMissing(applicationContext)
        }, 15_000)
        hideSystemBar()
        AppClearer.service?.updateNavBar()             // LittleLock's own Back / Home bar back at once (not on the next tick)
        registerReceiver(battery, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.let { showBattery(it) }
        if (binding.consoleArea.visibility == View.VISIBLE) binding.consoleRow.focusSelected()
    }

    override fun onPause() {
        try {
            unregisterReceiver(battery)
        } catch (e: IllegalArgumentException) {
            // not registered (onResume went to the time-up page first)
        }
        super.onPause()
    }

    private fun showBattery(intent: Intent) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val present = intent.getBooleanExtra(BatteryManager.EXTRA_PRESENT, true)
        if (level < 0 || scale <= 0 || !present) {
            binding.tvBattery.visibility = View.GONE
            return
        }
        val pct = level * 100 / scale
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        binding.tvBattery.text = getString(if (charging) R.string.console_battery_charging else R.string.console_battery, pct)
        binding.tvBattery.visibility = View.VISIBLE
    }

    /** Switch build: A (or B, Enter, the D-pad centre) starts the selected game; the stick and D-pad move along the row. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (binding.consoleArea.visibility == View.VISIBLE && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER ->
                    if (binding.consoleRow.launchSelected { launch(it) }) return true
                KeyEvent.KEYCODE_BUTTON_L1 -> if (binding.consoleRow.move(-1)) return true
                KeyEvent.KEYCODE_BUTTON_R1 -> if (binding.consoleRow.move(1)) return true
            }
        }
        if (binding.consoleArea.visibility == View.VISIBLE && event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> if (binding.consoleRow.move(-1)) return true
                KeyEvent.KEYCODE_DPAD_RIGHT -> if (binding.consoleRow.move(1)) return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    /**
     * Back on the home screen in kid mode: the apps the child was in are closed, so nothing waits in the background (or in Recents)
     * and the memory is free. Shortly after, once the app has really gone to the background; LittleLock and the keyboards stay.
     */
    private fun closeApps() {
        if (!Preferences.isKidMode(this) || ParentSession.isUnlocked() || !Preferences.isCloseOnHome(this)) return
        val app = applicationContext
        MediaStop.stopPlaying(app)                     // a player's background service would keep it going otherwise
        window.decorView.postDelayed({
            Thread {
                val am = app.getSystemService(android.app.ActivityManager::class.java) ?: return@Thread
                Profiles.allowedEverywhere(app).filter { it != app.packageName }.forEach { pkg ->
                    try {
                        am.killBackgroundProcesses(pkg)
                    } catch (e: Exception) {
                        // not running, or not ours to close
                    }
                }
            }.start()
        }, 600)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBar()
    }

    private fun hideSystemBar() = NavBar.hideSystemBarIn(this)

    /** With the device-owner lockdown set up: on while kid mode is on and the parent is out, lifted otherwise. */
    private fun syncKiosk() {
        if (!Kiosk.isOwner(this)) return
        if (Kiosk.wanted(Preferences.isKioskOn(this), true, Preferences.isKidMode(this), ParentSession.isUnlocked())) {
            Kiosk.engage(this)
        } else {
            Kiosk.disengage(this)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        refresh()
    }

    /** Shows whatever the tablet is meant to show now: a child's apps, or the choice of who is using it. */
    fun refresh() {
        binding.btnSettings.alpha = if (Preferences.parentButtonHidden(this)) 0f else 1f      // hidden: no sign of a way in
        binding.btnClearApps.visibility = if (Preferences.isClearAppsButton(this)) View.VISIBLE else View.GONE
        if (Profiles.look(this).accent != themedAccent) {
            recreate()                                   // each child has their own colour, which the theme has to be built with
            return
        }
        when (val screen = Profiles.screen(this)) {
            is Profiles.Screen.Picker -> showPicker()
            is Profiles.Screen.Home -> showHome(screen.profile)
        }
    }

    /** The apps the child may see: their allowed list in kid mode, every app when kid mode is off. */
    private fun showHome(profile: Profile) {
        binding.pickerRoot.visibility = View.GONE
        // Switch build: in kid mode the games are one console-style row; with kid mode off the parent gets the full grid
        val console = Preferences.isKidMode(this)
        binding.scrollApps.visibility = if (console) View.GONE else View.VISIBLE
        val all = AppFilter.launchableApps(packageManager)
        var segments: List<Int>? = null
        if (Preferences.isKidMode(this)) {
            val rows = Profiles.arrange(AppFilter.visibleApps(all, profile.allowed, packageName), profile.order)
            visibleApps = rows.flatten()
            if (Profiles.ROW_BREAK in profile.order && rows.size > 1) segments = rows.map { it.size }
        } else {
            visibleApps = AppFilter.choosableApps(all, packageName)
        }
        val lightText = applyLook(profile)
        binding.gridApps.tile = Look.tile(profile.tileSize)
        binding.gridApps.mode = profile.layoutMode
        binding.gridApps.align = profile.align
        binding.gridApps.gapDp = Layouts.gapDp(profile.gap)
        binding.gridApps.segments = segments
        binding.gridApps.setApps(visibleApps, lightText) { launch(it) }
        binding.consoleArea.visibility = if (console && visibleApps.isNotEmpty()) View.VISIBLE else View.GONE
        binding.consoleRow.onSelected = { binding.tvSelectedName.text = it?.label ?: "" }
        binding.consoleRow.setApps(if (console) visibleApps else emptyList()) { launch(it) }
        binding.tvEmpty.visibility = if (visibleApps.isEmpty()) View.VISIBLE else View.GONE
        binding.tvEmpty.setText(
            if (Preferences.isPinSet(this)) R.string.launcher_empty else R.string.launcher_setup
        )
        binding.tvEmpty.setTextColor(
            if (lightText) getColor(R.color.white) else getColor(R.color.littlelock_text_secondary)
        )
        binding.tvKidModeOff.visibility = if (Preferences.isKidMode(this)) View.GONE else View.VISIBLE

        // who this is: their picture beside their name; in someone else's profile there is Exit and no way into parent settings
        Avatars.show(binding.ivAvatar, profile)
        val shared = Profiles.isShared(this)
        val inChildProfile = shared && profile.id != Profiles.defaultId(this)
        binding.btnSettings.visibility = if (inChildProfile) View.GONE else View.VISIBLE
        binding.btnExit.visibility = if (shared) View.VISIBLE else View.GONE
        binding.btnExit.setText(if (Profiles.shouldRevert(this)) R.string.profile_exit else R.string.profile_switch)
    }

    /** "Who is using the tablet?": a picture and name for each child; a child with a PIN types it first. */
    private fun showPicker() {
        val profiles = Profiles.all(this)
        val look = Profiles.look(this)
        val lightText = applyLook(look, title = getString(R.string.launcher_title))
        binding.scrollApps.visibility = View.GONE
        binding.consoleArea.visibility = View.GONE
        binding.tvEmpty.visibility = View.GONE
        binding.tvKidModeOff.visibility = View.GONE
        binding.pickerRoot.visibility = View.VISIBLE
        binding.ivAvatar.visibility = View.GONE
        binding.btnExit.visibility = View.GONE
        binding.btnSettings.visibility = View.VISIBLE
        binding.tvPickerTitle.setTextColor(if (lightText) getColor(R.color.white) else getColor(R.color.littlelock_text_primary))
        binding.gridProfiles.setProfiles(profiles, lightText) { pick(it) }
    }

    private fun pick(p: Profile) {
        if (p.hasPin) {
            childPin.launch(Intent(this, PinLockActivity::class.java)
                .putExtra(PinLockActivity.EXTRA_MODE, PinLockActivity.MODE_ENTER)
                .putExtra(PinLockActivity.EXTRA_NEXT, PinLockActivity.NEXT_RESULT)
                .putExtra(PinLockActivity.EXTRA_PROFILE, p.id))
        } else {
            Profiles.signIn(this, p.id)
            refresh()
        }
    }

    /**
     * The child's name in the title and their wallpaper behind the grid.
     * Returns true when the app names should be drawn in white (a dark colour or a picture behind them).
     */
    private fun applyLook(profile: Profile, title: String? = null): Boolean {
        binding.tvAppName.text = title ?: Look.greeting(profile.name, getString(R.string.launcher_title))
        val wallpaper = profile.wallpaper
        val color = Look.colorOf(wallpaper)
        val dark: Boolean
        if (color != null) {
            binding.root.background = ColorDrawable(color)
            dark = Look.isDark(color)
        } else {
            val dm = resources.displayMetrics
            val bmp = Wallpapers.forValue(this, wallpaper, dm.widthPixels, dm.heightPixels, profile.id)
            if (bmp != null) {
                binding.root.background = BitmapDrawable(resources, bmp).apply { gravity = Gravity.FILL }
                dark = Wallpapers.isDark(bmp)
            } else {
                binding.root.setBackgroundColor(getColor(R.color.console_background))
                dark = false
            }
        }
        // Switch build: the top bar and footer follow the background (dark text on light, light text on dark)
        val text = getColor(if (dark) R.color.console_text_light else R.color.console_text)
        listOf(binding.tvAppName, binding.tvClock, binding.tvBattery, binding.tvHint).forEach { it.setTextColor(text) }
        binding.btnSettings.imageTintList = ColorStateList.valueOf(text)
        listOf(binding.btnExit, binding.btnClearApps).forEach {
            it.setTextColor(text)
            it.strokeColor = ColorStateList.valueOf(text)
        }
        binding.footerRule.setBackgroundColor((text and 0x00FFFFFF) or 0x33000000)
        return dark
    }

    private fun launch(app: AppInfo) {
        val intent = packageManager.getLaunchIntentForPackage(app.packageName)
        if (intent == null) {
            Toast.makeText(this, getString(R.string.launcher_cant_open, app.label), Toast.LENGTH_SHORT).show()
            return
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        // opened from here, the app never shows in Recents (and Home closes it - see closeApps)
        if (Preferences.isKidMode(this) && Preferences.isCloseOnHome(this)) intent.addFlags(Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
        startActivity(intent)
    }

    private fun openParentArea() {
        val intent = Intent(this, PinLockActivity::class.java)
            .putExtra(PinLockActivity.EXTRA_MODE, if (Preferences.isPinSet(this)) PinLockActivity.MODE_ENTER else PinLockActivity.MODE_SET)
            .putExtra(PinLockActivity.EXTRA_NEXT, PinLockActivity.NEXT_SETTINGS)
        startActivity(intent)
    }
}
