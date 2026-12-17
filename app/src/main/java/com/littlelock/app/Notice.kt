package com.littlelock.app

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * A one-time message from the parent ( say Dinner's ready!  in Discord), put over whatever the child is doing: a card in the middle
 * of a darkened screen, which takes every touch until the child taps OK - and OK only works after [READ_MS], so it gets read. Whatever
 * was playing is paused. The parent hears back in Discord when it was seen. Kept on the tablet until then, so a message sent while
 * the screen is off (or the tablet restarts) is waiting the next time it is used.
 */
object Notice {

    private const val KEY_TEXT = "notice_text"
    private const val KEY_SENT = "notice_sent"
    const val READ_MS = 3_000L
    const val MAX_LEN = 600

    fun pending(context: Context): String? = Preferences.getPrefs(context).getString(KEY_TEXT, null)?.takeIf { it.isNotBlank() }

    fun sentAt(context: Context): Long = Preferences.getPrefs(context).getLong(KEY_SENT, 0L)

    /** Keeps the message until the child has seen it (a newer one replaces it). */
    fun store(context: Context, text: String, now: Long = System.currentTimeMillis()) {
        Preferences.getPrefs(context).edit().putString(KEY_TEXT, text.trim().take(MAX_LEN)).putLong(KEY_SENT, now).apply()
    }

    fun clear(context: Context) {
        Preferences.getPrefs(context).edit().remove(KEY_TEXT).remove(KEY_SENT).apply()
    }

    /** "✅ Jaryn saw your message (sent 7:40 PM) at 7:42 PM: "Dinner's ready!"" */
    fun seenText(text: String, sentAt: Long, now: Long, tz: java.util.TimeZone = java.util.TimeZone.getDefault()): String =
        "✅ Your message was seen at ${TimeLimit.clockText(now, tz)}" +
            (if (sentAt > 0) " (sent ${TimeLimit.clockText(sentAt, tz)})" else "") + ":\n> ${text.replace("\n", "\n> ")}"

    /** The card on screen for one accessibility service. */
    class Overlay(private val service: AccessibilityService) {

        private val handler = Handler(Looper.getMainLooper())
        private var view: View? = null
        private var shownText: String? = null

        /** Shows the waiting message, if there is one and it isn't up already (call when one arrives, and when the screen comes on). */
        fun showPending() {
            val text = pending(service) ?: return
            if (view != null && text == shownText) return
            hide()
            MediaStop.stopPlaying(service)                  // interrupt: whatever was playing stops
            try {
                val d = service.resources.displayMetrics.density
                val ok = Button(service).apply {
                    setText(R.string.notice_ok)
                    textSize = 20f
                    isEnabled = false
                    alpha = 0.4f
                }
                val card = LinearLayout(service).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    setPadding((32 * d).toInt(), (28 * d).toInt(), (32 * d).toInt(), (24 * d).toInt())
                    background = GradientDrawable().apply { setColor(0xFFFFFFFF.toInt()); cornerRadius = 28 * d }
                    addView(TextView(service).apply {
                        setText(R.string.notice_title)
                        textSize = 22f
                        setTextColor(Accent.current(service).argb)
                        gravity = Gravity.CENTER
                        setTypeface(typeface, android.graphics.Typeface.BOLD)
                    })
                    addView(TextView(service).apply {
                        this.text = text
                        textSize = 26f
                        setTextColor(0xFF1E1E24.toInt())
                        gravity = Gravity.CENTER
                        setPadding(0, (18 * d).toInt(), 0, (22 * d).toInt())
                    })
                    addView(ok, LinearLayout.LayoutParams((220 * d).toInt(), LinearLayout.LayoutParams.WRAP_CONTENT))
                }
                val root = FrameLayout(service).apply {
                    setBackgroundColor(0xCC000000.toInt())
                    setOnTouchListener { _, _ -> true }     // nothing underneath can be touched until OK
                    addView(card, FrameLayout.LayoutParams(minOf((640 * d).toInt(), service.resources.displayMetrics.widthPixels - (48 * d).toInt()),
                        FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
                }
                ok.setOnClickListener { seen(text) }
                service.getSystemService(WindowManager::class.java)?.addView(root, WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT))
                view = root
                shownText = text
                root.alpha = 0f
                root.animate().alpha(1f).setDuration(400).start()
                handler.postDelayed({ ok.isEnabled = true; ok.animate().alpha(1f).setDuration(300).start() }, READ_MS)
            } catch (e: Exception) {
                Log.w("Notice", "couldn't show the message: ${e.message}")
            }
        }

        private fun seen(text: String) {
            val sent = sentAt(service)
            clear(service)
            hide()
            val url = Preferences.getWebhookUrl(service)
            if (!url.isNullOrEmpty()) {
                val body = seenText(text, sent, System.currentTimeMillis())
                Thread { DiscordWebhookService.sendNote(url, Preferences.titled(service, "💬 Message seen"), body) }.start()
            }
        }

        fun hide() {
            val v = view ?: return
            view = null
            shownText = null
            try {
                service.getSystemService(WindowManager::class.java)?.removeView(v)
            } catch (e: Exception) {
                // already gone
            }
        }
    }
}
