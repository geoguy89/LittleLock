package com.littlelock.app

import android.content.Context
import android.database.ContentObserver
import android.media.AudioManager
import android.os.Handler
import android.provider.Settings
import kotlin.math.roundToInt

/**
 * The volume lock: the parent sets the loudest the tablet's media volume may go (from Discord: "volume 40"), and in kid mode
 * anything louder is turned straight back down. The child can still turn it down. Videos, games and music all play on the media
 * volume, so that is the one held; the ringer and alarms are left alone. Changing the volume needs no permission.
 */
object VolumeLock {

    /** No volume lock. */
    const val OFF = -1

    /** A stored value made safe: OFF, or a percent 0..100. */
    fun clean(pct: Int): Int = if (pct < 0) OFF else pct.coerceAtMost(100)

    /** The loudest step allowed out of the [maxIndex] steps the tablet has. Never rounds up: 40% of 15 steps is step 6, not 7. */
    fun capIndex(maxIndex: Int, pct: Int): Int = if (maxIndex <= 0) 0 else (maxIndex * pct.coerceIn(0, 100)) / 100

    /** A volume step as a percent of the loudest one. */
    fun percent(index: Int, maxIndex: Int): Int = if (maxIndex <= 0) 0 else (index * 100.0 / maxIndex).roundToInt().coerceIn(0, 100)

    /** The step to turn the volume to, or null when [index] is already allowed. */
    fun corrected(index: Int, maxIndex: Int, pct: Int): Int? {
        if (pct == OFF) return null
        val cap = capIndex(maxIndex, pct)
        return if (index > cap) cap else null
    }

    /** The media volume right now, in percent (OFF when it can't be read). */
    fun currentPercent(context: Context): Int {
        val am = context.getSystemService(AudioManager::class.java) ?: return OFF
        return try {
            percent(am.getStreamVolume(AudioManager.STREAM_MUSIC), am.getStreamMaxVolume(AudioManager.STREAM_MUSIC))
        } catch (e: Exception) {
            OFF
        }
    }

    /** Turns the media volume down to the lock if it is above it. Returns whether it had to. */
    fun enforce(context: Context, pct: Int): Boolean {
        if (pct == OFF) return false
        val am = context.getSystemService(AudioManager::class.java) ?: return false
        return try {
            val target = corrected(am.getStreamVolume(AudioManager.STREAM_MUSIC), am.getStreamMaxVolume(AudioManager.STREAM_MUSIC), pct) ?: return false
            am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
            true
        } catch (e: Exception) {
            false          // "Do not disturb" access or a fixed-volume device can refuse; the next check tries again
        }
    }

    /**
     * Android writes every volume change into the system settings, so watching them catches the volume buttons at once (the
     * regular check every few seconds is the backstop). [shouldHold] says whether the lock applies now (kid mode, no parent signed in).
     */
    fun watch(context: Context, handler: Handler, shouldHold: () -> Boolean): ContentObserver {
        val app = context.applicationContext
        val observer = object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) {
                if (shouldHold()) enforce(app, Preferences.getVolumeMax(app))
            }
        }
        app.contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, observer)
        return observer
    }

    fun unwatch(context: Context, observer: ContentObserver?) {
        if (observer == null) return
        try {
            context.applicationContext.contentResolver.unregisterContentObserver(observer)
        } catch (_: Exception) {
        }
    }

    fun text(pct: Int): String = if (pct == OFF) "off" else if (pct == 0) "muted" else "at most $pct%"
}
