package com.littlelock.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import android.provider.Settings

@RunWith(RobolectricTestRunner::class)
class A11yGuardTest {

    private val ours = setOf("com.littlelock.app/com.littlelock.app.AccessibilityMonitorService", "com.littlelock.app/.AccessibilityMonitorService")

    @Test
    fun the_settings_list_is_edited_without_touching_other_services() {
        val other = "com.other/.Reader"
        assertFalse(A11yGuard.isListed(other, ours))
        assertEquals("$other:com.littlelock.app/.AccessibilityMonitorService", A11yGuard.withEntry(other, "com.littlelock.app/.AccessibilityMonitorService", ours))
        assertEquals("com.littlelock.app/.AccessibilityMonitorService", A11yGuard.withEntry(null, "com.littlelock.app/.AccessibilityMonitorService", ours))
        assertEquals(other, A11yGuard.withoutEntry("com.littlelock.app/.AccessibilityMonitorService:$other", ours))
        assertTrue(A11yGuard.isListed("$other:com.littlelock.app/com.littlelock.app.AccessibilityMonitorService", ours))
    }

    @Test
    fun with_the_permission_it_switches_itself_back_on_and_leaves_the_shortcuts() {
        val ctx = TestApps.context
        Preferences.setKidMode(ctx, true)
        assertFalse(A11yGuard.repair(ctx))                            // no permission yet: nothing it can do
        shadowOf(ctx as android.app.Application).grantPermissions(android.Manifest.permission.WRITE_SECURE_SETTINGS)
        Settings.Secure.putString(ctx.contentResolver, "accessibility_shortcut_target_service", "com.littlelock.nx/com.littlelock.app.AccessibilityMonitorService")
        A11yGuard.check(ctx, "in a test")
        assertTrue(A11yGuard.isEnabled(ctx))
        assertEquals("", Settings.Secure.getString(ctx.contentResolver, "accessibility_shortcut_target_service"))
        assertFalse(A11yGuard.repair(ctx))                            // already on: nothing to do
    }
}
