package com.creatormc.dsh.ui

import com.intellij.openapi.Disposable
import com.intellij.openapi.ide.CopyPasteManager
import com.intellij.openapi.project.Project
import java.util.concurrent.atomic.AtomicBoolean
import javax.swing.SwingUtilities

internal sealed interface ReferenceInsertionResult {
    data object DomUpdated : ReferenceInsertionResult
    data object CopiedToClipboard : ReferenceInsertionResult
    data object Unavailable : ReferenceInsertionResult
}

/** Attempts to append a path-only reference to the active local browser draft, then copies as fallback. */
internal class DshReferenceInsertionService(private val project: Project) : Disposable {
    private val disposed = AtomicBoolean(false)

    fun insert(referenceText: String, callback: (ReferenceInsertionResult) -> Unit) {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater { insert(referenceText, callback) }
            return
        }
        if (project.isDisposed || disposed.get() || !isSafeReferenceText(referenceText)) {
            callback(ReferenceInsertionResult.Unavailable)
            return
        }

        val browserView = DshToolWindowFactory.activeBrowserView(project)
        if (browserView == null || project.isDisposed || disposed.get()) {
            copyFallback(referenceText, callback)
            return
        }

        browserView.surface.tryInsertDraftText(referenceText) { insertion ->
            if (project.isDisposed || disposed.get()) return@tryInsertDraftText
            if (insertion == BrowserTextInsertionResult.DomUpdated) {
                callback(ReferenceInsertionResult.DomUpdated)
            } else {
                copyFallback(referenceText, callback)
            }
        }
    }

    private fun copyFallback(text: String, callback: (ReferenceInsertionResult) -> Unit) {
        if (project.isDisposed || disposed.get()) {
            callback(ReferenceInsertionResult.Unavailable)
            return
        }
        val copied = try {
            CopyPasteManager.copyTextToClipboard(text)
            true
        } catch (_: Exception) {
            false
        } catch (_: LinkageError) {
            false
        }
        callback(if (copied) ReferenceInsertionResult.CopiedToClipboard else ReferenceInsertionResult.Unavailable)
    }

    override fun dispose() {
        disposed.set(true)
    }

    private fun isSafeReferenceText(text: String): Boolean =
        text.startsWith('@') && text.endsWith(' ') && text.none { it == '\n' || it == '\r' || it == '\u0000' }

    companion object {
        fun getInstance(project: Project): DshReferenceInsertionService =
            project.getService(DshReferenceInsertionService::class.java)
    }
}
