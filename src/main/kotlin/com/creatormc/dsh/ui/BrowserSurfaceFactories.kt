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

/** 优先使用原生浏览器；若无法启动，则改用纯 Swing 视图。 */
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

/** 轻量备用视图，不依赖外部资源或浏览器。 */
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

        override fun dispose() {
            load.dispose()
        }
    }.also { Disposer.register(parentDisposable, it) }
}
