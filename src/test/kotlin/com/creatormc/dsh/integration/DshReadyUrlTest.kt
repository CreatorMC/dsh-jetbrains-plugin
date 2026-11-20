package com.creatormc.dsh.integration

import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Test

class DshReadyUrlTest {
    @Test
    fun acceptsLoopbackUrlAndPreservesAuthToken() {
        val uri = URI("http://127.0.0.1:43121/?token=secret-value")
        assertEquals(uri, DshReadyUrl.parse(uri.toString()).uri)
    }

    @Test
    fun rejectsNonLoopbackOrMissingAmbiguousToken() {
        listOf(
            "http://example.com:43121/?token=x",
            "http://localhost:43121/other?token=x",
            "http://localhost:43121/?token=",
            "http://localhost:43121/?token=x&extra=y",
            "http://user@localhost:43121/?token=x",
            "http://localhost:43121/?token=x#fragment",
        ).forEach { input ->
            try {
                DshReadyUrl.parse(input)
                throw AssertionError("Expected rejection for $input")
            } catch (_: IllegalArgumentException) {
                // Expected.
            }
        }
    }
}
