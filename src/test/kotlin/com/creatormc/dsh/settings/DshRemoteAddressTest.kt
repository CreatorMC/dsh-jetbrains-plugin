package com.creatormc.dsh.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class DshRemoteAddressTest {
    @Test
    fun preservesTheMountPathAndRawPrivateSuffix() {
        val publicAddress = "HTTPS://example.com:8443/prefix%2Fmount/%3F%23/"
        val privateSuffix = "?token=example%2Bvalue&tab=a+b#route%2F%3F?view=chat"
        val address = requireNotNull(DshRemoteAddress.parse("  $publicAddress$privateSuffix  "))

        assertEquals(publicAddress, address.publicAddress)
        assertEquals(privateSuffix, address.privateSuffix)
        assertEquals(publicAddress + privateSuffix, address.uri.toString())
        assertFalse(address.toString().contains(privateSuffix))
    }

    @Test
    fun supportsOrdinaryQueryOnlyAndFragmentOnlyAddresses() {
        val publicAddress = "http://[2001:db8::1]:65535/ui"
        listOf(null, "?", "?tab=chat", "#", "#a%23b?c", "?#").forEach { suffix ->
            val text = publicAddress + suffix.orEmpty()
            val address = requireNotNull(DshRemoteAddress.parse(text))
            assertEquals(publicAddress, address.publicAddress)
            assertEquals(suffix, address.privateSuffix)
            assertEquals(text, address.uri.toString())
        }
        assertEquals("http://127.0.0.1", DshRemoteAddress.parse("http://127.0.0.1")?.publicAddress)
        assertEquals("http://localhost:1/", DshRemoteAddress.parse("http://localhost:1/")?.publicAddress)
        assertEquals("http://[::1]", DshRemoteAddress.parse("http://[::1]")?.publicAddress)
    }

    @Test
    fun rejectsNonHttpMissingHostsCredentialsAndMalformedUris() {
        listOf(
            "", "  ", "example.com", "//example.com/", "ftp://example.com/",
            "file:///tmp/dsh", "https:example.com", "https:///ui", "https://?token=example",
            "https://:443/ui", "https://alice@example.com/", "https://alice:password@example.com/",
            "https://@example.com/", "https://alice%40example.com/", "https://[not-an-ip]/",
            "https://example.com/ui space", "https://example.com/?q=%xy", "https://example.com/#a#b",
        ).forEach { assertNull("Expected invalid address: $it", DshRemoteAddress.parse(it)) }
    }

    @Test
    fun rejectsEmptyOutOfRangeOverflowingAndMalformedExplicitPorts() {
        listOf("example.com", "127.0.0.1", "[::1]").forEach { host ->
            listOf("", "0", "-1", "+443", "abc", "65536", "2147483648", "9999999999999", "٤٤٣").forEach { port ->
                val input = "https://$host:$port/ui?token=example"
                assertNull("Expected invalid port: $input", DshRemoteAddress.parse(input))
            }
        }
    }
}
