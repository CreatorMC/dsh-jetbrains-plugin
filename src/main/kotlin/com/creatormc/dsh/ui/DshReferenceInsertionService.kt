package com.creatormc.dsh.ui

import com.intellij.openapi.Disposable
import com.intellij.openapi.ide.CopyPasteManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.ToolWindowManager
import java.util.concurrent.atomic.AtomicBoolean
import javax.swing.SwingUtilities

/** Inserts a path-only reference into the active draft, using the system clipboard only as a fallback. */
internal class DshReferenceInsertionService(private val project: Project) : Disposable {
    private val disposed = AtomicBoolean(false)

    fun insert(referenceText: String) {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater { insert(referenceText) }
            return
        }
        insertReferenceOrCopy(referenceText, ::isDisposed, ::withBrowserSurface, CopyPasteManager::copyTextToClipboard)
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

internal fun insertReferenceOrCopy(
    text: String,
    isDisposed: () -> Boolean,
    withSurface: ((BrowserSurface?) -> Unit) -> Unit,
    copyToClipboard: (String) -> Unit,
) {
    if (isDisposed() || !isSafeReferenceText(text)) return

    fun copyFallback() {
        if (isDisposed()) return
        try {
            copyToClipboard(text)
        } catch (_: Exception) {
            // The system clipboard may be busy or unavailable.
        } catch (_: LinkageError) {
            // Clipboard support may be absent from the IDE runtime.
        }
    }

    withSurface { surface ->
        if (isDisposed()) return@withSurface
        if (surface == null) {
            copyFallback()
        } else {
            surface.tryInsertDraftText(text) { result ->
                if (result == BrowserTextInsertionResult.NotInserted) copyFallback()
            }
        }
    }
}

private fun isSafeReferenceText(text: String): Boolean =
    text.startsWith('@') && text.endsWith(' ') && text.none { it == '\n' || it == '\r' || it == '\u0000' }
