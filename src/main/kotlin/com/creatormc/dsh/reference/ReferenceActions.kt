package com.creatormc.dsh.reference

import com.creatormc.dsh.settings.DshBundle
import com.creatormc.dsh.ui.DshReferenceInsertionService
import com.intellij.openapi.actionSystem.ActionPlaces
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.actionSystem.PlatformCoreDataKeys
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.IconLoader
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.openapi.vfs.VirtualFile

internal enum class ReferenceActionKind { FILE, CONTAINING_FOLDER, FOLDER, SNIPPET }

/** Shared action policy and path-only insertion lifecycle. */
abstract class ReferenceAction internal constructor(
    private val kind: ReferenceActionKind,
    key: String,
) : AnAction(
    DshBundle.message(key), null, IconLoader.getIcon("/icons/dshRefer.svg", ReferenceAction::class.java),
), DumbAware {
    // Project View's file keys are derived by background data rules.
    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    override fun update(event: AnActionEvent) {
        val project = event.project
        event.presentation.isEnabledAndVisible = when {
            project == null -> false
            // Only the editor branch reads live caret/selection state on the UI thread.
            event.place == ActionPlaces.EDITOR_POPUP ->
                event.updateSession.compute(this, "resolveEditorReference", ActionUpdateThread.EDT) {
                    ReferenceResolver.resolve(event, project, kind) != null
                }
            else -> ReferenceResolver.resolve(event, project, kind) != null
        }
    }

    override fun actionPerformed(event: AnActionEvent) {
        val project = event.project ?: return
        if (project.isDisposed) return
        val reference = ReferenceResolver.resolve(event, project, kind) ?: return
        val text = DshReferenceFormatter.format(reference) ?: return
        DshReferenceInsertionService.getInstance(project).insert(text)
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
        // Count raw tree nodes before the platform filters non-file items out of the file array.
        val items = event.getData(PlatformCoreDataKeys.SELECTED_ITEMS)
        if (items != null && items.size != 1) return null
        val itemFile = items?.singleOrNull() as? VirtualFile

        val files = event.getData(CommonDataKeys.VIRTUAL_FILE_ARRAY)
        if (files != null && files.size != 1) return null
        val singleFile = event.getData(CommonDataKeys.VIRTUAL_FILE)
        val file = files?.single() ?: singleFile ?: itemFile ?: return null
        if (singleFile != null && singleFile != file) return null
        if (itemFile != null && itemFile != file) return null
        return resolveProjectFile(project, file, kind)
    }

    private fun resolveProjectFile(project: Project, file: VirtualFile, kind: ReferenceActionKind): DshReference? {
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
            if (!selection.hasSelection() || editor.caretModel.caretCount != 1) {
                return null // Multi-caret selections cannot be represented by one contiguous line range.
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
