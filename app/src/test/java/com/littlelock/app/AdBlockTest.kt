package com.littlelock.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AdBlockTest {

    @Test
    fun ads_are_blocked_by_default_through_adguards_family_filter() {
        val ctx = TestApps.context
        assertTrue(WebFilter.blocksAds(ctx))
        assertEquals(WebFilter.ADS_HOST, WebFilter.host(ctx))
        assertTrue(WebFilter.setBlockAds(ctx, false))          // filter off: just remembered
        assertFalse(WebFilter.blocksAds(ctx))
        assertEquals(WebFilter.HOST, WebFilter.host(ctx))      // back to CleanBrowsing's family filter
    }

    @Test
    fun discord_ads_commands() {
        assertEquals(RemoteCommands.Command.Ads(true), RemoteCommands.parse("ads on"))
        assertEquals(RemoteCommands.Command.Ads(false), RemoteCommands.parse("ads off"))
        assertEquals(RemoteCommands.Command.Ads(null), RemoteCommands.parse("ads"))
        assertNull(RemoteCommands.parse("ads are annoying"))   // chat
        assertTrue(RemoteCommands.isQuestion(RemoteCommands.Command.Ads(null)))
        assertFalse(RemoteCommands.isQuestion(RemoteCommands.Command.Ads(true)))
    }
}
