package com.creatormc.dsh.ui

import java.awt.AWTError
import java.awt.HeadlessException
import java.io.IOException
import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DshExternalBrowserTest {
    private val entry = URI("https://example.invalid/dsh%2Fmount/?token=test%2Bvalue#route%2Fone")

    @Test
    fun handsOriginalEntryToBrowserOnceWithoutRebuildingIt() {
        val received = mutableListOf<URI>()
        assertTrue(tryBrowseDshUri(entry) { received.add(it) })
        assertSame(entry, received.single())
    }

    @Test
    fun missingDesktopOrBrowseSupportReportsFailure() {
        val failures = listOf(
            HeadlessException(), UnsupportedOperationException(), UnsatisfiedLinkError(), AWTError("No display"),
        )
        for (failure in failures) assertFalse(tryBrowseDshUri(entry) { throw failure })
    }

    @Test
    fun nativeFailureContainingPrivateEntryIsNotPropagatedOrRetried() {
        var attempts = 0
        assertFalse(tryBrowseDshUri(entry) {
            attempts++
            throw IOException("Failed to browse $it")
        })
        assertEquals(1, attempts)
    }
}
