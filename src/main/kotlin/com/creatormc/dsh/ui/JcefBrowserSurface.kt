package com.creatormc.dsh.ui

import com.creatormc.dsh.settings.DshBundle
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationInfo
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.util.SystemInfo
import com.intellij.ui.jcef.JBCefApp
import com.intellij.ui.jcef.JBCefBrowser
import com.jetbrains.cef.JCefAppConfig
import java.net.URI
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
import org.cef.network.CefRequest.TransitionType
import org.cef.network.CefResponse

/** JCEF implementation kept behind BrowserSurface so the rest of the plugin stays engine-agnostic. */
internal class JcefBrowserSurface private constructor(
    private val browser: JBCefBrowser,
) : BrowserSurface {
    override val component: JComponent = browser.component
    override val supportsDraftInsertion: Boolean = true
    private val load = BrowserLoadObserver()
    private val pendingUri = AtomicReference<URI?>()

    // BUG 排查（临时，DSH-IME）：默认关闭；只为当前 surface 记录首次组字范围，不记录草稿。
    private val imeTrace = if (DraftImeTrace.enabled()) {
        val log = Logger.getInstance(DraftImeTrace::class.java)
        if (browser.isOffScreenRendering) {
            DraftImeTrace { log.info(it) }
        } else {
            log.info("[DSH-IME] UNAVAILABLE reason=not-osr")
            null
        }
    } else null

    private val draftIme = createDraftImeGuard()

    private fun createDraftImeGuard(): DraftImeGuard? = try {
        // This shim reproduces the target adapter's preedit formatting, not a stable JCEF API.
        // On an unknown IDE/JBR keep the original platform listener and all reference actions.
        if (SystemInfo.isWindows && browser.isOffScreenRendering &&
            ApplicationInfo.getInstance().build.asStringWithoutProductCode() == "253.33813.99" &&
            JCefAppConfig.getVersion() == "137.0.17-gf354b0e-chromium-137.0.7151.104-api-1.20") {
            // BUG 排查（临时，DSH-IME）：可选观测的是修复路径真正发送的参数，不负责启用修复。
            DraftImeGuard.attach(browser.cefBrowser, imeTrace?.let { it::guardedPreedit })
        } else null
    } catch (_: Exception) {
        null
    } catch (_: LinkageError) {
        null
    }

    init {
        val client = browser.jbCefClient
        val cefBrowser = browser.cefBrowser
        client.addLifeSpanHandler(object : CefLifeSpanHandlerAdapter() {
            override fun onAfterCreated(browser: CefBrowser) {
                SwingUtilities.invokeLater { loadPendingUri() }
            }
        }, cefBrowser)
        client.addLoadHandler(object : CefLoadHandlerAdapter() {
            override fun onLoadStart(browser: CefBrowser, frame: CefFrame?, transitionType: TransitionType?) {
                if (frame?.isMain == true) {
                    draftIme?.reset()
                    // BUG 排查（临时，DSH-IME）：不能把新文档的组字算作上次插入的结果。
                    imeTrace?.onMainFrameNavigation()
                }
            }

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

    override fun tryInsertDraftText(text: String) {
        if (load.isDisposed || !SwingUtilities.isEventDispatchThread()) return
        try {
            if (!browser.isCefBrowserCreated) return
            val cefBrowser = browser.cefBrowser
            val script = DraftInsertionScript.create(text)
            val source = cefBrowser.url
            // BUG 排查（临时，DSH-IME）：标记这次投递，只传 UTF-16 长度，不改变插入脚本。
            imeTrace?.begin(cefBrowser, text.length)
            draftIme?.beforeReferenceInsertion()
            cefBrowser.executeJavaScript(script, source, 0)
        } catch (_: Exception) {
            // The browser may have closed before dispatch.
        } catch (_: LinkageError) {
            // Native browser bindings may be unavailable.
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
        if (!load.dispose()) return
        pendingUri.set(null)
        // BUG 排查（临时，DSH-IME）：先撤掉当前实例的诊断委托，再释放原浏览器。
        imeTrace?.close()
        draftIme?.close()
        // This browser owns its default JCEF client and disposes its handlers along with it.
        Disposer.dispose(browser)
    }

    companion object {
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
