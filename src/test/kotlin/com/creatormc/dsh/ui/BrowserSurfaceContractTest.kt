package com.creatormc.dsh.ui

import com.intellij.openapi.Disposable
import java.net.URI
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.SwingConstants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserSurfaceContractTest {
    private fun fakeSurface() = object : BrowserSurface {
        override val component = JPanel()
        override fun navigate(uri: URI) = Unit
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
    fun swingFallbackIsSafeWithoutJcef() {
        val surface = SwingFallbackBrowserSurfaceFactory.create(Disposable {})
        assertTrue(surface.component is JPanel)
        val panel = surface.component as JPanel
        val label = panel.components.single() as JLabel
        assertEquals(SwingFallbackBrowserSurfaceFactory.MESSAGE, label.text)
        assertEquals(SwingConstants.CENTER, label.horizontalAlignment)
        surface.navigate(URI("http://127.0.0.1:8080"))
        surface.dispose()
    }

    @Test
    fun browserSurfaceFactoryCanBeStubbedWithoutJcef() {
        var navigatedTo: URI? = null
        var disposed = false
        val fake = object : BrowserSurface {
            override val component = JPanel()
            override fun navigate(uri: URI) {
                navigatedTo = uri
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
