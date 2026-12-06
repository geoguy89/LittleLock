package com.littlelock.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppClearerTest {

    @Test
    fun an_app_cards_own_close_action_is_recognised() {
        assertTrue(AppClearer.isCloseLabel("Close"))
        assertTrue(AppClearer.isCloseLabel(" Dismiss "))
        assertTrue(AppClearer.isCloseLabel("Remove from recents"))
        assertFalse(AppClearer.isCloseLabel("App info"))
        assertFalse(AppClearer.isCloseLabel(null))
    }

    @Test
    fun recents_clear_all_is_found_by_its_words_or_its_id() {
        assertTrue(AppClearer.isClearAll("Clear all", null, null))
        assertTrue(AppClearer.isClearAll(" CLEAR ALL ", null, null))
        assertTrue(AppClearer.isClearAll(null, "Close all", null))
        assertTrue(AppClearer.isClearAll(null, null, "com.android.launcher3:id/clear_all"))
        assertFalse(AppClearer.isClearAll("Clear all history", null, null))      // not a browser's button, say
        assertFalse(AppClearer.isClearAll("YouTube Kids", null, "com.android.launcher3:id/snapshot"))
        assertFalse(AppClearer.isClearAll(null, null, null))
    }
}
