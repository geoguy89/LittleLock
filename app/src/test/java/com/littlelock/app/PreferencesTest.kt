package com.littlelock.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PreferencesTest {

    private val context get() = TestApps.context

    @Test
    fun the_pin_is_stored_hashed_never_in_plain_text() {
        assertFalse(Preferences.isPinSet(context))
        Preferences.setPin(context, "4821")
        assertTrue(Preferences.isPinSet(context))
        assertTrue(Preferences.verifyPin(context, "4821"))
        assertFalse(Preferences.verifyPin(context, "1111"))
        val stored = Preferences.getPrefs(context).all.values.joinToString(" ")
        assertFalse("the PIN itself must not be saved", stored.contains("4821"))
    }

    @Test
    fun a_plain_pin_from_an_older_version_still_works_and_gets_hashed() {
        Preferences.getPrefs(context).edit().putString("pin", "2468").putBoolean("pin_set", true).commit()
        assertTrue(Preferences.isPinSet(context))
        assertTrue(Preferences.verifyPin(context, "2468"))
        assertFalse(Preferences.getPrefs(context).contains("pin"))
        assertTrue(Preferences.verifyPin(context, "2468"))
    }

    @Test
    fun the_pin_guard_is_saved_and_read_back() {
        val c = PinGuard.Clock(1_000_000L, 5_000L, 1)
        val bed = TimeLimit.State(true, TimeLimit.Why.BEDTIME, 0L, 0L, 9_000_000L)
        val s = (1..6).fold(PinGuard.State()) { a, _ -> PinGuard.wrong(a, c, bed).first }
        PinGuard.save(context, s)
        assertEquals(s, PinGuard.load(context))
        assertEquals(PinGuard.State(), PinGuard.parse("not json"))
    }

    @Test
    fun the_parents_pin_or_a_new_pin_clears_wrong_pin_lockouts() {
        Preferences.setPin(context, "4821")
        val c = PinGuard.Clock(1_000_000L, 5_000L, 1)
        val open = TimeLimit.State(false, TimeLimit.Why.OPEN, 0L, 0L)
        PinGuard.update(context) { s -> (1..PinGuard.PER_ROUND).fold(s) { a, _ -> PinGuard.wrong(a, c, open).first } }
        assertTrue(PinGuard.lockoutRemaining(PinGuard.load(context), c) > 0)
        Preferences.resetFailedPins(context)
        assertEquals(0L, PinGuard.lockoutRemaining(PinGuard.load(context), c))
        assertEquals(PinGuard.PER_ROUND, PinGuard.load(context).tries.size)      // the list stays for the summary
    }

    @Test
    fun allowed_apps_and_kid_mode_are_remembered() {
        assertTrue(Profiles.allowedNow(context).isEmpty())
        assertTrue("kid mode is on by default", Preferences.isKidMode(context))
        Profiles.update(context, Profiles.MAIN) { it.copy(allowed = setOf("a.b", "c.d")) }
        Preferences.setKidMode(context, false)
        assertEquals(setOf("a.b", "c.d"), Profiles.allowedNow(context))
        assertFalse(Preferences.isKidMode(context))
    }

    @Test
    fun the_webhook_url_is_remembered_and_can_be_cleared() {
        Preferences.setWebhookUrl(context, "https://discord.com/api/webhooks/1/abc")
        assertEquals("https://discord.com/api/webhooks/1/abc", Preferences.getWebhookUrl(context))
        Preferences.setWebhookUrl(context, null)
        assertEquals(null, Preferences.getWebhookUrl(context))
    }
}
