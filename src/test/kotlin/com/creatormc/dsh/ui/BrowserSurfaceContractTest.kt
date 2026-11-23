package com.creatormc.dsh.ui

import com.intellij.openapi.Disposable
import com.intellij.openapi.util.Disposer
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBPanel
import java.net.URI
import javax.swing.JPanel
import javax.swing.SwingConstants
import javax.swing.SwingUtilities
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserSurfaceContractTest {
    private fun fakeSurface() = object : BrowserSurface {
        override val component = JPanel()
        override fun navigate(uri: URI, onResult: ((BrowserLoadResult) -> Unit)?) = Unit
        override fun tryInsertDraftText(text: String, onResult: (BrowserTextInsertionResult) -> Unit) =
            onResult(BrowserTextInsertionResult.NotInserted)
        override fun dispose() = Unit
    }

    @Test
    fun fallbackFactoryReturnsPrimarySurfaceWithoutCallingFallback() {
        val parent = Disposable {}
        var receivedParent: Disposable? = null
        var fallbackCalled = false
        val primarySurface = fakeSurface()
        val factory = FallbackBrowserSurfaceFactory(
            primary = BrowserSurfaceFactory { actualParent ->
                receivedParent = actualParent
                primarySurface
            },
            fallback = BrowserSurfaceFactory {
                fallbackCalled = true
                fakeSurface()
            },
        )

        val result = factory.create(parent)

        assertTrue(result === primarySurface)
        assertTrue(receivedParent === parent)
        assertTrue(!fallbackCalled)
    }

    @Test
    fun fallbackFactoryHandlesExceptionsAndLinkageErrors() {
        val parent = Disposable {}
        var fallbackCalls = 0
        var receivedParent: Disposable? = null
        val fallbackSurface = fakeSurface()
        val fallback = BrowserSurfaceFactory { actualParent ->
            fallbackCalls++
            receivedParent = actualParent
            fallbackSurface
        }

        val fromException = FallbackBrowserSurfaceFactory(
            primary = BrowserSurfaceFactory { throw IllegalStateException("native initialization failed") },
            fallback = fallback,
        ).create(parent)
        assertTrue(fromException === fallbackSurface)

        val fromLinkageError = FallbackBrowserSurfaceFactory(
            primary = BrowserSurfaceFactory { throw UnsatisfiedLinkError("native library unavailable") },
            fallback = fallback,
        ).create(parent)
        assertTrue(fromLinkageError === fallbackSurface)
        assertEquals(2, fallbackCalls)
        assertTrue(receivedParent === parent)
    }

    @Test
    fun swingFallbackNeverClaimsInsertionAndCompletesOnEdt() {
        SwingUtilities.invokeAndWait {
            val lifetime = Disposer.newDisposable()
            try {
                val surface = SwingFallbackBrowserSurfaceFactory.create(lifetime)
                val results = mutableListOf<BrowserTextInsertionResult>()
                surface.tryInsertDraftText("@src/main.kt ") {
                    assertTrue(SwingUtilities.isEventDispatchThread())
                    results.add(it)
                }
                assertEquals(listOf(BrowserTextInsertionResult.NotInserted), results)
            } finally {
                Disposer.dispose(lifetime)
            }
        }
    }

    @Test
    fun swingFallbackIsSafeWithoutJcef() {
        SwingUtilities.invokeAndWait {
            val lifetime = Disposer.newDisposable()
            try {
                val surface = SwingFallbackBrowserSurfaceFactory.create(lifetime)
                val panel = surface.component as JBPanel<*>
                val label = panel.components.single() as JBLabel
                assertEquals(SwingFallbackBrowserSurfaceFactory.MESSAGE, label.text)
                assertEquals(SwingConstants.CENTER, label.horizontalAlignment)

                val results = mutableListOf<BrowserLoadResult>()
                val uri = URI("https://example.invalid/harness")
                surface.navigate(uri, results::add)
                surface.navigate(uri, results::add)
                assertEquals(listOf(BrowserLoadResult.Unavailable), results)
            } finally {
                Disposer.dispose(lifetime)
            }
        }
    }

    @Test
    fun fallbackDoesNotReportAfterParentDisposal() {
        SwingUtilities.invokeAndWait {
            val lifetime = Disposer.newDisposable()
            val surface = SwingFallbackBrowserSurfaceFactory.create(lifetime)
            Disposer.dispose(lifetime)
            surface.navigate(URI("https://example.invalid/harness")) {
                throw AssertionError("A disposed surface must not report a result")
            }
        }
    }

    @Test
    fun browserSurfaceFactoryCanBeStubbedWithoutJcef() {
        var navigatedTo: URI? = null
        var disposed = false
        val fake = object : BrowserSurface {
            override val component = JPanel()
            override fun navigate(uri: URI, onResult: ((BrowserLoadResult) -> Unit)?) {
                navigatedTo = uri
            }
            override fun tryInsertDraftText(text: String, onResult: (BrowserTextInsertionResult) -> Unit) {
                onResult(BrowserTextInsertionResult.NotInserted)
            }
            override fun dispose() {
                disposed = true
            }
        }
        val factory = BrowserSurfaceFactory { _: Disposable -> fake }

        val surface = factory.create(Disposable {})
        surface.navigate(URI("http://127.0.0.1:8080"))
        surface.dispose()

        assertTrue(surface === fake)
        assertEquals(URI("http://127.0.0.1:8080"), navigatedTo)
        assertTrue(disposed)
    }
}
