package com.littlelock.app

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * A gentle way into bedtime (and into the end of the daily limit or an extension), so the lock never comes out of nowhere:
 *  - [LEAD_MS] before, a little clock shows at the top of the screen - a moon (or an alarm clock) in a ring that empties as the
 *    time runs out, and the minutes left;
 *  - at 5 minutes and at 1 minute, a friendly note says so for a few seconds;
 *  - in the last minute the clock counts the seconds, the screen slowly dims and the sound fades down (it is put back to where it
 *    was once the tablet has locked, so nothing starts muted the next day).
 * None of it can be touched: games and videos carry on underneath. Accessibility overlays, so no extra permission is needed.
 */
class LockWarning(private val service: AccessibilityService, private val next: () -> TimeLimit.Upcoming?) {

    companion object {
        const val LEAD_MS = 10 * 60_000L
        const val DIM_MS = 60_000L
        const val MAX_DIM = 0.55f
        private const val NOTE_MS = 5_000L
        const val CLOCK_W = 150f                 // dp, at scale 1
        const val CLOCK_H = 56f
        const val BIG_SCALE = 1.7f
        const val CORNER_SCALE = 0.8f
        const val CORNER_ALPHA = 0.85f
        /** The last seconds: the screen goes all but dark, so the good-night page can fade in out of the dark. */
        const val DARK_MS = 5_000L
        const val MAX_DARK = 0.95f

        /** The note at 5 and at 1 minute(s) left, or null at other times. [minutes] is 5 or 1. */
        fun noteText(what: TimeLimit.Coming, minutes: Int): String {
            val m = if (minutes == 1) "1 minute" else "$minutes minutes"
            return when (what) {
                TimeLimit.Coming.BEDTIME -> "🌙 Bedtime in $m - time to finish up!"
                TimeLimit.Coming.LIMIT -> "⏰ $m of screen time left - time to finish up!"
                TimeLimit.Coming.EXTENSION_END -> "⏰ $m left - time to finish up!"
            }
        }

        /** "10 min", "1 min", "45 s" - what the little clock says with [leftMs] to go. */
        fun clockText(leftMs: Long): String = if (leftMs < 60_000L) "${((leftMs + 999) / 1000).coerceAtLeast(0)} s" else "${(leftMs + 59_999) / 60_000} min"

        /** How dark the screen is with [leftMs] to go: clear until the last minute, then darker little by little. */
        fun dimFor(leftMs: Long): Float = when {
            leftMs >= DIM_MS -> 0f
            leftMs > DARK_MS -> MAX_DIM * (1f - (leftMs - DARK_MS) / (DIM_MS - DARK_MS).toFloat())
            else -> MAX_DIM + (MAX_DARK - MAX_DIM) * (1f - leftMs.coerceAtLeast(0L) / DARK_MS.toFloat())
        }

        /** The media volume (as a step of the system's scale) with [leftMs] to go, fading from [from] down to silent over the last minute. */
        fun fadeIndex(from: Int, leftMs: Long): Int =
            if (leftMs >= DIM_MS) from else (from * leftMs.coerceAtLeast(0L) / DIM_MS.toFloat()).roundToInt().coerceIn(0, from)

        /** Which note is due with [leftMs] to go, given the ones already shown for this lock: 5, 1, or null. */
        fun noteDue(leftMs: Long, shown: Set<Int>): Int? = when {
            leftMs <= 60_000L && 1 !in shown -> 1
            leftMs in 60_001L..5 * 60_000L && 5 !in shown -> 5
            else -> null
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var clock: ClockView? = null
    private var dim: View? = null
    private var note: View? = null
    private var shownFor = 0L                   // the lock the notes below belong to
    private val notesShown = HashSet<Int>()
    private var wanted = false
    private var fadeFrom = -1                   // the media volume before the fade (-1: not fading)

    private val fastTick = Runnable { update(wanted) }

    /** Called every few seconds (and every second in the last minute): shows, updates or takes away the clock, the dimming and the notes. */
    fun update(want: Boolean) {
        wanted = want
        handler.removeCallbacks(fastTick)
        val now = System.currentTimeMillis()
        val up = if (want) next() else null
        val left = up?.let { it.at - now } ?: Long.MAX_VALUE
        if (up == null || left > LEAD_MS || left <= 0) {
            hideAll()
            return
        }
        if (up.at != shownFor) {
            shownFor = up.at
            notesShown.clear()
            if (left <= 5 * 60_000L) notesShown += 5         // came in late (an extension of 3 minutes, say): no "5 minutes" note
        }
        showClock(up, left)
        noteDue(left, notesShown)?.let {
            notesShown += it
            showNote(noteText(up.what, it))
            popOut(NOTE_MS)
        }
        setDim(dimFor(left))
        fadeVolume(left)
        if (left <= DIM_MS + 10_000L) handler.postDelayed(fastTick, if (left <= DARK_MS + 1000) 250L else 1000L)
    }

    fun hideAll() {
        handler.removeCallbacks(fastTick)
        if (fadeFrom >= 0) {
            handler.removeCallbacks(restoreVolume)
            handler.postDelayed(restoreVolume, 3000)       // once the apps have been closed by the lock (or at once if it was extended)
        }
        handler.removeCallbacks(toCorner)
        clockHost?.let { h -> h.animate().alpha(0f).setDuration(700).withEndAction { remove(h) }.start() }
        clockHost = null; clock = null
        handler.removeCallbacks(dropNote)
        remove(note); note = null
        // the dark lifts slowly, over the good-night page (or over the game, if the time was extended)
        dim?.let { v ->
            dim = null
            v.animate().alpha(0f).setDuration(1500).withEndAction { remove(v) }.start()
        }
    }

    private fun wm() = service.getSystemService(WindowManager::class.java)

    private fun params(w: Int, h: Int, gravity: Int, y: Int = 0, format: Int = PixelFormat.TRANSLUCENT) = WindowManager.LayoutParams(
        w, h, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        format
    ).apply {
        this.gravity = gravity
        this.y = y
    }

    /** The full-screen (untouchable, see-through) window the clock moves about in, so it can glide from the middle to the corner. */
    private var clockHost: android.widget.FrameLayout? = null
    private var inCorner = false

    private fun dp(v: Float) = v * service.resources.displayMetrics.density

    private fun topInset(): Float {
        val id = service.resources.getIdentifier("status_bar_height", "dimen", "android")
        return (if (id > 0) service.resources.getDimensionPixelSize(id) else 0).toFloat()
    }

    /** Big, in the upper middle of the screen - where it can't be missed. */
    private fun poseBig(c: View, animate: Boolean) {
        val w = service.resources.displayMetrics.widthPixels
        val h = service.resources.displayMetrics.heightPixels
        val scale = BIG_SCALE
        val x = (w - dp(CLOCK_W) * scale) / 2
        val y = h * 0.12f
        inCorner = false
        pose(c, x, y, scale, 1f, animate, 500)
    }

    /** Small and a little see-through, in the top left corner (clear of game maps, which sit top right). */
    private fun poseCorner(c: View, animate: Boolean) {
        inCorner = true
        pose(c, dp(12f), topInset() + dp(8f), CORNER_SCALE, CORNER_ALPHA, animate, 900)
    }

    private fun pose(c: View, x: Float, y: Float, scale: Float, alpha: Float, animate: Boolean, ms: Long) {
        c.animate().cancel()
        if (!animate) {
            c.translationX = x; c.translationY = y; c.scaleX = scale; c.scaleY = scale; c.alpha = alpha
            return
        }
        c.animate().translationX(x).translationY(y).scaleX(scale).scaleY(scale).alpha(alpha).setDuration(ms)
            .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
    }

    private val toCorner = Runnable { clock?.let { poseCorner(it, animate = true) } }

    /** The clock comes to the middle for a moment (a note is showing), then goes back to its corner. */
    private fun popOut(holdMs: Long) {
        val c = clock ?: return
        handler.removeCallbacks(toCorner)
        poseBig(c, animate = true)
        handler.postDelayed(toCorner, holdMs)
    }

    private fun showClock(up: TimeLimit.Upcoming, left: Long) {
        var c = clock
        if (c == null) {
            try {
                val host = android.widget.FrameLayout(service)
                c = ClockView(service).apply { pivotX = 0f; pivotY = 0f }
                host.addView(c, android.widget.FrameLayout.LayoutParams(dp(CLOCK_W).toInt(), dp(CLOCK_H).toInt(), Gravity.TOP or Gravity.START))
                wm()?.addView(host, params(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, Gravity.TOP))
                clockHost = host
                clock = c
                // fades in big in the middle, stays a moment, then shrinks up into the corner
                poseBig(c, animate = false)
                c.alpha = 0f
                c.animate().alpha(1f).setDuration(500).start()
                handler.removeCallbacks(toCorner)
                handler.postDelayed(toCorner, 3500)
            } catch (e: Exception) {
                Log.w("LockWarning", "clock: ${e.message}")
                return
            }
        }
        c.set(if (up.what == TimeLimit.Coming.BEDTIME) "🌙" else "⏰", clockText(left), left / LEAD_MS.toFloat())
    }

    private fun setDim(alpha: Float) {
        if (alpha <= 0f) {
            remove(dim); dim = null
            return
        }
        val v = dim ?: try {
            View(service).apply { setBackgroundColor(0xFF000000.toInt()); this.alpha = 0f }.also {
                wm()?.addView(it, params(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, Gravity.TOP))
            }
        } catch (e: Exception) {
            return
        }
        dim = v
        // glide to the new darkness over the time until the next update, so it never steps
        v.animate().alpha(alpha).setDuration(900).setInterpolator(android.view.animation.LinearInterpolator()).start()
    }

    private fun audio() = service.getSystemService(android.media.AudioManager::class.java)

    private fun fadeVolume(left: Long) {
        if (left >= DIM_MS) return
        val am = audio() ?: return
        handler.removeCallbacks(restoreVolume)
        try {
            if (fadeFrom < 0) fadeFrom = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
            val target = fadeIndex(fadeFrom, left)
            if (am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) > target) am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, target, 0)
        } catch (e: Exception) {
            // the tablet would not let the volume change (Do Not Disturb, say)
        }
    }

