package com.littlelock.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavBarTest {

    private val w = 1920
    private val h = 1200

    @Test
    fun it_covers_the_taskbar_even_when_it_grows() {
        val taskbar = NavBar.Box(0, h - 120, w, h)                    // taskbar showing apps: 120 px tall
        assertEquals(120, NavBar.coverHeight(listOf(taskbar), w, h, 72, 72, 96))
        // plain buttons only: the larger of the reported inset, the usual bar and the minimum
        assertEquals(96, NavBar.coverHeight(emptyList(), w, h, 72, 72, 96))
        assertEquals(110, NavBar.coverHeight(emptyList(), w, h, 110, 72, 96))
    }

    @Test
    fun windows_that_are_not_a_bottom_bar_are_ignored() {
        val dialog = NavBar.Box(400, 300, 1500, h)                    // tall: a dialog, not a bar
        val narrow = NavBar.Box(0, h - 150, 100, h)                   // a tiny corner window
        val notAtBottom = NavBar.Box(0, 0, w, 60)                     // the status bar
        assertEquals(96, NavBar.coverHeight(listOf(dialog, narrow, notAtBottom), w, h, 0, 72, 96))
    }

    @Test
    fun the_floating_taskbar_is_covered_too() {
        // Android 14: hovers 30 px above the edge, only the middle of the screen wide
        val floating = NavBar.Box(600, h - 170, 1320, h - 30)
        assertEquals(170, NavBar.coverHeight(listOf(floating), w, h, 72, 72, 96))
    }

    @Test
    fun the_bar_never_shrinks_on_the_same_screen() {
        assertEquals(170, NavBar.keepTallest(170, 96, sameScreen = true))      // the taskbar went out of the list under the bar
        assertEquals(200, NavBar.keepTallest(170, 200, sameScreen = true))
        assertEquals(96, NavBar.keepTallest(170, 96, sameScreen = false))     // turned or folded: start over
    }

    @Test
    fun never_more_than_a_quarter_of_the_screen() {
        assertEquals(h / 4, NavBar.coverHeight(emptyList(), w, h, 900, 72, 96))
    }

    @Test
    fun hidden_while_a_full_screen_app_hides_the_systems_own_bar() {
        assertTrue(NavBar.showBar(true, systemBarShown = false, ownScreen = true))   // LittleLock's home: always there
        assertTrue(NavBar.showBar(true, systemBarShown = true))
        assertFalse(NavBar.showBar(true, systemBarShown = false))       // Fortnite: nothing to cover, the play button stays free
        assertFalse(NavBar.showBar(false, systemBarShown = true))
    }

    @Test
    fun only_in_kid_mode_with_the_parent_out_and_the_option_on() {
        assertTrue(NavBar.wanted(true, true, false))
        assertFalse(NavBar.wanted(false, true, false))
        assertFalse(NavBar.wanted(true, false, false))
        assertFalse(NavBar.wanted(true, true, true))
    }
}
