package com.creatormc.dsh.ui

import com.creatormc.dsh.settings.DshBundle
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import java.awt.AWTError
import java.awt.Desktop
import java.net.URI

/** Hands the caller's validated entry URI to the OS only on an explicit browser request. */
internal fun openDshInBrowser(project: Project, uri: URI) {
    val app = ApplicationManager.getApplication()
    app.executeOnPooledThread {
        if (!project.isDisposed && !tryBrowseDshUri(uri)) {
            app.invokeLater({
                Messages.showErrorDialog(
                    project,
                    DshBundle.message("toolwindow.browser.open.failed"),
                    DshBundle.message("toolwindow.action.openBrowser"),
                )
            }, ModalityState.nonModal(), project.disposed)
        }
    }
}

/** Desktop checks desktop/BROWSE support itself; its failure message can contain the private URI. */
internal fun tryBrowseDshUri(uri: URI, browse: (URI) -> Unit = { Desktop.getDesktop().browse(it) }): Boolean = try {
    browse(uri)
    true
} catch (_: Exception) {
    false
} catch (_: LinkageError) {
    false
} catch (_: AWTError) {
    false
}
