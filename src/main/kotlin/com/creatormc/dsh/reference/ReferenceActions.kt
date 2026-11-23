package com.creatormc.dsh.reference

import com.creatormc.dsh.settings.DshBundle
import com.creatormc.dsh.ui.DshReferenceInsertionService
import com.creatormc.dsh.ui.ReferenceInsertionResult
import com.intellij.openapi.actionSystem.ActionPlaces
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.actionSystem.PlatformCoreDataKeys
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.util.IconLoader
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.wm.ToolWindowManager

internal enum class ReferenceActionKind { FILE, CONTAINING_FOLDER, FOLDER, SNIPPET }

/** Shared action policy and path-only insertion lifecycle. */
abstract class ReferenceAction internal constructor(
    private val kind: ReferenceActionKind,
    key: String,
) : AnAction(
    DshBundle.message(key), null, IconLoader.getIcon("/icons/dshRefer.svg", ReferenceAction::class.java),
), DumbAware {
    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT

    override fun update(event: AnActionEvent) {
        val project = event.project
        val reference = project?.let { ReferenceResolver.resolve(event, it, kind) }
        event.presentation.isEnabledAndVisible = reference != null
    }

    override fun actionPerformed(event: AnActionEvent) {
        val project = event.project ?: return
        val reference = ReferenceResolver.resolve(event, project, kind) ?: return
        val text = DshReferenceFormatter.format(reference) ?: run {
            showMessage(project, "reference.error.path")
            return
        }
        val toolWindow = ToolWindowManager.getInstance(project).getToolWindow("MyToolWindow")
        if (toolWindow == null || !toolWindow.isAvailable || project.isDisposed) {
            showMessage(project, "reference.error.unavailable")
            return
        }
        toolWindow.show {
            if (project.isDisposed || !toolWindow.isAvailable) {
                showMessage(project, "reference.error.unavailable")
                return@show
            }
            DshReferenceInsertionService.getInstance(project).insert(text) { result ->
                when (result) {
                    ReferenceInsertionResult.DomUpdated -> showInfo(project, "reference.info.domUpdated")
                    ReferenceInsertionResult.CopiedToClipboard -> showInfo(project, "reference.info.copied")
                    ReferenceInsertionResult.Unavailable -> showMessage(project, "reference.error.unavailable")
                }
            }
        }
    }

    private fun showMessage(project: Project, key: String) {
        if (project.isDisposed) return
        Messages.showWarningDialog(project, DshBundle.message(key), DshBundle.message("reference.title"))
    }

    private fun showInfo(project: Project, key: String) {
        if (project.isDisposed) return
        Messages.showInfoMessage(project, DshBundle.message(key), DshBundle.message("reference.title"))
    }
}

class ReferFileAction : ReferenceAction(ReferenceActionKind.FILE, "reference.action.file")
class ReferContainingFolderAction : ReferenceAction(ReferenceActionKind.CONTAINING_FOLDER, "reference.action.containingFolder")
class ReferFolderAction : ReferenceAction(ReferenceActionKind.FOLDER, "reference.action.folder")
class ReferCodeSnippetAction : ReferenceAction(ReferenceActionKind.SNIPPET, "reference.action.snippet")

/** Resolves only an explicit menu context; never guesses from the active editor. */
internal object ReferenceResolver {
    fun resolve(event: AnActionEvent, project: Project, kind: ReferenceActionKind): DshReference? = when (event.place) {
        ActionPlaces.PROJECT_VIEW_POPUP -> resolveProjectView(event, project, kind)
        ActionPlaces.EDITOR_POPUP -> resolveEditor(event, project, kind)
        else -> null
    }

