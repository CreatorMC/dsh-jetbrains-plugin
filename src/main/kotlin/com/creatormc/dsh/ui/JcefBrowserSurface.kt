package com.creatormc.dsh.ui

import com.intellij.openapi.Disposable
import com.intellij.openapi.util.Disposer
import com.creatormc.dsh.settings.DshBundle
import com.intellij.ui.jcef.JBCefApp
import com.intellij.ui.jcef.JBCefBrowser
import java.net.URI
import javax.swing.JComponent

/** JCEF implementation kept behind BrowserSurface so the rest of the plugin stays engine-agnostic. */
internal class JcefBrowserSurface private constructor(
    private val browser: JBCefBrowser,
) : BrowserSurface {
    override val component: JComponent = browser.component

    override fun navigate(uri: URI) {
        browser.loadURL(uri.toASCIIString())
    }

    override fun dispose() {
        Disposer.dispose(browser)
    }

    companion object {
        fun create(parentDisposable: Disposable): BrowserSurface {
            check(JBCefApp.isSupported()) { DshBundle.message("browser.fallback") }
            val browser = JBCefBrowser()
            try {
                val surface = JcefBrowserSurface(browser)
                browser.loadHTML(WELCOME_PAGE)
                Disposer.register(parentDisposable, surface)
                return surface
            } catch (failure: Exception) {
                disposeAfterFailure(browser, failure)
                throw failure
            } catch (failure: LinkageError) {
                disposeAfterFailure(browser, failure)
                throw failure
            }
        }

        private fun disposeAfterFailure(browser: JBCefBrowser, originalFailure: Throwable) {
            try {
                Disposer.dispose(browser)
            } catch (cleanupFailure: Exception) {
                originalFailure.addSuppressed(cleanupFailure)
            } catch (cleanupFailure: LinkageError) {
                originalFailure.addSuppressed(cleanupFailure)
            }
        }

        private val WELCOME_PAGE = """
            <!doctype html>
            <html lang="${DshBundle.message("browser.welcome.lang")}">
              <head>
                <meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <style>
                  :root { color-scheme: light dark; font-family: -apple-system, BlinkMacSystemFont, sans-serif; }
                  body { display: grid; min-height: 100vh; margin: 0; place-items: center; }
                  main { max-width: 34rem; padding: 2rem; text-align: center; }
                  h1 { font-size: 1.5rem; font-weight: 600; }
                  p { line-height: 1.6; opacity: .78; }
                </style>
              </head>
              <body>
                <main>
                  <h1>DeepSeek Harness</h1>
                  <p>${DshBundle.message("browser.welcome.waiting")}</p>
                  <p>${DshBundle.message("browser.welcome.privacy")}</p>
                </main>
              </body>
            </html>
        """.trimIndent()
    }
}

internal object JcefBrowserSurfaceFactory : BrowserSurfaceFactory {
    override fun create(parentDisposable: Disposable): BrowserSurface =
        JcefBrowserSurface.create(parentDisposable)
}
