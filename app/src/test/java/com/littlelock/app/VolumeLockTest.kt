package com.littlelock.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class VolumeLockTest {

    private val utc = TimeZone.getTimeZone("UTC")
    private val now = 1_800_000_000_000L
    private val parent = "111"
    private fun msg(id: Long, text: String) = DiscordRemote.Msg(id.toString(), parent, false, text, now - 5_000)
    private val s = TimeLimit.Settings()

    @Test
    fun the_volume_commands_are_understood() {
        assertEquals(RemoteCommands.Command.Volume(40), RemoteCommands.parse("volume 40"))
        assertEquals(RemoteCommands.Command.Volume(40), RemoteCommands.parse("volume 40%"))
        assertEquals(RemoteCommands.Command.Volume(40), RemoteCommands.parse("Volume lock 40"))
        assertEquals(RemoteCommands.Command.Volume(40), RemoteCommands.parse("volume max 40 percent"))
        assertEquals(RemoteCommands.Command.Volume(25), RemoteCommands.parse("!vol lock at 25"))
        assertEquals(RemoteCommands.Command.Volume(0), RemoteCommands.parse("mute"))
        assertEquals(RemoteCommands.Command.Volume(null), RemoteCommands.parse("volume off"))
        assertEquals(RemoteCommands.Command.Volume(null), RemoteCommands.parse("volume unlock"))
        assertEquals(RemoteCommands.Command.Volume(null), RemoteCommands.parse("unmute"))
        assertEquals(RemoteCommands.Command.VolumeHere, RemoteCommands.parse("volume lock"))
        assertEquals(RemoteCommands.Command.VolumeHere, RemoteCommands.parse("volume lock now"))
        assertEquals(RemoteCommands.Command.VolumeShow, RemoteCommands.parse("volume"))
    }

    @Test
    fun a_wrong_volume_is_answered_with_how_to_write_it() {
        assertTrue(RemoteCommands.parse("volume 140") is RemoteCommands.Command.Invalid)
        assertTrue(RemoteCommands.parse("volume up") is RemoteCommands.Command.Invalid)
        assertTrue(RemoteCommands.parse("mute the dog") is RemoteCommands.Command.Invalid)
    }

    @Test
    fun a_volume_command_from_discord_sets_the_lock() {
        val o = DiscordRemote.handle(listOf(msg(10, "volume 40")), setOf(parent), "5", s, now, utc, volumeNow = 80)
        assertEquals(40, o.settings.volumeMax)
        assertTrue(o.replies.single().contains("turned down"))
        val off = DiscordRemote.handle(listOf(msg(11, "volume off")), setOf(parent), "10", o.settings, now, utc)
        assertEquals(VolumeLock.OFF, off.settings.volumeMax)
    }

    @Test
    fun volume_lock_holds_it_where_it_is_now() {
        val r = RemoteCommands.apply(s, RemoteCommands.Command.VolumeHere, now, utc, volumeNow = 33)
        assertEquals(33, r.settings.volumeMax)
        val unknown = RemoteCommands.apply(s, RemoteCommands.Command.VolumeHere, now, utc)
        assertEquals(VolumeLock.OFF, unknown.settings.volumeMax)
    }

    @Test
    fun the_lock_never_rounds_up_and_only_turns_the_volume_down() {
        assertEquals(6, VolumeLock.capIndex(15, 40))
        assertEquals(0, VolumeLock.capIndex(15, 0))
        assertEquals(15, VolumeLock.capIndex(15, 100))
        assertEquals(6, VolumeLock.corrected(12, 15, 40))
        assertNull(VolumeLock.corrected(3, 15, 40))                 // quieter than the lock is fine
        assertNull(VolumeLock.corrected(15, 15, VolumeLock.OFF))    // no lock
        assertEquals(0, VolumeLock.corrected(1, 15, 0))             // muted
        assertEquals(VolumeLock.OFF, VolumeLock.clean(-7))
        assertEquals(100, VolumeLock.clean(250))
    }

    @Test
    fun settings_and_help_mention_the_volume_lock() {
        assertTrue(RemoteCommands.settingsText(s.copy(volumeMax = 40)).contains("Volume lock: at most 40%"))
        assertTrue(RemoteCommands.help().contains("volume 40"))
    }
}
