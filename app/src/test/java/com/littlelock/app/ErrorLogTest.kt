package com.littlelock.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
class ErrorLogTest {

    @Test
    fun problems_are_kept_and_listed_by_log() {
        val ctx = TestApps.context
        assertEquals("", ErrorLog.text(ErrorLog.read(ctx)))
        repeat(12) { ErrorLog.add(ctx, "discord: a check was stuck for 90 seconds - started over", it * 1000L) }
        assertEquals(10, ErrorLog.read(ctx).size)
        val t = ErrorLog.text(ErrorLog.read(ctx), TimeZone.getTimeZone("UTC"))
        assertTrue(t, t.contains("Problems lately") && t.contains("stuck for 90 seconds"))
    }
}
