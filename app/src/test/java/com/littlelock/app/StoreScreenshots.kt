package com.littlelock.app

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.View
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Calendar

/**
 * Draws LittleLock's screens on a tablet-sized screen and saves them as PNGs for the README (docs/screenshots). Not a check -
 * it only runs when asked:
 *
 *     LL_SCREENSHOTS=$PWD/docs/screenshots ./gradlew testDebugUnitTest --tests '*StoreScreenshots*'
 *
 * The child and the apps are made up ("Sam", "Ben", "Puzzles"...).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w1280dp-h800dp-land-hdpi", sdk = [34])
class StoreScreenshots {

    private val out: File? = System.getenv("LL_SCREENSHOTS")?.let { File(it) }
    private val ctx get() = TestApps.context

    private val apps = listOf(
        "Puzzles" to 0xFF4BB4D1, "Drawing" to 0xFFE4559B, "Music" to 0xFFF2842B, "Stories" to 0xFF6C63FF,
        "Math Fun" to 0xFF00A896, "Animals" to 0xFF3BAA4A, "Piano" to 0xFF5F6B7A, "Coloring" to 0xFFE5484D
    )

    @Before
    fun setUp() {
        assumeTrue("set LL_SCREENSHOTS to a folder to draw the screenshots", out != null)
        out!!.mkdirs()
        apps.forEachIndexed { i, (name, color) ->
            val pkg = "com.example.app$i"
            TestApps.install(pkg, name)
            shadowOf(ctx.packageManager).setApplicationIcon(pkg, LetterIcon(name.first().toString(), color.toInt()))
        }
        TestApps.parentSetUp(*apps.indices.map { "com.example.app$it" }.toTypedArray())
        Profiles.update(ctx, Profiles.MAIN) { it.copy(name = "Sam", avatar = Avatars.value("fox"), wallpaper = Look.animalValue("fox")) }
    }

    /** An app icon for the made-up apps: a coloured rounded square with the app's first letter. */
    private class LetterIcon(private val letter: String, private val color: Int) : Drawable() {
        private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = this@LetterIcon.color }
        private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = 0xFFFFFFFF.toInt(); isFakeBoldText = true; textAlign = Paint.Align.CENTER }
        override fun draw(canvas: Canvas) {
            val b = RectF(bounds)
            canvas.drawRoundRect(b, b.width() * 0.28f, b.height() * 0.28f, bg)
            text.textSize = b.height() * 0.5f
            canvas.drawText(letter, b.centerX(), b.centerY() - (text.descent() + text.ascent()) / 2, text)
        }
        override fun getIntrinsicWidth() = 192
        override fun getIntrinsicHeight() = 192
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(colorFilter: ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    private fun shot(activity: Activity): Bitmap {
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val root: View = activity.window.decorView
        return Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888).also { root.draw(Canvas(it)) }
    }

    private fun save(bmp: Bitmap, name: String) {
        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun home(): Bitmap = shot(Robolectric.buildActivity(LauncherActivity::class.java).setup().visible().get())

    /** Draws [v], laid out at [w] x [h] dp-pixels, at ([x], [y]) on [c], scaled by [scale]. */
    private fun drawAt(c: Canvas, v: View, x: Float, y: Float, w: Int, h: Int, scale: Float = 1f, alpha: Float = 1f) {
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
        c.save()
        c.translate(x, y)
        c.scale(scale, scale)
        if (alpha < 1f) c.saveLayerAlpha(0f, 0f, w.toFloat(), h.toFloat(), (alpha * 255).toInt())
        v.draw(c)
        c.restoreToCount(1)
    }

    private fun dp(v: Float) = v * ctx.resources.displayMetrics.density

    @Test
    fun home_screen() = save(home(), "01-home")

    @Test
    fun who_is_playing() {
        Profiles.add(ctx, "Ben")?.let { ben ->
            Profiles.update(ctx, ben.id) { it.copy(avatar = Avatars.value("panda"), allowed = setOf("com.example.app0")) }
        }
        Profiles.showPicker(ctx)
        save(home(), "02-picker")
    }

    @Test
    fun bedtime_countdown() {
        val bmp = home()
        val c = Canvas(bmp)
        val w = bmp.width
        // the clock, big in the upper middle with the 5-minute note under it (as at 5 minutes to go)
        val clock = LockWarning.ClockView(ctx).apply { set("🌙", "5 min", 0.5f) }
        val cw = dp(LockWarning.CLOCK_W).toInt()
        val ch = dp(LockWarning.CLOCK_H).toInt()
        val big = LockWarning.BIG_SCALE
        drawAt(c, clock, (w - cw * big) / 2, bmp.height * 0.12f, cw, ch, big)
        val note = TextView(ctx).apply {
            text = LockWarning.noteText(TimeLimit.Coming.BEDTIME, 5)
            textSize = 22f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = android.view.Gravity.CENTER
            background = android.graphics.drawable.GradientDrawable().apply { setColor(0xE62B2F4A.toInt()); cornerRadius = dp(24f) }
        }
        val nw = dp(560f).toInt()
        val nh = dp(64f).toInt()
        drawAt(c, note, (w - nw) / 2f, bmp.height * 0.12f + ch * big + dp(20f), nw, nh)
        save(bmp, "03-bedtime-countdown")
    }

    @Test
    fun countdown_in_the_corner() {
        val bmp = home()
        val c = Canvas(bmp)
        // the last minute: the clock in its corner counting seconds, the screen dimming
        c.drawColor(((LockWarning.dimFor(30_000L) * 255).toInt() shl 24))
        val clock = LockWarning.ClockView(ctx).apply { set("🌙", "30 s", 30_000f / LockWarning.LEAD_MS) }
        drawAt(c, clock, dp(12f), dp(8f), dp(LockWarning.CLOCK_W).toInt(), dp(LockWarning.CLOCK_H).toInt(),
            LockWarning.CORNER_SCALE, LockWarning.CORNER_ALPHA)
        save(bmp, "04-last-minute")
    }

    @Test
    fun good_night() {
        // it is 9 PM (a time zone where it is), bedtime 8 PM - 7 AM
        val utcMin = Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).let { it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) }
        val shift = ((21 * 60 - utcMin + 24 * 60) % (24 * 60)).let { if (it > 12 * 60) it - 24 * 60 else it }
        val before = java.util.TimeZone.getDefault()
        java.util.TimeZone.setDefault(java.util.SimpleTimeZone(shift * 60_000, "Evening"))
        Preferences.saveTimeSettings(ctx, TimeLimit.Settings(bedOn = true, bedStartMin = 20 * 60, bedEndMin = 7 * 60))
        try {
            save(shot(Robolectric.buildActivity(TimeUpActivity::class.java).setup().visible().get()), "05-good-night")
        } finally {
            java.util.TimeZone.setDefault(before)
        }
    }

    @Test
    fun pin_pad() {
        save(shot(Robolectric.buildActivity(PinLockActivity::class.java, Intent().putExtra(PinLockActivity.EXTRA_MODE, PinLockActivity.MODE_ENTER))
            .setup().visible().get()), "06-pin")
    }

    @Test
    fun screen_time_settings() {
        Preferences.saveTimeSettings(ctx, TimeLimit.Settings(limitOn = true, limitMinutes = 90, bedOn = true, bedStartMin = 20 * 60,
            bedEndMin = 7 * 60, bedWeekendOn = true, bedWeekendStartMin = 21 * 60, bedWeekendEndMin = 8 * 60))
        ParentSession.unlock()
        val a = Robolectric.buildActivity(SettingsActivity::class.java).setup().visible().get()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val target = a.findViewById<View>(R.id.cbLimit)
        var scroll: View? = target
        while (scroll != null && scroll !is ScrollView) scroll = scroll.parent as? View
        (scroll as? ScrollView)?.let { sv ->
            var top = 0
            var v: View? = target
            while (v != null && v != sv) { top += v.top; v = v.parent as? View }
            sv.scrollTo(0, (top - dp(62f).toInt()).coerceAtLeast(0))
        }
        save(shot(a), "07-screen-time")
    }

    @Test
    fun pin_pad_settings() {
        Penalty.setOn(ctx, true)
        Preferences.saveTimeSettings(ctx, TimeLimit.Settings(limitOn = true, limitMinutes = 240, bedOn = true, bedStartMin = 20 * 60, bedEndMin = 7 * 60))
        ParentSession.unlock()
        val a = Robolectric.buildActivity(SettingsActivity::class.java).setup().visible().get()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val target = a.findViewById<View>(R.id.cbParentButton)
        var scroll: View? = target
        while (scroll != null && scroll !is ScrollView) scroll = scroll.parent as? View
        (scroll as? ScrollView)?.let { sv ->
            var top = 0
            var v: View? = target
            while (v != null && v != sv) { top += v.top; v = v.parent as? View }
            sv.scrollTo(0, (top - dp(90f).toInt()).coerceAtLeast(0))
        }
        save(shot(a), "09-pin-settings")
    }

    @Test
    fun visitor_wifi() {
        val a = Robolectric.buildActivity(VisitorWifiActivity::class.java).setup().visible().get()
        a.findViewById<EditText>(R.id.etSsid).setText("Smith Family Wi-Fi")
        a.findViewById<EditText>(R.id.etPassword).setText("sleepover2026")
        a.findViewById<TextView>(R.id.tvStatus).setText(R.string.visitor_wifi_connected)
        save(shot(a), "08-visitor-wifi")
    }
}
