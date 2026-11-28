package com.creatormc.dsh.ui

import com.creatormc.dsh.settings.DshSettingsService
import com.intellij.openapi.Disposable
import com.intellij.openapi.ide.CopyPasteManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.ToolWindowManager
import java.util.concurrent.atomic.AtomicBoolean
import javax.swing.SwingUtilities

/** Wires draft insertion and its optional clipboard post-action to the IDE. */
internal class DshReferenceInsertionService(private val project: Project) : Disposable {
    private val disposed = AtomicBoolean(false)
    private val clipboard = ReferenceClipboardCopy(
        isEnabled = { DshSettingsService.getInstance().settings().copyReferenceToClipboard },
        writeText = CopyPasteManager::copyTextToClipboard,
    )

    fun insert(referenceText: String) {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater { insert(referenceText) }
            return
        }
        insertReference(referenceText, ::isDisposed, ::withBrowserSurface, clipboard::copyIfEnabled)
    }

    private fun withBrowserSurface(useSurface: (BrowserSurface?) -> Unit) {
        val window = ToolWindowManager.getInstance(project).getToolWindow(DshToolWindowFactory.ID)
        if (window == null || !window.isAvailable) {
            useSurface(null)
            return
        }
        window.show {
            if (isDisposed()) return@show
            useSurface(if (window.isAvailable) DshToolWindowFactory.activeBrowserView(project)?.surface else null)
        }
    }

    private fun isDisposed(): Boolean = disposed.get() || project.isDisposed

    override fun dispose() {
        disposed.set(true)
    }

    companion object {
        fun getInstance(project: Project): DshReferenceInsertionService =
            project.getService(DshReferenceInsertionService::class.java)
    }
}

internal fun insertReference(
    text: String,
    isDisposed: () -> Boolean,
    withSurface: ((BrowserSurface?) -> Unit) -> Unit,
    afterInsertionAttempt: (String) -> Unit,
) {
    if (isDisposed() || !isSafeReferenceText(text)) return

    withSurface { surface ->
        if (isDisposed()) return@withSurface
        try {
            surface?.tryInsertDraftText(text) {}
        } finally {
            // Follow the insertion attempt, not the asynchronous browser result.
            if (!isDisposed()) afterInsertionAttempt(text)
        }
    }
}

private fun isSafeReferenceText(text: String): Boolean =
    text.startsWith('@') && text.endsWith(' ') && text.none { it == '\n' || it == '\r' || it == '\u0000' }
