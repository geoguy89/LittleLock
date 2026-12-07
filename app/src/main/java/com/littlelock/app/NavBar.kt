package com.littlelock.app

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.os.Build
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.ImageButton
import android.widget.LinearLayout

/**
 * LittleLock's own navigation bar. Tablets like the onn ones show a taskbar along the bottom with recent and favourite apps - a
 * way out of LittleLock. In kid mode this bar sits on top of the whole bottom strip (the system's buttons and the taskbar), so
 * none of it can be touched, and gives the child just **Back** and **Home** (no Recents). It is an accessibility overlay, which
 * draws above the system's own bars and needs no extra permission. The parent signing in takes it away.
 *
 * Works fully with 3-button navigation; with gesture navigation the system still sees swipes from the bottom edge.
 */
object NavBar {

    /**
     * How tall LittleLock's bar is on screen right now (0 = not up). LittleLock's own screens pad their bottom by it (see
     * [applySystemBarInsets]), so nothing of theirs - the bedtime page's lock button, say - ends up under the bar.
     */
    @Volatile var coverPx = 0
        private set
    private val coverListeners = java.util.concurrent.CopyOnWriteArraySet<() -> Unit>()

    fun onCoverChange(listener: () -> Unit) { coverListeners += listener }
    fun removeCoverListener(listener: () -> Unit) { coverListeners -= listener }

    private fun setCover(px: Int) {
        if (px == coverPx) return
        coverPx = px
        coverListeners.forEach { it() }
    }

