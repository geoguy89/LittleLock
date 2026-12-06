package com.littlelock.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class VisitorTest {

    private val context get() = TestApps.context

    @Test
    fun visitor_wifi_is_on_until_the_parent_turns_it_off() {
        assertTrue(Visitor.isOn(context))
        Visitor.setOn(context, false)
        assertFalse(Visitor.isOn(context))
    }

    @Test
    fun only_androids_save_network_window_is_let_through_and_only_for_a_while() {
        val now = 1_000_000L
        assertFalse(Visitor.allows("com.android.settings", "com.android.settings.wifi.addappnetworks.AddAppNetworksActivity", now))
        Visitor.allowDialog("com.android.settings", now)
        assertTrue(Visitor.allows("com.android.settings", "com.android.settings.wifi.addappnetworks.AddAppNetworksActivity", now + 1000))
        assertTrue(Visitor.allows("com.android.settings", "android.widget.FrameLayout", now + 1000))
        assertFalse(Visitor.allows("com.android.settings", "com.android.settings.SubSettings", now + 1000))   // the rest of Settings
        assertFalse(Visitor.allows("com.android.settings", "com.android.settings.Settings", now + 1000))
        assertFalse(Visitor.allows("com.evil.app", "android.widget.FrameLayout", now + 1000))
        assertFalse(Visitor.allows("com.android.settings", null, now + Visitor.DIALOG_MS))                      // time is up
        Visitor.endDialog()
        assertFalse(Visitor.allows("com.android.settings", null, now + 1000))
    }

    @Test
    fun what_is_typed_is_checked_first() {
        assertEquals(Visitor.Problem.NO_NAME, Visitor.problem(" ", "password1"))
        assertEquals(Visitor.Problem.BAD_PASSWORD, Visitor.problem("Smiths", "short"))
        assertEquals(Visitor.Problem.NAME_TOO_LONG, Visitor.problem("x".repeat(33), ""))
        assertNull(Visitor.problem("Smiths", ""))                  // an open network
        assertNull(Visitor.problem("Smiths", "correct horse"))
    }
}
