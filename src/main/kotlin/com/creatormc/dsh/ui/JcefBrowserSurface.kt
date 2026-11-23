package com.creatormc.dsh.ui

import com.creatormc.dsh.settings.DshBundle
import com.intellij.openapi.Disposable
import com.intellij.openapi.util.Disposer
import com.intellij.ui.jcef.JBCefApp
import com.intellij.ui.jcef.JBCefBrowser
import com.intellij.ui.jcef.JBCefJSQuery
import com.intellij.util.concurrency.AppExecutorUtil
import java.net.URI
import java.util.UUID
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.swing.JComponent
import javax.swing.SwingUtilities
import org.cef.browser.CefBrowser
import org.cef.browser.CefFrame
import org.cef.handler.CefLifeSpanHandlerAdapter
import org.cef.handler.CefLoadHandler.ErrorCode
import org.cef.handler.CefLoadHandlerAdapter
import org.cef.handler.CefRequestHandlerAdapter
import org.cef.handler.CefResourceRequestHandlerAdapter
import org.cef.misc.BoolRef
import org.cef.network.CefRequest
import org.cef.network.CefRequest.ResourceType.RT_MAIN_FRAME
import org.cef.network.CefResponse

/** JCEF implementation kept behind BrowserSurface so the rest of the plugin stays engine-agnostic. */
internal class JcefBrowserSurface private constructor(
    private val browser: JBCefBrowser,
) : BrowserSurface {
    override val component: JComponent = browser.component
    override val supportsDraftInsertion: Boolean = true
    private val load = BrowserLoadObserver()
    private val pendingUri = AtomicReference<URI?>()
    private val disposed = AtomicBoolean(false)
    private val pendingInsertion = AtomicReference<PendingInsertion?>()
    private val insertionLock = Any()
    private val jsQuery = JBCefJSQuery.create(browser)

    private data class PendingInsertion(
        val requestId: String,
        val callback: (BrowserTextInsertionResult) -> Unit,
        var timeout: ScheduledFuture<*>? = null,
    )

    private val jsQueryHandler = java.util.function.Function<String, JBCefJSQuery.Response> { value ->
        val separator = value.indexOf(':')
        val pending = pendingInsertion.get()
        if (separator > 0 && pending?.requestId == value.substring(0, separator)) {
            val result = when (value.substring(separator + 1)) {
                INSERTED_RESPONSE -> BrowserTextInsertionResult.DomUpdated
                NOT_INSERTED_RESPONSE -> BrowserTextInsertionResult.NotInserted
                else -> null
            }
            if (result != null) reportInsertion(pending, result)
        }
        JBCefJSQuery.Response("")
    }

    init {
        jsQuery.addHandler(jsQueryHandler)
        val client = browser.jbCefClient
        val cefBrowser = browser.cefBrowser
        client.addLifeSpanHandler(object : CefLifeSpanHandlerAdapter() {
            override fun onAfterCreated(browser: CefBrowser) {
                SwingUtilities.invokeLater { loadPendingUri() }
            }
        }, cefBrowser)
        client.addLoadHandler(object : CefLoadHandlerAdapter() {
            override fun onLoadEnd(browser: CefBrowser, frame: CefFrame?, httpStatusCode: Int) {
                if (load.isAwaitingResult && frame?.isMain == true) load.onLoadEnd(true, frame.url, httpStatusCode)
            }

            override fun onLoadError(
                browser: CefBrowser,
                frame: CefFrame?,
                errorCode: ErrorCode,
                errorText: String?,
                failedUrl: String?,
            ) {
                if (load.isAwaitingResult) {
                    load.onLoadError(frame?.isMain == true, failedUrl, isAborted = errorCode == ErrorCode.ERR_ABORTED)
                }
            }
        }, cefBrowser)
        client.addRequestHandler(object : CefRequestHandlerAdapter() {
            private val responses = object : CefResourceRequestHandlerAdapter() {
                override fun onResourceResponse(
                    browser: CefBrowser,
                    frame: CefFrame?,
                    request: CefRequest,
                    response: CefResponse,
                ): Boolean {
                    // Chromium can substitute its own error page, e.g. for an empty 404 response.
                    // Report that HTTP failure from the real navigation's response before that happens.
                    if (load.isAwaitingResult) load.onHttpResponse(request.url, response.status)
                    return false
                }
            }

            override fun getResourceRequestHandler(
                browser: CefBrowser,
                frame: CefFrame?,
                request: CefRequest,
                isNavigation: Boolean,
                isDownload: Boolean,
                requestInitiator: String?,
                disableDefaultHandling: BoolRef,
            ): CefResourceRequestHandlerAdapter? = responses.takeIf {
                load.isAwaitingResult && isNavigation && !isDownload && request.resourceType == RT_MAIN_FRAME
            }
        }, cefBrowser)
    }

    override fun navigate(uri: URI, onResult: ((BrowserLoadResult) -> Unit)?) {
        if (!load.start(onResult)) return
        pendingUri.set(uri)
        val loadIfCreated = Runnable {
            if (load.isDisposed) pendingUri.set(null)
            else if (browser.isCefBrowserCreated) loadPendingUri()
        }
        if (SwingUtilities.isEventDispatchThread()) loadIfCreated.run()
        else SwingUtilities.invokeLater(loadIfCreated)
    }

    override fun tryInsertDraftText(text: String, onResult: (BrowserTextInsertionResult) -> Unit) {
        if (disposed.get() || !browser.isCefBrowserCreated || !SwingUtilities.isEventDispatchThread()) {
            if (SwingUtilities.isEventDispatchThread()) onResult(BrowserTextInsertionResult.NotInserted)
            else SwingUtilities.invokeLater { onResult(BrowserTextInsertionResult.NotInserted) }
            return
        }
        val pending = PendingInsertion(UUID.randomUUID().toString(), onResult)
        val accepted = synchronized(insertionLock) {
            if (disposed.get() || pendingInsertion.get() != null) false
            else {
                pendingInsertion.set(pending)
                true
            }
        }
        if (!accepted) {
            onResult(BrowserTextInsertionResult.NotInserted)
            return
        }
        try {
            val report = jsQuery.inject(DraftInsertionScript.bridgeRequestExpression(pending.requestId))
            val script = DraftInsertionScript.create(text, report)
            val timeout = AppExecutorUtil.getAppScheduledExecutorService().schedule(
                { reportInsertion(pending, BrowserTextInsertionResult.NotInserted) },
                INSERTION_TIMEOUT_MS,
                TimeUnit.MILLISECONDS,
            )
            val stillPending = synchronized(insertionLock) {
                if (pendingInsertion.get() === pending && !disposed.get()) {
                    pending.timeout = timeout
                    true
                } else {
                    false
                }
            }
            if (!stillPending) timeout.cancel(false)
            else browser.cefBrowser.executeJavaScript(script, browser.cefBrowser.url, 0)
        } catch (_: Exception) {
            reportInsertion(pending, BrowserTextInsertionResult.NotInserted)
        } catch (_: LinkageError) {
            reportInsertion(pending, BrowserTextInsertionResult.NotInserted)
        }
    }

    private fun reportInsertion(pending: PendingInsertion, result: BrowserTextInsertionResult) {
        synchronized(insertionLock) {
            if (!pendingInsertion.compareAndSet(pending, null)) return
            pending.timeout?.cancel(false)
            pending.timeout = null
        }
        SwingUtilities.invokeLater {
            pending.callback(if (disposed.get()) BrowserTextInsertionResult.NotInserted else result)
        }
    }

    private fun loadPendingUri() {
        val uri = pendingUri.getAndSet(null) ?: return
        if (load.isDisposed) return
        try {
            // The JBCefBrowser.loadURL wrapper logs the full URL at debug level. Its query may contain a token.
            browser.cefBrowser.loadURL(uri.toASCIIString())
        } catch (_: Exception) {
            load.report(BrowserLoadResult.Unavailable)
        } catch (_: LinkageError) {
            load.report(BrowserLoadResult.Unavailable)
        }
    }

    override fun dispose() {
        if (!disposed.compareAndSet(false, true)) return
        load.dispose()
        pendingUri.set(null)
        val pending = synchronized(insertionLock) {
            val current = pendingInsertion.getAndSet(null)
            current?.timeout?.cancel(false)
            current?.timeout = null
            current
        }
        if (pending != null) SwingUtilities.invokeLater {
            pending.callback(BrowserTextInsertionResult.NotInserted)
        }
        jsQuery.removeHandler(jsQueryHandler)
        jsQuery.dispose()
        // This browser owns its default JCEF client and disposes its handlers along with it.
        Disposer.dispose(browser)
    }

    companion object {
        private const val INSERTED_RESPONSE = "dom-updated"
        private const val NOT_INSERTED_RESPONSE = "not-inserted"
        private const val INSERTION_TIMEOUT_MS = 2_000L

        fun create(parentDisposable: Disposable): BrowserSurface {
            check(JBCefApp.isSupported()) { DshBundle.message("browser.fallback") }
            val browser = JBCefBrowser()
            try {
                val surface = JcefBrowserSurface(browser)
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
    }
}

internal object JcefBrowserSurfaceFactory : BrowserSurfaceFactory {
    override fun create(parentDisposable: Disposable): BrowserSurface =
        JcefBrowserSurface.create(parentDisposable)
}