    private fun resolveProjectView(event: AnActionEvent, project: Project, kind: ReferenceActionKind): DshReference? {
        if (kind == ReferenceActionKind.SNIPPET) return null
        val context = event.dataContext
        val selectedItems = PlatformCoreDataKeys.SELECTED_ITEMS.getData(context)
        if (selectedItems != null) {
            if (selectedItems.size != 1) return null
            if (selectedItems[0] !is VirtualFile) return null
            val itemFile = selectedItems[0] as VirtualFile
            val explicitArray = CommonDataKeys.VIRTUAL_FILE_ARRAY.getData(context)
            if (explicitArray != null && (explicitArray.size != 1 || explicitArray[0] != itemFile)) return null
            val explicitFile = CommonDataKeys.VIRTUAL_FILE.getData(context)
            if (explicitFile != null && explicitFile != itemFile) return null
            return resolveProjectFile(project, itemFile, kind)
        }
        val arrayKeyPresent = context.getData(CommonDataKeys.VIRTUAL_FILE_ARRAY.name) != null
        val virtualFiles = CommonDataKeys.VIRTUAL_FILE_ARRAY.getData(context)
        val file = (if (arrayKeyPresent) virtualFiles?.singleOrNull() else CommonDataKeys.VIRTUAL_FILE.getData(context))
            ?: return null
        return resolveProjectFile(project, file, kind)
    }

    private fun resolveProjectFile(project: Project, file: VirtualFile, kind: ReferenceActionKind): DshReference? {
        if (file == null) return null
        if (!file.isValid || !file.isInLocalFileSystem) return null
        val root = project.baseDir ?: return null
        if (!VfsUtilCore.isAncestor(root, file, false)) return null
        return when {
            kind == ReferenceActionKind.FOLDER && file.isDirectory -> referenceFor(project, file, DshReference.Kind.DIRECTORY)
            kind == ReferenceActionKind.FILE && !file.isDirectory -> referenceFor(project, file, DshReference.Kind.FILE)
            kind == ReferenceActionKind.CONTAINING_FOLDER && !file.isDirectory ->
                file.parent?.let { referenceFor(project, it, DshReference.Kind.DIRECTORY) }
            else -> null
        }
    }

    private fun resolveEditor(event: AnActionEvent, project: Project, kind: ReferenceActionKind): DshReference? {
        if (kind == ReferenceActionKind.FOLDER) return null
        val editor = CommonDataKeys.HOST_EDITOR.getData(event.dataContext)
            ?: CommonDataKeys.EDITOR.getData(event.dataContext)
            ?: return null
        if (editor.isDisposed || editor.isViewer || !editor.document.isWritable) return null
        val virtualFile = FileDocumentManager.getInstance().getFile(editor.document) ?: editor.virtualFile ?: return null
        if (FileDocumentManager.getInstance().getDocument(virtualFile) !== editor.document) return null
        if (!virtualFile.isValid || virtualFile.isDirectory || !virtualFile.isInLocalFileSystem) return null
        val root = project.baseDir ?: return null
        if (!VfsUtilCore.isAncestor(root, virtualFile, false)) return null
        val selection = editor.selectionModel
        if (kind == ReferenceActionKind.SNIPPET) {
            if (!selection.hasSelection() || editor.caretModel.caretCount != 1 || selection.blockSelectionStarts.isNotEmpty()) {
                return null // Block and multi-caret edits cannot be represented by one contiguous line range.
            }
            val lines = selectedLineRange(
                editor.document.textLength, editor.document::getLineNumber,
                selection.selectionStart, selection.selectionEnd,
            ) ?: return null
            return referenceFor(project, virtualFile, DshReference.Kind.FILE, lines)
        }
        if (selection.hasSelection()) return null
        return when (kind) {
            ReferenceActionKind.FILE -> referenceFor(project, virtualFile, DshReference.Kind.FILE)
            ReferenceActionKind.CONTAINING_FOLDER ->
                virtualFile.parent?.let { referenceFor(project, it, DshReference.Kind.DIRECTORY) }
            else -> null
        }
    }

    private fun referenceFor(
        project: Project,
        file: VirtualFile,
        kind: DshReference.Kind,
        lines: LineRange? = null,
    ): DshReference? {
        val root = project.baseDir ?: return null
        if (!file.isValid || !file.isInLocalFileSystem || !VfsUtilCore.isAncestor(root, file, false)) return null
        val path = if (file == root) "." else VfsUtilCore.getRelativePath(file, root, '/') ?: return null
        return DshReference(path, kind, lines)
    }
}
