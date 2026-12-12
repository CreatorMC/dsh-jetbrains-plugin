package com.creatormc.dsh.ui

import java.net.URI
import javax.swing.SwingUtilities
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserInitialNavigationTest {
    @Test
    fun waitsForCreationAndLoadsTheFullUriOnlyOnceOnEdt() {
        val harness = Harness()
        SwingUtilities.invokeAndWait {
            harness.navigate(ENTRY)
            harness.navigate(OTHER)
            assertFalse(harness.navigation.isReady)
            assertTrue(harness.loaded.isEmpty())

            harness.navigation.onCreated()
            harness.navigation.onCreated()
            assertTrue(harness.navigation.isReady)
            // 生命周期回调不得直接加载，即使回调恰好在 EDT 上。
            assertTrue(harness.loaded.isEmpty())
        }
        flushEdt()
        harness.navigate(OTHER)
        flushEdt()
        assertEquals(listOf(ENTRY), harness.loaded)
        assertTrue(harness.results.isEmpty())
    }

    @Test
    fun creationBeforeNavigationAllowsLoadingFromABackgroundThread() {
        val harness = Harness()
        harness.navigation.onCreated()
        assertTrue(harness.navigation.isReady)
        harness.navigate(ENTRY)
        harness.navigation.onCreated()
        flushEdt()
        assertEquals(listOf(ENTRY), harness.loaded)
    }

    @Test
    fun navigationOnEdtLoadsImmediatelyIfAlreadyCreated() {
        val harness = Harness()
        harness.navigation.onCreated()
        SwingUtilities.invokeAndWait {
            harness.navigate(ENTRY)
            assertEquals(listOf(ENTRY), harness.loaded)
        }
    }

    @Test
    fun disposalCancelsWaitingAndQueuedNavigationAndIgnoresLateCreation() {
        for (created in listOf(false, true)) {
            val harness = Harness()
            SwingUtilities.invokeAndWait {
                harness.navigate(ENTRY)
                if (created) harness.navigation.onCreated()
                assertTrue(harness.navigation.dispose())
                assertFalse(harness.navigation.dispose())
            }
            harness.navigation.onCreated()
            harness.navigation.onClosed()
            harness.navigate(OTHER)
            flushEdt()
            assertFalse(harness.navigation.isReady)
            assertTrue(harness.loaded.isEmpty())
            assertTrue(harness.results.isEmpty())
        }
    }

    @Test
    fun nativeCloseCancelsQueuedLoadAndReportsUnavailableOnlyOnce() {
        val harness = Harness()
        SwingUtilities.invokeAndWait {
            harness.navigate(ENTRY)
            harness.navigation.onCreated()
            harness.navigation.onClosed()
            harness.navigation.onClosed()
            harness.navigation.onCreated()
            assertFalse(harness.navigation.isReady)
        }
        flushEdt()
        assertTrue(harness.loaded.isEmpty())
        assertEquals(listOf(BrowserLoadResult.Unavailable), harness.results)
    }

    @Test
    fun navigationAfterNativeCloseReportsUnavailableWithoutLoading() {
        val harness = Harness()
        harness.navigation.onClosed()
        harness.navigation.onCreated()
        harness.navigate(ENTRY)
        flushEdt()
        assertFalse(harness.navigation.isReady)
        assertTrue(harness.loaded.isEmpty())
        assertEquals(listOf(BrowserLoadResult.Unavailable), harness.results)
    }

    @Test
    fun disposalSuppressesAnAlreadyQueuedCloseResult() {
        val harness = Harness()
        SwingUtilities.invokeAndWait {
            harness.navigate(ENTRY)
            harness.navigation.onClosed()
            harness.navigation.dispose()
        }
        flushEdt()
        assertTrue(harness.loaded.isEmpty())
        assertTrue(harness.results.isEmpty())
    }

    @Test
    fun handlesExceptionsAndMissingNativeBindingsAsUnavailable() {
        for (failure in listOf(IllegalStateException("closed"), UnsatisfiedLinkError("unavailable"))) {
            val harness = Harness { throw failure }
            harness.navigate(ENTRY)
            harness.navigation.onCreated()
            flushEdt()
            flushEdt() // The failure result is queued separately from the load.
            assertEquals(listOf(ENTRY), harness.loaded)
            assertEquals(listOf(BrowserLoadResult.Unavailable), harness.results)
        }
    }

    @Test
    fun localNavigationAlsoLoadsOnlyOnceWithoutAResultCallback() {
        val harness = Harness()
        harness.navigation.navigate(ENTRY, null)
        harness.navigate(OTHER)
        harness.navigation.onCreated()
        flushEdt()
        assertEquals(listOf(ENTRY), harness.loaded)
        assertTrue(harness.results.isEmpty())
    }

    private class Harness(loadUri: (URI) -> Unit = {}) {
        val loaded = mutableListOf<URI>()
        val results = mutableListOf<BrowserLoadResult>()
        val navigation = BrowserInitialNavigation(BrowserLoadObserver()) { uri ->
            assertTrue(SwingUtilities.isEventDispatchThread())
            loaded.add(uri)
            loadUri(uri)
        }

        fun navigate(uri: URI) = navigation.navigate(uri) {
            assertTrue(SwingUtilities.isEventDispatchThread())
            results.add(it)
        }
    }

    private fun flushEdt() = SwingUtilities.invokeAndWait { }

    private companion object {
        val ENTRY = URI("https://example.invalid/?token=test-placeholder#chat")
        val OTHER = URI("https://example.invalid/other")
    }
}
