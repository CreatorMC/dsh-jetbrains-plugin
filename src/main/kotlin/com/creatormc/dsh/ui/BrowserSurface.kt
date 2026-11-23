package com.creatormc.dsh.ui

import com.intellij.openapi.Disposable
import java.net.URI
import javax.swing.JComponent

internal enum class BrowserTextInsertionResult { DomUpdated, NotInserted }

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

    /** Tries a DOM-mediated edit; DomUpdated means only that the composer DOM retained the text. */
    fun tryInsertDraftText(text: String, onResult: (BrowserTextInsertionResult) -> Unit)
}
