package com.littlelock.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EnforcerCompanionTest {

    private val allowed = setOf("com.example.game")

    private fun home(pkg: String, inAllowedApp: Boolean, cls: String? = null) =
        Enforcer.shouldSendHome(pkg, "com.littlelock.app", allowed, emptySet(), kidMode = true, parentUnlocked = false, inAllowedApp = inAllowedApp, className = cls)

    @Test
    fun a_games_permission_question_and_google_sign_in_are_let_through() {
        assertFalse(home("com.google.android.permissioncontroller", inAllowedApp = true))   // "Allow notifications?" on first start
        assertFalse(home("com.android.permissioncontroller", inAllowedApp = true))
        assertFalse(home("com.google.android.gms", inAllowedApp = true))                    // Google sign-in
        assertFalse(home("com.google.android.play.games", inAllowedApp = true))             // Play Games
    }

    @Test
    fun a_play_store_pop_up_over_a_game_is_let_through() {
        // Subway Surfers: the Play Store sheet that slides up as it starts
        assertFalse(home("com.android.vending", inAllowedApp = true, cls = "androidx.compose.ui.platform.ComposeView"))
        assertTrue(Enforcer.isCompanion("com.android.vending"))
    }

    @Test
    fun typing_helpers_and_our_own_overlays_never_send_the_child_home() {
        assertFalse(home("com.google.android.as", inAllowedApp = true))                     // smart text / clipboard while typing
        // LittleLock's screens are activities; its overlays and toasts are views - those must not count as "back home"
        assertTrue(Enforcer.isOwnScreen("com.littlelock.app.LauncherActivity", "com.littlelock.app"))
        assertFalse(Enforcer.isOwnScreen("android.widget.FrameLayout", "com.littlelock.app"))
        assertFalse(Enforcer.isOwnScreen("android.widget.Toast\$TN", "com.littlelock.app"))
    }

    @Test
    fun turning_the_tablet_redraws_the_taskbar_which_is_no_app_opened() {
        val app = android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION
        val system = android.view.accessibility.AccessibilityWindowInfo.TYPE_SYSTEM
        assertFalse(Enforcer.isAppWindow(system, "android.widget.FrameLayout"))              // the taskbar
        assertFalse(Enforcer.isAppWindow(null, "android.widget.FrameLayout"))                // the taskbar under LittleLock's bar
        assertTrue(Enforcer.isAppWindow(app, "com.android.quickstep.RecentsActivity"))      // Recents is still sent home
        assertTrue(Enforcer.isAppWindow(null, "com.android.launcher3.Launcher"))            // so is the other launcher
        assertTrue(Enforcer.isAppWindow(null, "com.other.game.MainActivity"))
    }

    @Test
    fun but_not_from_the_home_screen_and_never_the_play_store() {
        assertTrue(home("com.google.android.gms", inAllowedApp = false))
        assertTrue(home("com.google.android.permissioncontroller", inAllowedApp = false))
        assertTrue(home("com.android.vending", inAllowedApp = true))                        // the Play Store is a whole shop
        assertTrue(home("com.android.vending", inAllowedApp = true, cls = "com.google.android.finsky.activities.MainActivity"))
        assertTrue(home("com.android.vending", inAllowedApp = true, cls = "com.google.android.finsky.billing.acquire.LockToPortraitUiBuilderHostActivity"))
        assertTrue(home("com.android.vending", inAllowedApp = false, cls = "androidx.compose.ui.platform.ComposeView"))
        assertTrue(home("com.other.game", inAllowedApp = true))
    }
}
