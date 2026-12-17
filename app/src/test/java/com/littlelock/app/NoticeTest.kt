package com.littlelock.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
class NoticeTest {

    @Test
    fun say_keeps_the_parents_own_words() {
        assertEquals(RemoteCommands.Command.Say("Dinner's ready - come downstairs! 🍕"), RemoteCommands.parse("say Dinner's ready - come downstairs! 🍕"))
        assertEquals(RemoteCommands.Command.Say("Bath time in 5 minutes."), RemoteCommands.parse("Tell Bath time in 5 minutes."))
        assertTrue(RemoteCommands.parse("say") is RemoteCommands.Command.Invalid)
        assertTrue(!RemoteCommands.isQuestion(RemoteCommands.Command.Say("x")))      // with several tablets it needs a name
        // the tablet's name in front is taken off, the capitals stay
        assertEquals("say Come Here", DiscordRemote.addressed("Jaryn say Come Here", "Jaryn"))
    }

    @Test
    fun the_message_waits_until_it_is_seen() {
        val ctx = TestApps.context
        assertNull(Notice.pending(ctx))
        Notice.store(ctx, "  Shoes on, we leave in 10!  ", 1000L)
        assertEquals("Shoes on, we leave in 10!", Notice.pending(ctx))
        assertEquals(1000L, Notice.sentAt(ctx))
        Notice.clear(ctx)
        assertNull(Notice.pending(ctx))
        val utc = TimeZone.getTimeZone("UTC")
        val seen = Notice.seenText("Shoes on!", 0L, 19 * 3_600_000L, utc)
        assertTrue(seen, seen.contains("seen at 7:00 PM") && seen.contains("> Shoes on!"))
    }
}
