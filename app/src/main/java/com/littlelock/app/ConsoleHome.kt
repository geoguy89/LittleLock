package com.littlelock.app

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.graphics.ColorUtils

/**
 * The Switch build's home screen: the allowed games as one row of large square tiles that scrolls sideways,
 * driven by touch or a controller (stick / D-pad to move, A to start). The selected tile is lifted and outlined,
 * and its name is shown above the row ([onSelected]).
 */
class ConsoleRow @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : HorizontalScrollView(context, attrs) {

    private val row = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        clipChildren = false
        clipToPadding = false
    }
    private var apps: List<AppInfo> = emptyList()
    private var selected = 0
    var onSelected: (AppInfo?) -> Unit = {}
    /** the colour of the selection outline */
    var highlight: Int = Color.rgb(0, 190, 230)
        set(value) { field = value; tiles().forEach { it.highlight = value } }

    init {
        isHorizontalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        clipChildren = false
        clipToPadding = false
        isFillViewport = false
        descendantFocusability = FOCUS_AFTER_DESCENDANTS
        addView(row, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
    }

    private fun tiles(): List<ConsoleTile> = (0 until row.childCount).map { row.getChildAt(it) as ConsoleTile }

    private fun dp(v: Float) = (v * resources.displayMetrics.density).toInt()

    /** Shows [list]; keeps the same game selected when it is still there. [launch] runs on a tap or A. */
    fun setApps(list: List<AppInfo>, launch: (AppInfo) -> Unit) {
        val keep = apps.getOrNull(selected)?.packageName
        val same = list.map { it.packageName } == apps.map { it.packageName }
        apps = list
        if (!same) {
            row.removeAllViews()
            list.forEachIndexed { i, app ->
                val t = ConsoleTile(context).apply {
                    highlight = this@ConsoleRow.highlight
                    bind(app)
                    setOnClickListener { if (selected == i) launch(app) else select(i, true) }
                    setOnFocusChangeListener { _, has -> if (has) select(i, false) }
                }
                row.addView(t, LinearLayout.LayoutParams(0, 0))
            }
        } else {
            tiles().forEachIndexed { i, t -> t.setOnClickListener { if (selected == i) launch(list[i]) else select(i, true) } }
        }
        selected = list.indexOfFirst { it.packageName == keep }.takeIf { it >= 0 } ?: 0
        requestLayout()
        post { select(selected, true) }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        sizeTiles(w, h)
    }

    /** Square tiles about two thirds of the row's height, the first one lined up with the screen's left margin. */
    private fun sizeTiles(w: Int, h: Int) {
        if (h == 0) return
        val side = (h * 0.78f).toInt()
        val gap = dp(14f)
        val edge = dp(48f)
        setPadding(edge, 0, edge, 0)
        tiles().forEachIndexed { i, t ->
            val lp = t.layoutParams as LinearLayout.LayoutParams
            if (lp.width != side || lp.height != side) {
                lp.width = side; lp.height = side
                lp.marginEnd = if (i == row.childCount - 1) 0 else gap
                t.layoutParams = lp
            }
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        if (row.childCount > 0 && (row.getChildAt(0).layoutParams.width <= 0)) sizeTiles(width, height)
        super.onLayout(changed, l, t, r, b)
    }

    private fun select(i: Int, focus: Boolean) {
        if (apps.isEmpty()) { onSelected(null); return }
        selected = i.coerceIn(0, apps.size - 1)
        tiles().forEachIndexed { n, t -> t.setChosen(n == selected) }
        val tile = row.getChildAt(selected) ?: return
        if (focus && !tile.isFocused) tile.requestFocus()
        // keep the chosen tile in view, with a little of its neighbour showing
        val left = tile.left - dp(48f)
        val right = tile.right + dp(48f) - width
        if (left < scrollX) smoothScrollTo(left.coerceAtLeast(0), 0)
        else if (right > scrollX) smoothScrollTo(right, 0)
        onSelected(apps[selected])
    }

    /** Moves the selection (the stick and the D-pad arrive here as arrow keys). */
    fun move(by: Int): Boolean {
        if (apps.isEmpty()) return false
        val next = (selected + by).coerceIn(0, apps.size - 1)
        if (next == selected) return true
        select(next, true)
        return true
    }

    fun launchSelected(launch: (AppInfo) -> Unit): Boolean {
        val app = apps.getOrNull(selected) ?: return false
        launch(app)
        return true
    }

    fun focusSelected() {
        row.getChildAt(selected)?.requestFocus()
    }

    override fun arrowScroll(direction: Int): Boolean = when (direction) {
        FOCUS_LEFT -> move(-1)
        FOCUS_RIGHT -> move(1)
        else -> false
    }

    override fun executeKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> return move(-1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> return move(1)
        }
        return super.executeKeyEvent(event)
    }
}

