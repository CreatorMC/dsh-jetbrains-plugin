package com.creatormc.dsh.ui

import com.intellij.openapi.Disposable
import java.net.URI
import javax.swing.JComponent

internal sealed interface BrowserLoadResult {
    data object Loaded : BrowserLoadResult
    data object Unavailable : BrowserLoadResult
    data object NetworkError : BrowserLoadResult
    data class HttpError(val statusCode: Int) : BrowserLoadResult
}

/** Narrow boundary around the embedded browser; callers do not depend on JCEF. */
internal interface BrowserSurface : Disposable {
    val component: JComponent
    val supportsDraftInsertion: Boolean get() = false

    /** Starts the surface's single initial navigation. Results arrive at most once, on the EDT, unless disposed. */
    fun navigate(uri: URI, onResult: ((BrowserLoadResult) -> Unit)? = null)

    /** Dispatches a best-effort paste without waiting for or reporting an insertion result. */
    fun tryInsertDraftText(text: String) = Unit
}
