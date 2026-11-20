package com.creatormc.dsh.ui

import com.intellij.openapi.Disposable

/** Creates a browser surface or returns a native Swing explanation if unavailable. */
internal fun interface BrowserSurfaceFactory {
    fun create(parentDisposable: Disposable): BrowserSurface
}
