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

    /** A window's place on the screen, in pixels. */
    data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width get() = right - left
        val height get() = bottom - top
    }

    /**
     * How tall the bar must be to cover the system's bottom strip: the tallest system window along the bottom edge (the taskbar
     * grows when it shows apps), the bottom inset the system reports, and the usual navigation bar height - whichever is largest,
     * but never more than a fifth of the screen (a system window that big is a dialog, not a bar).
     */
    fun coverHeight(systemWindows: List<Box>, screenW: Int, screenH: Int, insetBottom: Int, navBarPx: Int, minPx: Int): Int {
        val maxH = screenH / 5
        val bars = systemWindows.filter { it.bottom >= screenH - 2 && it.width >= screenW / 2 && it.height in 1..maxH }
        return maxOf(bars.maxOfOrNull { it.height } ?: 0, insetBottom, navBarPx, minPx).coerceAtMost(maxH)
    }

    fun wanted(option: Boolean, kidMode: Boolean, parentUnlocked: Boolean): Boolean = option && kidMode && !parentUnlocked

    /** The bar on screen for one accessibility service. */
    class Overlay(private val service: AccessibilityService) {

        private var view: View? = null
        private var height = 0

        /** Called every couple of seconds and when windows change: shows, resizes or removes the bar. */
        fun update(wanted: Boolean) {
            if (!wanted) {
                remove()
                return
            }
            val h = measure()
            if (view != null && h == height) return
            remove()
            add(h)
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
            return coverHeight(windows, screenW, screenH, inset, nav, (48 * dm.density).toInt())
        }

        private fun add(h: Int) {
            try {
                val wm = service.getSystemService(WindowManager::class.java) ?: return
                val d = service.resources.displayMetrics.density
                val bar = LinearLayout(service).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER
                    setBackgroundColor(0xFF1E1E24.toInt())
                    setOnTouchListener { _, _ -> true }                         // the strip between the buttons takes the touch too
                }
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
                wm.addView(bar, params)
                view = bar
                height = h
            } catch (e: Exception) {
                Log.w("NavBar", "couldn't put up the navigation bar: ${e.message}")
            }
        }

        fun remove() {
            val v = view ?: return
            view = null
            height = 0
            try {
                service.getSystemService(WindowManager::class.java)?.removeView(v)
            } catch (e: Exception) {
                // already gone
            }
        }
    }
}
