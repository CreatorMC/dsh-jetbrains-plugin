package com.creatormc.dsh.ui

import com.intellij.openapi.Disposable
import javax.swing.JComponent
import java.net.URI

/** Narrow boundary around the embedded browser; callers do not depend on JCEF. */
internal interface BrowserSurface : Disposable {
    val component: JComponent

    /** Navigation is reserved for a future configured local Harness endpoint. */
    fun navigate(uri: URI)
}
