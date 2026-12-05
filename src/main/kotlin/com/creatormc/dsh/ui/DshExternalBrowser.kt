package com.creatormc.dsh.ui

import com.creatormc.dsh.settings.DshBundle
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import java.awt.AWTError
import java.awt.Desktop
import java.net.URI

/** 仅当用户明确要求在浏览器中打开时，才将调用方已验证的入口 URI 交给操作系统。 */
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

/** Desktop 会自行检查桌面环境和 BROWSE 操作是否受支持；错误信息可能包含敏感的入口 URI。 */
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
