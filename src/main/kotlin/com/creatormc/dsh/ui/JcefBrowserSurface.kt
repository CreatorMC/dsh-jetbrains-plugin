package com.creatormc.dsh.ui

import com.creatormc.dsh.settings.DshBundle
import com.intellij.openapi.Disposable
import com.intellij.openapi.util.Disposer
import com.intellij.ui.jcef.JBCefApp
import com.intellij.ui.jcef.JBCefBrowser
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

/** 通过 BrowserSurface 封装 JCEF，插件的其余部分无需依赖具体的浏览器引擎。 */
internal class JcefBrowserSurface private constructor(
    private val browser: JBCefBrowser,
) : BrowserSurface {
    override val component: JComponent = browser.component
    override val supportsDraftInsertion: Boolean = true
    private val load = BrowserLoadObserver()
    private val pendingUri = AtomicReference<URI?>()

    private val draftIme = try {
        DraftImeGuard.attach(browser.cefBrowser)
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
                if (frame?.isMain == true) draftIme?.reset()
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
                    // Chromium 可能用内置错误页替换原始响应，例如响应体为空的 404。
                    // 要在替换前根据原始导航响应报告 HTTP 错误。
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
            draftIme?.beforeReferenceInsertion()
            cefBrowser.executeJavaScript(script, source, 0)
        } catch (_: Exception) {
            // 浏览器可能在脚本投递前就已关闭。
        } catch (_: LinkageError) {
            // 浏览器的原生绑定可能不可用。
        }
    }

    private fun loadPendingUri() {
        val uri = pendingUri.getAndSet(null) ?: return
        if (load.isDisposed) return
        try {
            // JBCefBrowser.loadURL 会在调试日志中记录完整 URL，而查询参数可能包含令牌。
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
        draftIme?.close()
        // 浏览器拥有默认的 JCEF 客户端；释放浏览器时，客户端及其处理器也会一并释放。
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