    private val restoreVolume = Runnable {
        val from = fadeFrom
        fadeFrom = -1
        if (from >= 0) try {
            audio()?.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, from, 0)
            VolumeLock.enforce(service, Preferences.getVolumeMax(service))       // the parent's volume lock still holds
        } catch (e: Exception) {
        }
    }

    private val dropNote = Runnable {
        val v = note ?: return@Runnable
        note = null
        v.animate().alpha(0f).setDuration(600).withEndAction { remove(v) }.start()
    }

    private fun showNote(text: String) {
        handler.removeCallbacks(dropNote)
        remove(note)
        note = try {
            val d = service.resources.displayMetrics.density
            TextView(service).apply {
                this.text = text
                textSize = 22f
                setTextColor(0xFFFFFFFF.toInt())
                gravity = Gravity.CENTER
                setPadding((28 * d).toInt(), (18 * d).toInt(), (28 * d).toInt(), (18 * d).toInt())
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(0xE62B2F4A.toInt())
                    cornerRadius = 24 * d
                }
                alpha = 0f
            }.also {
                wm()?.addView(it, params(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP or Gravity.CENTER_HORIZONTAL, (service.resources.displayMetrics.heightPixels * 0.12f + dp(CLOCK_H * BIG_SCALE + 20f)).toInt()))
                it.animate().alpha(1f).setDuration(500).start()
            }
        } catch (e: Exception) {
            null
        }
        handler.postDelayed(dropNote, NOTE_MS)
    }

    private fun remove(v: View?) {
        v ?: return
        try {
            wm()?.removeView(v)
        } catch (e: Exception) {
            // already gone
        }
    }

    /** The little clock: a dark pill with a ring that empties as the time runs out, a moon or alarm clock in it, and the time left. */
    internal class ClockView(context: Context) : View(context) {
        private val d = context.resources.displayMetrics.density
        private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xD92B2F4A.toInt() }
        private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 4 * d; color = 0x55FFFFFF }
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 4 * d; color = 0xFFFFD866.toInt(); strokeCap = Paint.Cap.ROUND
        }
        private val icon = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 18 * d; textAlign = Paint.Align.CENTER }
        private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 20 * d; color = 0xFFFFFFFF.toInt(); isFakeBoldText = true; textAlign = Paint.Align.CENTER
        }
        private var emoji = "🌙"
        private var text = ""
        private var fraction = 1f

        fun set(emoji: String, text: String, fraction: Float) {
            this.emoji = emoji
            this.text = text
            this.fraction = fraction.coerceIn(0f, 1f)
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val h = height.toFloat()
            val w = width.toFloat()
            canvas.drawRoundRect(RectF(0f, 0f, w, h), h / 2, h / 2, bg)
            val r = h / 2 - 8 * d
            val cx = h / 2
            val cy = h / 2
            val box = RectF(cx - r, cy - r, cx + r, cy + r)
            canvas.drawArc(box, 0f, 360f, false, track)
            canvas.drawArc(box, -90f, 360f * fraction, false, ring)
            canvas.drawText(emoji, cx, cy - (icon.descent() + icon.ascent()) / 2, icon)
            canvas.drawText(text, h + (w - h) / 2 - 6 * d, cy - (label.descent() + label.ascent()) / 2, label)
        }
    }
}
