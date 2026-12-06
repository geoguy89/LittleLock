package com.littlelock.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BrightnessTest {

    @Test
    fun the_slider_runs_from_dim_to_full_on_a_curve() {
        assertEquals(1, Brightness.toLevel(0))                   // never fully black
        assertEquals(255, Brightness.toLevel(100))
        assertTrue(Brightness.toLevel(50) in 40..70)             // halfway looks half as bright, not 128
        for (p in listOf(10, 30, 50, 80)) assertTrue(kotlin.math.abs(Brightness.toPercent(Brightness.toLevel(p)) - p) <= 2)
    }
}
