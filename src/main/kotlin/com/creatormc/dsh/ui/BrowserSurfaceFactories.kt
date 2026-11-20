package com.creatormc.dsh.ui

import com.intellij.openapi.Disposable
import com.intellij.openapi.diagnostic.Logger
import com.creatormc.dsh.settings.DshBundle
import java.awt.BorderLayout
import java.net.URI
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.SwingConstants

/** Runs the native/browser implementation and switches to a stable Swing view if it cannot start. */
internal class FallbackBrowserSurfaceFactory(
    private val primary: BrowserSurfaceFactory,
    private val fallback: BrowserSurfaceFactory = SwingFallbackBrowserSurfaceFactory,
) : BrowserSurfaceFactory {
    override fun create(parentDisposable: Disposable): BrowserSurface = try {
        primary.create(parentDisposable)
    } catch (exception: Exception) {
        LOG.warn("Could not initialize embedded browser; showing fallback", exception)
        fallback.create(parentDisposable)
    } catch (error: LinkageError) {
        LOG.warn("Embedded browser classes or native bindings are unavailable; showing fallback", error)
        fallback.create(parentDisposable)
    }

    private companion object {
        val LOG: Logger = Logger.getInstance(FallbackBrowserSurfaceFactory::class.java)
    }
}

/** Small fallback surface with no external resources or browser dependencies. */
internal object SwingFallbackBrowserSurfaceFactory : BrowserSurfaceFactory {
    val MESSAGE: String get() = DshBundle.message("browser.fallback")

    override fun create(parentDisposable: Disposable): BrowserSurface = object : BrowserSurface {
        override val component: JComponent = JPanel(BorderLayout()).apply {
            add(JLabel(MESSAGE, SwingConstants.CENTER), BorderLayout.CENTER)
        }

        override fun navigate(uri: URI) = Unit
        override fun dispose() = Unit
    }
}
