package com.littlelock.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.TimeZone

/**
 * The last windows LittleLock sent back home, and what was in front when it did - so when an allowed game closes as it starts,
 * the parent can send  log  in Discord and see exactly what the game opened (a Play Store screen, a sign-in, an ad...).
 */
object BlockLog {

    data class Entry(val at: Long, val pkg: String, val cls: String, val inFront: String)

    private const val KEY = "block_log"
    private const val KEEP = 15

    fun add(context: Context, e: Entry) {
        val list = (read(context) + e).takeLast(KEEP)
        Preferences.getPrefs(context).edit().putString(KEY, toJson(list)).apply()
    }

    fun read(context: Context): List<Entry> = parse(Preferences.getPrefs(context).getString(KEY, null))

    fun toJson(list: List<Entry>): String = JSONArray().apply {
        list.forEach { put(JSONObject().put("at", it.at).put("pkg", it.pkg).put("cls", it.cls).put("front", it.inFront)) }
    }.toString()

    fun parse(raw: String?): List<Entry> = try {
        val arr = JSONArray(raw ?: "[]")
        (0 until arr.length()).mapNotNull { i ->
            arr.optJSONObject(i)?.let { Entry(it.optLong("at"), it.optString("pkg"), it.optString("cls"), it.optString("front")) }
        }
    } catch (e: Exception) {
        emptyList()
    }

    /** For  log  in Discord: newest last, each with the time, what was blocked (and its screen), and what was open at the time. */
    fun text(list: List<Entry>, label: (String) -> String, tz: TimeZone = TimeZone.getDefault()): String {
        if (list.isEmpty()) return "📋 Nothing has been sent back home lately."
        val lines = list.takeLast(10).joinToString("\n") { e ->
            val front = if (e.inFront.isEmpty()) "from the home screen" else "while in ${label(e.inFront)}"
            "• ${TimeLimit.clockText(e.at, tz)} - **${label(e.pkg)}** (`${e.pkg}` · ${e.cls.substringAfterLast('.').ifEmpty { "-" }}) $front"
        }
        return "📋 **Sent back home lately** (newest last):\n$lines"
    }
}
