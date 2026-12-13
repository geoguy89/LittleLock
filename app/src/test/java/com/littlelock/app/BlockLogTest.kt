package com.littlelock.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
class BlockLogTest {

    private val utc = TimeZone.getTimeZone("UTC")

    @Test
    fun the_log_says_what_was_blocked_and_from_which_app() {
        val ctx = TestApps.context
        BlockLog.add(ctx, BlockLog.Entry(0L, "com.android.vending", "com.google.android.finsky.inappupdates.UpdateActivity", "com.kiloo.subwaysurf"))
        BlockLog.add(ctx, BlockLog.Entry(60_000L, "com.example.other", "", ""))
        val list = BlockLog.read(ctx)
        assertEquals(2, list.size)
        val t = BlockLog.text(list, { if (it == "com.kiloo.subwaysurf") "Subway Surfers" else it }, utc)
        assertTrue(t, t.contains("`com.android.vending` · UpdateActivity") && t.contains("while in Subway Surfers"))
        assertTrue(t.contains("from the home screen"))
        repeat(20) { BlockLog.add(ctx, BlockLog.Entry(it.toLong(), "p$it", "", "")) }
        assertEquals(15, BlockLog.read(ctx).size)
    }

    @Test
    fun log_is_a_discord_question() {
        assertEquals(RemoteCommands.Command.Log, RemoteCommands.parse("log"))
        assertEquals(RemoteCommands.Command.Log, RemoteCommands.parse("why"))
        assertTrue(RemoteCommands.isQuestion(RemoteCommands.Command.Log))
    }
}
