package com.littlelock.app

import android.provider.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Two tablets in one Discord channel; apps and the web filter from afar. */
@RunWith(RobolectricTestRunner::class)
class TwoTabletsTest {

    private val ctx get() = TestApps.context
    private val now = 1_800_000_000_000L
    private val open = TimeLimit.Settings(bedOn = false)

    @Before
    fun setUp() {
        TestApps.install("com.example.puzzles", "Puzzles")
        TestApps.install("com.example.tube", "YouTube")
        TestApps.install("com.android.settings", "Settings")
        TestApps.install("com.amazon.tablet.settings.extra", "Device Options")
        TestApps.parentSetUp("com.example.puzzles")
    }

    private fun send(text: String, tablet: String) =
        DiscordRemote.handle(listOf(DiscordRemote.Msg("10", "111", false, text, now - 5_000)), setOf("111"), "5", open, now,
            tablet = tablet, tools = TabletRemote(ctx))

    // ---- which tablet a command is for

    @Test
    fun a_command_with_a_name_only_changes_that_tablet() {
        assertTrue(send("max lock now", "Max").settings.forceLock)
        assertTrue(send("!Max: lock now", "Max").settings.forceLock)
        val other = send("max lock now", "Sam")
        assertFalse(other.settings.forceLock)
        assertTrue(other.replies.isEmpty())
        assertTrue(send("!max lock now", "Sam").replies.isEmpty())
    }

    @Test
    fun all_changes_every_tablet_named_or_not() {
        for (t in listOf("Max", "Sam", "")) assertTrue(send("all lock now", t).settings.forceLock)
    }

    @Test
    fun a_change_that_names_no_tablet_is_not_done_but_a_question_is_answered() {
        val o = send("lock now", "Max")
        assertFalse(o.settings.forceLock)
        assertTrue(o.replies.single().contains("max lock now"))
        assertTrue(send("status", "Max").replies.single().startsWith("**Max**: "))
    }

    @Test
    fun a_tablet_without_a_name_works_as_before() {
        val o = send("lock now", "")
        assertTrue(o.settings.forceLock)
        assertTrue(o.replies.single().startsWith("🔒"))
    }

    @Test
    fun names_that_read_as_commands_are_refused() {
        assertTrue(DiscordRemote.isUsableName("Max"))
        assertTrue(DiscordRemote.isUsableName(""))
        for (n in listOf("Lock", "All", "Status")) assertFalse(n, DiscordRemote.isUsableName(n))
        assertEquals("Max's tablet", DiscordRemote.cleanName("  Max's   \"tablet\" "))
        assertNull(DiscordRemote.addressed("maxine lock", "Max"))
    }

    // ---- apps

    @Test
    fun only_approved_apps_open_and_discord_changes_the_list() {
        assertEquals(setOf("com.example.puzzles"), Profiles.allowedNow(ctx))
        assertTrue(send("max allow youtube", "Max").replies.single().contains("YouTube is allowed"))
        assertEquals(setOf("com.example.puzzles", "com.example.tube"), Profiles.allowedNow(ctx))
        assertTrue(send("allowed", "Max").replies.single().contains("Puzzles, YouTube"))
        send("max block puzzles", "Max")
        assertEquals(setOf("com.example.tube"), Profiles.allowedNow(ctx))
        assertTrue(send("max block nothing like it", "Max").replies.single().contains("can't find"))
    }

    @Test
    fun the_tablets_settings_cant_be_allowed_from_discord() {
        send("max allow settings", "Max")
        send("max allow device options", "Max")
        assertEquals(setOf("com.example.puzzles"), Profiles.allowedNow(ctx))
    }

    // ---- the web filter

    @Test
    fun without_the_computer_step_the_filter_says_what_to_do() {
        val r = send("filter on", "").replies.single()
        assertTrue(r, r.contains("pm grant com.littlelock.app"))
        assertFalse(WebFilter.isOn(ctx))
    }

    @Test
    @Config(sdk = [30])
    fun the_filter_turns_on_is_put_back_and_turns_off() {
        shadowOf(ctx as android.app.Application).grantPermissions(android.Manifest.permission.WRITE_SECURE_SETTINGS)
        send("filter on", "")
        assertTrue(WebFilter.isActive(ctx))
        Settings.Global.putString(ctx.contentResolver, "private_dns_mode", "off")
        WebFilter.enforce(ctx)
        assertTrue(WebFilter.isActive(ctx))
        send("filter off", "")
        assertFalse(WebFilter.isActive(ctx) || WebFilter.isOn(ctx))
    }
}
