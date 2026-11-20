package com.creatormc.dsh.ui

import javax.swing.SwingUtilities
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserLoadObserverTest {
    @Test
    fun waitsForSuccessfulMainFrameAfterTokenRedirectAndReportsOnlyOnce() {
        val load = BrowserLoadObserver()
        val results = mutableListOf<BrowserLoadResult>()
        load.start {
            assertTrue(SwingUtilities.isEventDispatchThread())
            results.add(it)
        }

        load.onLoadEnd(true, "about:blank", 200)
        load.onLoadEnd(false, LANDING_PAGE, 200)
        load.onLoadEnd(false, LANDING_PAGE, 404)
        load.onLoadError(false, LANDING_PAGE, isAborted = false)
        load.onHttpResponse(TOKEN_ENTRY, 302)
        load.onLoadEnd(true, TOKEN_ENTRY, 302)
        load.onLoadError(true, TOKEN_ENTRY, isAborted = true)
        load.onLoadEnd(true, TOKEN_ENTRY, 0)
        flushEdt()
        assertTrue(results.isEmpty())

        load.onLoadEnd(true, LANDING_PAGE, 200)
        load.onLoadError(true, LANDING_PAGE, isAborted = false)
        load.onLoadEnd(true, LANDING_PAGE, 200)
        flushEdt()
        assertEquals(listOf(BrowserLoadResult.Loaded), results)
    }

    @Test
    fun reportsHttpFailureInsteadOfSuccessOnAReplacementPage() {
        for (status in listOf(401, 404, 503)) {
            val load = BrowserLoadObserver()
            val results = mutableListOf<BrowserLoadResult>()
            load.start { results.add(it) }
            load.onLoadEnd(true, LANDING_PAGE, status)
            load.onLoadError(true, LANDING_PAGE, isAborted = false)
            load.onLoadEnd(true, "chrome-error://chromewebdata/", 200)
            flushEdt()
            assertEquals(listOf(BrowserLoadResult.HttpError(status)), results)
        }
    }

    @Test
    fun reportsHttpFailureFromNavigationResponseWithoutWaitingForAnErrorDocument() {
        val load = BrowserLoadObserver()
        val results = mutableListOf<BrowserLoadResult>()
        load.start { results.add(it) }
        load.onHttpResponse(LANDING_PAGE, 200)
        flushEdt()
        assertTrue(results.isEmpty())

        load.onHttpResponse(LANDING_PAGE, 404)
        load.onLoadError(true, LANDING_PAGE, isAborted = false)
        flushEdt()
        assertEquals(listOf(BrowserLoadResult.HttpError(404)), results)
    }

    @Test
    fun reportsNetworkFailureOnEdtEvenBeforeFrameHasCommittedTheRequestedUrl() {
        val load = BrowserLoadObserver()
        val results = mutableListOf<BrowserLoadResult>()
        load.start {
            assertTrue(SwingUtilities.isEventDispatchThread())
            results.add(it)
        }
        load.onLoadError(true, TOKEN_ENTRY, isAborted = false)
        flushEdt()
        assertEquals(listOf(BrowserLoadResult.NetworkError), results)
    }

    @Test
    fun disposalSuppressesAlreadyQueuedAndLateResults() {
        val load = BrowserLoadObserver()
        val results = mutableListOf<BrowserLoadResult>()
        SwingUtilities.invokeAndWait {
            load.start { results.add(it) }
            load.onLoadEnd(true, LANDING_PAGE, 200)
            load.dispose()
        }
        load.onLoadError(true, LANDING_PAGE, isAborted = false)
        flushEdt()
        assertTrue(results.isEmpty())
    }

    private fun flushEdt() = SwingUtilities.invokeAndWait { }

    private companion object {
        const val TOKEN_ENTRY = "https://example.invalid/?token=test-placeholder"
        const val LANDING_PAGE = "https://example.invalid/app/"
    }
}