/** One game: its art filling a rounded square, lifted and outlined while it is the selected one. */
class ConsoleTile(context: Context) : FrameLayout(context) {

    private val art = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val ring = View(context)
    private var pulse: ValueAnimator? = null
    private val radius = 10 * resources.displayMetrics.density
    var highlight: Int = Color.rgb(0, 190, 230)
        set(value) { field = value; ring.background = ringDrawable() }

    init {
        isClickable = true
        isFocusable = true
        clipChildren = false
        addView(art, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(ring, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        art.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, radius)
        }
        art.clipToOutline = true
        ring.background = ringDrawable()
        ring.alpha = 0f
        elevation = 2 * resources.displayMetrics.density
    }

    private fun ringDrawable(): Drawable {
        val d = resources.displayMetrics.density
        val ringW = (4 * d).toInt()
        return InsetDrawable(GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius + 5 * d
            setStroke(ringW, highlight)
            setColor(Color.TRANSPARENT)
        }, -(5 * d).toInt())
    }

    fun bind(app: AppInfo) {
        contentDescription = app.label
        art.setImageDrawable(TileArt.forApp(context, app.packageName))
        art.background = ColorDrawable(TileArt.backdrop(context, app.packageName))
    }

    fun setChosen(chosen: Boolean) {
        animate().scaleX(if (chosen) 1.04f else 0.94f).scaleY(if (chosen) 1.04f else 0.94f).setDuration(140).start()
        elevation = (if (chosen) 10 else 2) * resources.displayMetrics.density
        pulse?.cancel()
        if (chosen) {
            pulse = ObjectAnimator.ofFloat(ring, View.ALPHA, 1f, 0.45f).apply {
                duration = 900
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
                start()
            }
        } else {
            pulse = null
            ring.alpha = 0f
        }
    }

    override fun onDetachedFromWindow() {
        pulse?.cancel()
        super.onDetachedFromWindow()
    }
}

/** Artwork for a tile: an adaptive icon's layers full bleed, or the plain icon centred on a colour taken from it. */
object TileArt {

    fun forApp(context: Context, pkg: String): Drawable {
        val icon: Drawable = try {
            context.packageManager.getApplicationIcon(pkg)
        } catch (e: PackageManager.NameNotFoundException) {
            null
        } ?: return context.getDrawable(R.drawable.ic_app_icon_1)!!
        if (icon is AdaptiveIconDrawable) {
            val layers = listOfNotNull(icon.background, icon.foreground)
            // the layers are drawn with a sixth trimmed off each side, the way a launcher's mask would
            return InsetDrawable(LayerDrawable(layers.toTypedArray()), -0.08f)
        }
        return InsetDrawable(icon, 0.18f)
    }

    /** A colour to sit behind an icon that has no background of its own: its average colour, darkened a little. */
    fun backdrop(context: Context, pkg: String): Int {
        val icon: Drawable = try { context.packageManager.getApplicationIcon(pkg) } catch (e: Exception) { null } ?: return Color.DKGRAY
        if (icon is AdaptiveIconDrawable) return Color.TRANSPARENT
        return try {
            val bmp = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888)
            icon.setBounds(0, 0, 24, 24)
            icon.draw(Canvas(bmp))
            var r = 0L; var g = 0L; var b = 0L; var n = 0L
            for (x in 0 until 24) for (y in 0 until 24) {
                val c = bmp.getPixel(x, y)
                if (Color.alpha(c) < 128) continue
                r += Color.red(c); g += Color.green(c); b += Color.blue(c); n++
            }
            bmp.recycle()
            if (n == 0L) Color.DKGRAY
            else ColorUtils.blendARGB(Color.rgb((r / n).toInt(), (g / n).toInt(), (b / n).toInt()), Color.BLACK, 0.25f)
        } catch (e: Exception) {
            Color.DKGRAY
        }
    }
}
