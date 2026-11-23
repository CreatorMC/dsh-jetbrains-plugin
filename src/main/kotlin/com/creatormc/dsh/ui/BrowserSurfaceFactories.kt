package com.creatormc.dsh.ui

import com.creatormc.dsh.settings.DshBundle
import com.intellij.openapi.Disposable
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.util.Disposer
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBPanel
import java.awt.BorderLayout
import java.net.URI
import javax.swing.JComponent
import javax.swing.SwingConstants
import javax.swing.SwingUtilities

/** Runs the native/browser implementation and switches to a stable Swing view if it cannot start. */
internal class FallbackBrowserSurfaceFactory(
    private val primary: BrowserSurfaceFactory,
    private val fallback: BrowserSurfaceFactory = SwingFallbackBrowserSurfaceFactory,
) : BrowserSurfaceFactory {
    override fun create(parentDisposable: Disposable): BrowserSurface = try {
        primary.create(parentDisposable)
    } catch (_: Exception) {
        LOG.warn("Could not initialize embedded browser; showing fallback")
        fallback.create(parentDisposable)
    } catch (_: LinkageError) {
        LOG.warn("Embedded browser classes or native bindings are unavailable; showing fallback")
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
        private val load = BrowserLoadObserver()
        override val component: JComponent = JBPanel<JBPanel<*>>(BorderLayout()).apply {
            add(JBLabel(MESSAGE, SwingConstants.CENTER), BorderLayout.CENTER)
        }

        override fun navigate(uri: URI, onResult: ((BrowserLoadResult) -> Unit)?) {
            if (load.start(onResult)) load.report(BrowserLoadResult.Unavailable, allowSynchronous = true)
        }

        override fun tryInsertDraftText(text: String, onResult: (BrowserTextInsertionResult) -> Unit) {
            if (SwingUtilities.isEventDispatchThread()) onResult(BrowserTextInsertionResult.NotInserted)
            else SwingUtilities.invokeLater { onResult(BrowserTextInsertionResult.NotInserted) }
        }

        override fun dispose() {
            load.dispose()
        }
    }.also { Disposer.register(parentDisposable, it) }
}
