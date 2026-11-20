package com.creatormc.dsh.integration

import java.net.URI
import java.net.URISyntaxException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test

class DshEndpointTest {
    @Test
    fun acceptsOnlyCanonicalLoopbackAuthoritiesAndHttpSchemes() {
        listOf(
            "http://localhost:43121/app/",
            "HTTPS://LOCALHOST",
            "https://127.0.0.1:65535/",
            "http://[::1]:43121/harness",
        ).forEach { input ->
            assertEquals(URI(input), DshEndpoint.from(URI(input)).uri)
        }
    }

    @Test
    fun rejectsNonLoopbackAndAmbiguousAuthorities() {
        listOf(
            "http://example.com",
            "http://localhost.evil",
            "http://localhost.",
            "http://127.1",
            "http://2130706433",
            "http://0x7f000001",
            "http://[::ffff:127.0.0.1]",
            "http://[0:0:0:0:0:0:0:1]",
            "http://local%68ost",
            "http://[::1]evil",
        ).forEach(::assertRejected)
    }

    @Test
    fun rejectsUnsafeSchemesAndUriComponents() {
        listOf(
            "file://localhost/tmp/page",
            "javascript:alert(1)",
            "/relative/path",
            "http://user@localhost",
            "http://localhost?",
            "http://localhost#",
            "http://localhost/a/../b",
            "http://localhost/%2e%2e/admin",
            "http://localhost/a%2fb",
            "http://localhost/a%5cb",
            "http://localhost/%252e%252e",
        ).forEach(::assertRejected)
    }

    @Test
    fun rejectsInvalidOrAmbiguousPorts() {
        listOf(
            "http://localhost:",
            "http://localhost:0",
            "http://localhost:65536",
            "http://localhost:abc",
            "http://localhost:043121",
        ).forEach(::assertRejected)
    }

    @Test
    fun providerMayRemainUnconfigured() {
        val provider = DshEndpointProvider { null }
        assertNull(provider.endpoint())

        val configured = DshEndpointProvider { DshEndpoint.from(URI("http://127.0.0.1:43121")) }
        assertEquals(URI("http://127.0.0.1:43121"), configured.endpoint()!!.uri)
    }

    private fun assertRejected(input: String) {
        try {
            DshEndpoint.from(URI(input))
            fail("Expected endpoint to be rejected: $input")
        } catch (_: IllegalArgumentException) {
            // Expected: unsafe or unsupported endpoint.
        } catch (_: URISyntaxException) {
            // Malformed URI syntax must not be accepted either.
        }
    }
}
