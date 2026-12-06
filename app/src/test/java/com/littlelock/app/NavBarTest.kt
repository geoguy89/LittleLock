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
        val narrow = NavBar.Box(0, h - 150, 300, h)                   // a small corner window
        val notAtBottom = NavBar.Box(0, 0, w, 60)                     // the status bar
        assertEquals(96, NavBar.coverHeight(listOf(dialog, narrow, notAtBottom), w, h, 0, 72, 96))
    }

    @Test
    fun never_more_than_a_fifth_of_the_screen() {
        assertEquals(h / 5, NavBar.coverHeight(emptyList(), w, h, 900, 72, 96))
    }

    @Test
    fun only_in_kid_mode_with_the_parent_out_and_the_option_on() {
        assertTrue(NavBar.wanted(true, true, false))
        assertFalse(NavBar.wanted(false, true, false))
        assertFalse(NavBar.wanted(true, false, false))
        assertFalse(NavBar.wanted(true, true, true))
    }
}
