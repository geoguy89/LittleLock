package com.littlelock.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.TimeZone

/**
 * What went wrong inside LittleLock lately (a part of the 5-second check that failed, a Discord check that hung...), so it shows up
 * instead of quietly stopping something: listed by  log  in Discord, and sent to the parent as a note at most once an hour.
 * Also: [serviceMissing], when LittleLock's accessibility service isn't running - then nothing is blocked and Discord gets no answers.
 */
object ErrorLog {

    private const val KEY = "error_log"
    private const val KEY_SENT = "error_log_sent"
    private const val KEY_MISSING_SENT = "service_missing_sent"
    private const val KEEP = 10
    private const val NOTE_EVERY_MS = 60 * 60_000L

    data class Entry(val at: Long, val what: String)

    fun add(context: Context, what: String, now: Long = System.currentTimeMillis()) {
        val list = (read(context) + Entry(now, what.take(200))).takeLast(KEEP)
        val p = Preferences.getPrefs(context)
        p.edit().putString(KEY, JSONArray().apply { list.forEach { put(JSONObject().put("at", it.at).put("what", it.what)) } }.toString()).apply()
        if (now - p.getLong(KEY_SENT, 0L) < NOTE_EVERY_MS) return
        p.edit().putLong(KEY_SENT, now).apply()
        val url = Preferences.getWebhookUrl(context) ?: return
        Thread { DiscordWebhookService.sendNote(url, Preferences.titled(context, "⚠️ LittleLock problem"),
            "Something went wrong inside LittleLock (it carried on): $what\nSend  log  for the details.") }.start()
    }

    fun read(context: Context): List<Entry> = try {
        val arr = JSONArray(Preferences.getPrefs(context).getString(KEY, null) ?: "[]")
        (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { Entry(it.optLong("at"), it.optString("what")) } }
    } catch (e: Exception) {
        emptyList()
    }

    fun text(list: List<Entry>, tz: TimeZone = TimeZone.getDefault()): String =
        if (list.isEmpty()) "" else "\n⚠️ **Problems lately**:\n" + list.takeLast(5).joinToString("\n") { "• ${TimeLimit.clockText(it.at, tz)} - ${it.what}" }

    /**
     * LittleLock's home screen is up in kid mode, but its accessibility service is not running: blocking, bedtime closing apps and
     * the Discord remote are all off. Tells the parent (at most every 30 minutes) how to turn it back on.
     */
    fun serviceMissing(context: Context, now: Long = System.currentTimeMillis()) {
        val p = Preferences.getPrefs(context)
        if (now - p.getLong(KEY_MISSING_SENT, 0L) < 30 * 60_000L) return
        p.edit().putLong(KEY_MISSING_SENT, now).apply()
        val url = Preferences.getWebhookUrl(context) ?: return
        Thread { DiscordWebhookService.sendNote(url, Preferences.titled(context, "⚠️ LittleLock isn't watching"),
            "LittleLock's accessibility service isn't running on the tablet, so apps aren't blocked, bedtime won't close them, and " +
                "Discord commands get no answer. On the tablet: Settings > Accessibility > LittleLock - turn it off and on again.") }.start()
    }
}
