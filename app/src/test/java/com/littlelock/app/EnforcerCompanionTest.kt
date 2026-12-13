package com.littlelock.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EnforcerCompanionTest {

    private val allowed = setOf("com.example.game")

    private fun home(pkg: String, inAllowedApp: Boolean) =
        Enforcer.shouldSendHome(pkg, "com.littlelock.app", allowed, emptySet(), kidMode = true, parentUnlocked = false, inAllowedApp = inAllowedApp)

    @Test
    fun a_games_permission_question_and_google_sign_in_are_let_through() {
        assertFalse(home("com.google.android.permissioncontroller", inAllowedApp = true))   // "Allow notifications?" on first start
        assertFalse(home("com.android.permissioncontroller", inAllowedApp = true))
        assertFalse(home("com.google.android.gms", inAllowedApp = true))                    // Google sign-in
        assertFalse(home("com.google.android.play.games", inAllowedApp = true))             // Play Games
    }

    @Test
    fun but_not_from_the_home_screen_and_never_the_play_store() {
        assertTrue(home("com.google.android.gms", inAllowedApp = false))
        assertTrue(home("com.google.android.permissioncontroller", inAllowedApp = false))
        assertTrue(home("com.android.vending", inAllowedApp = true))                        // the Play Store is a whole shop
        assertTrue(home("com.other.game", inAllowedApp = true))
    }
}
