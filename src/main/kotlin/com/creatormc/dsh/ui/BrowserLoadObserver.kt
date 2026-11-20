package com.creatormc.dsh.ui

import javax.swing.SwingUtilities

/** Delivers the first terminal result for a surface's initial navigation. */
internal class BrowserLoadObserver {
    private var started = false
    private var reported = false
    private var callback: ((BrowserLoadResult) -> Unit)? = null

    @Volatile
    var isDisposed = false
        private set

    val isAwaitingResult: Boolean
        @Synchronized get() = callback != null && !reported

    @Synchronized
    fun start(onResult: ((BrowserLoadResult) -> Unit)?): Boolean {
        if (started || isDisposed) return false
        started = true
        callback = onResult
        return true
    }

    fun onLoadEnd(isMainFrame: Boolean, url: String?, status: Int) {
        if (!isMainFrame || !isHttpUrl(url)) return
        when (status) {
            in 200..299 -> report(BrowserLoadResult.Loaded)
            in 400..599 -> report(BrowserLoadResult.HttpError(status))
            // Redirects and non-HTTP status (such as 0 on a canceled navigation) are not terminal.
        }
    }

    fun onHttpResponse(url: String?, status: Int) {
        if (status in 400..599 && isHttpUrl(url)) report(BrowserLoadResult.HttpError(status))
    }

    fun onLoadError(isMainFrame: Boolean, failedUrl: String?, isAborted: Boolean) {
        if (isMainFrame && !isAborted && isHttpUrl(failedUrl)) report(BrowserLoadResult.NetworkError)
    }

    fun report(result: BrowserLoadResult, allowSynchronous: Boolean = false) {
        synchronized(this) {
            if (callback == null || reported) return
            reported = true
        }
        val deliver = Runnable {
            // Check again on the EDT: a disconnect may have disposed us after this task was queued.
            val recipient = synchronized(this) { callback.also { callback = null } }
            if (!isDisposed) recipient?.invoke(result)
        }
        if (allowSynchronous && SwingUtilities.isEventDispatchThread()) deliver.run()
        else SwingUtilities.invokeLater(deliver)
    }

    @Synchronized
    fun dispose(): Boolean {
        if (isDisposed) return false
        isDisposed = true
        callback = null
        return true
    }
}

private fun isHttpUrl(url: String?): Boolean =
    url != null && (url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true))