    /** A window's place on the screen, in pixels. */
    data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width get() = right - left
        val height get() = bottom - top
    }

    /**
     * How tall the bar must be to cover the system's bottom strip: from the top of the highest system window in the bottom quarter of
     * the screen down to the edge - that takes in the docked taskbar, and Android 14's floating one, which hovers above the edge and
     * spans only the middle - or the bottom inset the system reports, or the usual navigation bar height, whichever is largest; never
     * more than a quarter of the screen.
     */
    fun coverHeight(systemWindows: List<Box>, screenW: Int, screenH: Int, insetBottom: Int, navBarPx: Int, minPx: Int): Int {
        val maxH = screenH / 4
        val low = systemWindows.filter { it.top >= screenH - maxH && it.bottom > it.top && it.width >= screenW / 8 }
        val fromWindows = low.minOfOrNull { it.top }?.let { screenH - it } ?: 0
        return maxOf(fromWindows, insetBottom, navBarPx, minPx).coerceAtMost(maxH)
    }

    /**
     * The bar never shrinks while the screen keeps its size: a taskbar fully under the bar drops out of the list of windows Android
     * reports, and shrinking then would bring it back into view (and the bar would flicker). A new screen size (turning, folding)
     * starts over.
     */
    fun keepTallest(tallest: Int, measured: Int, sameScreen: Boolean): Int = if (sameScreen) maxOf(tallest, measured) else measured

    fun wanted(option: Boolean, kidMode: Boolean, parentUnlocked: Boolean): Boolean = option && kidMode && !parentUnlocked

    /**
     * With "Hide the taskbar" on, in kid mode: LittleLock's own screens (home, bedtime) ask Android to hide its navigation bar and
     * taskbar (a swipe from the bottom edge shows them for a moment). They need neither Back nor Home, and this holds even when the
     * overlay bar is not up - say Android closed LittleLock for a moment to free memory for a big game.
     */
    fun hideSystemBarIn(activity: android.app.Activity) {
        val c = androidx.core.view.WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        if (wanted(Preferences.isOwnNavBar(activity), Preferences.isKidMode(activity), ParentSession.isUnlocked())) {
            c.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            c.hide(androidx.core.view.WindowInsetsCompat.Type.navigationBars())
        } else {
            c.show(androidx.core.view.WindowInsetsCompat.Type.navigationBars())
        }
    }

    /**
     * Shown only while Android's own bar is: a full-screen game hides it (and so draws its buttons right down to the edge), and
     * then there is nothing to cover - a swipe from the bottom edge brings the system's bar back, and this one with it. On LittleLock's
     * own screens ([ownScreen]) it always shows: they hide the system's bar themselves, and the brightness slider lives on this one.
     */
    fun showBar(wanted: Boolean, systemBarShown: Boolean, ownScreen: Boolean = false): Boolean = wanted && (systemBarShown || ownScreen)

    /** The bar on screen for one accessibility service. */
    class Overlay(private val service: AccessibilityService) {

        private var view: View? = null
        private var height = 0
        private var tallest = 0
        private var screenKey = ""
        private var probe: View? = null
        private var lastWanted = false
        private var lastOwnScreen = true
        private var withSlider = false
        /** Is Android's own navigation bar / taskbar on screen? (Reported to [probe]; true until it says otherwise.) */
        private var systemBarShown = true

        /** Called every couple of seconds and when windows change: shows, resizes or removes the bar. */
        fun update(wanted: Boolean, ownScreen: Boolean = lastOwnScreen) {
            lastWanted = wanted
            lastOwnScreen = ownScreen
            if (!wanted) {
                remove()
                removeProbe()
                return
            }
            addProbe()
            if (!showBar(wanted, systemBarShown, ownScreen)) {
                remove()
                return
            }
            // on LittleLock's own screens with Android's bar hidden there is no taskbar to cover: the slim bar, leaving the screen its room
            val h = if (ownScreen && !systemBarShown) slimHeight() else measure()
            val slider = Brightness.showSlider(service)
            if (view != null && h == height && slider == withSlider) return
            remove()
            add(h)
        }

        private fun slimHeight(): Int {
            val id = service.resources.getIdentifier("navigation_bar_height", "dimen", "android")
            val nav = if (id > 0) service.resources.getDimensionPixelSize(id) else 0
            return maxOf(nav, (48 * service.resources.displayMetrics.density).toInt())
        }

        private fun measure(): Int {
            val dm = service.resources.displayMetrics
            val wm = service.getSystemService(WindowManager::class.java)
            var screenW = dm.widthPixels
            var screenH = dm.heightPixels
            var inset = 0
            try {
                if (wm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val m = wm.maximumWindowMetrics
                    screenW = m.bounds.width()
                    screenH = m.bounds.height()
                    inset = m.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars() or WindowInsets.Type.tappableElement()).bottom
                }
            } catch (e: Exception) {
                // the reported sizes are enough
            }
            val windows = try {
                service.windows.filter { it.type == AccessibilityWindowInfo.TYPE_SYSTEM }.map { w ->
                    val r = Rect()
                    w.getBoundsInScreen(r)
                    Box(r.left, r.top, r.right, r.bottom)
                }
            } catch (e: Exception) {
                emptyList()
            }
            val id = service.resources.getIdentifier("navigation_bar_height", "dimen", "android")
            val nav = if (id > 0) service.resources.getDimensionPixelSize(id) else 0
            val key = "${screenW}x$screenH"
            tallest = keepTallest(tallest, coverHeight(windows, screenW, screenH, inset, nav, (48 * dm.density).toInt()), key == screenKey)
            screenKey = key
            return tallest
        }

        /** A sun and a slider, off to the right of the bar: the screen's brightness (see [Brightness]). */
        private fun brightnessSlider(d: Float): View = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((8 * d).toInt(), 0, (16 * d).toInt(), 0)
            addView(android.widget.ImageView(service).apply {
                setImageResource(R.drawable.ic_brightness)
                contentDescription = service.getString(R.string.nav_brightness)
                alpha = 0.85f
            }, LinearLayout.LayoutParams((24 * d).toInt(), (24 * d).toInt()))
            addView(android.widget.SeekBar(service).apply {
                max = 100
                progress = Brightness.currentPercent(service)
                contentDescription = service.getString(R.string.nav_brightness)
                progressTintList = ColorStateList.valueOf(0xFFFFFFFF.toInt())
                thumbTintList = ColorStateList.valueOf(0xFFFFFFFF.toInt())
                progressBackgroundTintList = ColorStateList.valueOf(0x66FFFFFF)
                setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: android.widget.SeekBar?, p: Int, fromUser: Boolean) {
                        if (fromUser) Brightness.set(service, p)
                    }
                    override fun onStartTrackingTouch(bar: android.widget.SeekBar?) {}
                    override fun onStopTrackingTouch(bar: android.widget.SeekBar?) {}
                })
            }, LinearLayout.LayoutParams((180 * d).toInt(), LinearLayout.LayoutParams.MATCH_PARENT))
        }

        private fun add(h: Int) {
            try {
                val wm = service.getSystemService(WindowManager::class.java) ?: return
                val d = service.resources.displayMetrics.density
                val root = android.widget.FrameLayout(service).apply {
                    setBackgroundColor(0xFF1E1E24.toInt())
                    setOnTouchListener { _, _ -> true }                         // the strip between the buttons takes the touch too
                }
                val bar = LinearLayout(service).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER
                }
                root.addView(bar, android.widget.FrameLayout.LayoutParams(android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER))
                val slider = Brightness.showSlider(service)
                if (slider) root.addView(brightnessSlider(d), android.widget.FrameLayout.LayoutParams(
                    android.widget.FrameLayout.LayoutParams.WRAP_CONTENT, android.widget.FrameLayout.LayoutParams.MATCH_PARENT, Gravity.END or Gravity.CENTER_VERTICAL))
                fun key(icon: Int, label: Int, act: () -> Unit) = ImageButton(service).apply {
                    setImageResource(icon)
                    contentDescription = service.getString(label)
                    background = RippleDrawable(ColorStateList.valueOf(0x55FFFFFF), null, GradientDrawable().apply { setColor(0xFFFFFFFF.toInt()) })
                    setOnClickListener { act() }
                    layoutParams = LinearLayout.LayoutParams((96 * d).toInt(), LinearLayout.LayoutParams.MATCH_PARENT).apply {
                        marginStart = (24 * d).toInt(); marginEnd = (24 * d).toInt()
                    }
                }
                bar.addView(key(R.drawable.ic_nav_back, R.string.nav_back) { service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK) })
                bar.addView(key(R.drawable.ic_nav_home, R.string.nav_home) {
                    service.startActivity(Intent(service, LauncherActivity::class.java).addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                })
                val params = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT, h,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.OPAQUE
                ).apply {
                    gravity = Gravity.BOTTOM
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) setFitInsetsTypes(0)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
                wm.addView(root, params)
                view = root
                height = h
                setCover(h)
                withSlider = slider
            } catch (e: Exception) {
                Log.w("NavBar", "couldn't put up the navigation bar: ${e.message}")
            }
        }

        /**
         * A one-pixel window that touches nothing and shows nothing: Android tells every window whether its bars are on screen, so
         * this hears when a full-screen app hides them (and when a swipe brings them back).
         */
        private fun addProbe() {
            if (probe != null || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
            try {
                val wm = service.getSystemService(WindowManager::class.java) ?: return
                val v = View(service)
                v.setOnApplyWindowInsetsListener { _, insets ->
                    val shown = insets.isVisible(WindowInsets.Type.navigationBars())
                    if (shown != systemBarShown) {
                        systemBarShown = shown
                        v.post { update(lastWanted) }
                    }
                    insets
                }
                val params = WindowManager.LayoutParams(1, 1, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.START; setFitInsetsTypes(0) }
                wm.addView(v, params)
                probe = v
            } catch (e: Exception) {
                Log.w("NavBar", "couldn't watch the system bars: ${e.message}")
            }
        }

        private fun removeProbe() {
            val v = probe ?: return
            probe = null
            systemBarShown = true
            try {
                service.getSystemService(WindowManager::class.java)?.removeView(v)
            } catch (e: Exception) {
                // already gone
            }
        }

        fun remove() {
            val v = view ?: return
            view = null
            height = 0
            setCover(0)
            try {
                service.getSystemService(WindowManager::class.java)?.removeView(v)
            } catch (e: Exception) {
                // already gone
            }
        }
    }
}
