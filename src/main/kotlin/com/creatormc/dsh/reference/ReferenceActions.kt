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
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.openapi.vfs.VirtualFile

internal enum class ReferenceActionKind { FILE, CONTAINING_FOLDER, FOLDER, SNIPPET }

/** 各引用操作共用的启用规则和路径引用插入流程。 */
abstract class ReferenceAction internal constructor(
    private val kind: ReferenceActionKind,
    key: String,
) : AnAction(
    DshBundle.message(key), null, IconLoader.getIcon("/icons/dshRefer.svg", ReferenceAction::class.java),
), DumbAware {
    // 项目视图的文件数据键需要由平台在后台求值。
    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    override fun update(event: AnActionEvent) {
        val project = event.project
        event.presentation.isEnabledAndVisible = when {
            project == null -> false
            // 只有编辑器分支需要在界面线程上读取当前光标位置和选区。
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

/** 只根据触发菜单的上下文解析引用，不从当前活动的编辑器推断。 */
internal object ReferenceResolver {
    fun resolve(event: AnActionEvent, project: Project, kind: ReferenceActionKind): DshReference? {
        if (project.isDisposed || project.isDefault) return null
        // 与本地 DSH 启动使用同一个项目目录，不在菜单更新时同步刷新 VFS。
        val basePath = project.basePath?.takeIf { it.isNotBlank() } ?: return null
        val root = LocalFileSystem.getInstance().findFileByPath(basePath) ?: return null
        if (!root.isValid || !root.isDirectory || !root.isInLocalFileSystem) return null
        return when (event.place) {
            ActionPlaces.PROJECT_VIEW_POPUP -> resolveProjectView(event, root, kind)
            ActionPlaces.EDITOR_POPUP -> resolveEditor(event, root, kind)
            else -> null
        }
    }

    private fun resolveProjectView(event: AnActionEvent, root: VirtualFile, kind: ReferenceActionKind): DshReference? {
        if (kind == ReferenceActionKind.SNIPPET) return null
        // 平台会从文件数组中过滤掉非文件项，所以要先检查原始选中节点的数量。
        val items = event.getData(PlatformCoreDataKeys.SELECTED_ITEMS)
        if (items != null && items.size != 1) return null
        val itemFile = items?.singleOrNull() as? VirtualFile

        val files = event.getData(CommonDataKeys.VIRTUAL_FILE_ARRAY)
        if (files != null && files.size != 1) return null
        val singleFile = event.getData(CommonDataKeys.VIRTUAL_FILE)
        val file = files?.single() ?: singleFile ?: itemFile ?: return null
        if (singleFile != null && singleFile != file) return null
        if (itemFile != null && itemFile != file) return null
        return resolveProjectFile(root, file, kind)
    }

    private fun resolveProjectFile(root: VirtualFile, file: VirtualFile, kind: ReferenceActionKind): DshReference? {
        if (!file.isValid || !file.isInLocalFileSystem) return null
        if (!VfsUtilCore.isAncestor(root, file, false)) return null
        return when {
            kind == ReferenceActionKind.FOLDER && file.isDirectory -> referenceFor(root, file, DshReference.Kind.DIRECTORY)
            kind == ReferenceActionKind.FILE && !file.isDirectory -> referenceFor(root, file, DshReference.Kind.FILE)
            kind == ReferenceActionKind.CONTAINING_FOLDER && !file.isDirectory ->
                file.parent?.let { referenceFor(root, it, DshReference.Kind.DIRECTORY) }
            else -> null
        }
    }

    private fun resolveEditor(event: AnActionEvent, root: VirtualFile, kind: ReferenceActionKind): DshReference? {
        if (kind == ReferenceActionKind.FOLDER) return null
        val editor = CommonDataKeys.HOST_EDITOR.getData(event.dataContext)
            ?: CommonDataKeys.EDITOR.getData(event.dataContext)
            ?: return null
        if (editor.isDisposed || editor.isViewer || !editor.document.isWritable) return null
        val virtualFile = FileDocumentManager.getInstance().getFile(editor.document) ?: editor.virtualFile ?: return null
        if (FileDocumentManager.getInstance().getDocument(virtualFile) !== editor.document) return null
        if (!virtualFile.isValid || virtualFile.isDirectory || !virtualFile.isInLocalFileSystem) return null
        if (!VfsUtilCore.isAncestor(root, virtualFile, false)) return null
        val selection = editor.selectionModel
        if (kind == ReferenceActionKind.SNIPPET) {
            if (!selection.hasSelection() || editor.caretModel.caretCount != 1) {
                return null // 多光标选区无法用一个连续的行范围表示。
            }
            val lines = selectedLineRange(
                editor.document.textLength, editor.document::getLineNumber,
                selection.selectionStart, selection.selectionEnd,
            ) ?: return null
            return referenceFor(root, virtualFile, DshReference.Kind.FILE, lines)
        }
        if (selection.hasSelection()) return null
        return when (kind) {
            ReferenceActionKind.FILE -> referenceFor(root, virtualFile, DshReference.Kind.FILE)
            ReferenceActionKind.CONTAINING_FOLDER ->
                virtualFile.parent?.let { referenceFor(root, it, DshReference.Kind.DIRECTORY) }
            else -> null
        }
    }

    private fun referenceFor(
        root: VirtualFile,
        file: VirtualFile,
        kind: DshReference.Kind,
        lines: LineRange? = null,
    ): DshReference? {
        if (!file.isValid || !file.isInLocalFileSystem || !VfsUtilCore.isAncestor(root, file, false)) return null
        val path = if (file == root) "." else VfsUtilCore.getRelativePath(file, root, '/') ?: return null
        return DshReference(path, kind, lines)
    }
}
