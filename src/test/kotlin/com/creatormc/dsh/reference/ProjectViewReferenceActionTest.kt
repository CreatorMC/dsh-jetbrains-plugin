package com.creatormc.dsh.reference

import com.intellij.ide.projectView.ViewSettings
import com.intellij.ide.projectView.impl.nodes.PsiDirectoryNode
import com.intellij.ide.projectView.impl.nodes.PsiFileNode
import com.intellij.openapi.actionSystem.ActionPlaces
import com.intellij.openapi.actionSystem.ActionUiKind
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.actionSystem.DataSink
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.PlatformCoreDataKeys
import com.intellij.openapi.actionSystem.UiDataProvider
import com.intellij.openapi.actionSystem.impl.PresentationFactory
import com.intellij.openapi.actionSystem.impl.Utils
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.EditorFactory
import com.intellij.openapi.editor.LogicalPosition
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.ProjectManager
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiManager
import com.intellij.testFramework.HeavyPlatformTestCase
import com.intellij.testFramework.IndexingTestUtil
import com.intellij.testFramework.LightVirtualFile
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.VfsTestUtil
import java.util.concurrent.CopyOnWriteArrayList
import javax.swing.JPanel
import javax.swing.SwingUtilities

/** A disk-backed project: references are relative to the local directory at project.basePath. */
class ProjectViewReferenceActionTest : HeavyPlatformTestCase() {
    private val root get() = getOrCreateProjectBaseDir()
    private lateinit var folder: VirtualFile
    private lateinit var file: VirtualFile
    private lateinit var fileNode: PsiFileNode
    private lateinit var folderNode: PsiDirectoryNode

    override fun setUp() {
        super.setUp()
        folder = VfsTestUtil.createDir(root, "refs")
        file = VfsTestUtil.createFile(folder, "example.txt", "one\ntwo\nthree\n")
        val psi = PsiManager.getInstance(project)
        fileNode = PsiFileNode(project, checkNotNull(psi.findFile(file)), ViewSettings.DEFAULT)
        folderNode = PsiDirectoryNode(project, checkNotNull(psi.findDirectory(folder)), ViewSettings.DEFAULT)
    }

    fun testProjectTreeFileDirectoryAndRoot() {
        assertMenu(context(arrayOf(fileNode), arrayOf(file), file), filePath = "refs/example.txt", containingFolder = "refs")
        assertMenu(context(arrayOf(folderNode), arrayOf(folder), folder), folderPath = "refs")

        val rootNode = PsiDirectoryNode(project, checkNotNull(PsiManager.getInstance(project).findDirectory(root)), ViewSettings.DEFAULT)
        assertMenu(context(arrayOf(rootNode), arrayOf(root)), folderPath = ".")
        val topFile = VfsTestUtil.createFile(root, "top.txt")
        assertMenu(context(files = arrayOf(topFile)), filePath = "top.txt", containingFolder = ".")
    }

    fun testActionUpdaterDerivesFileAndDirectoryKeysOffEdt() {
        IndexingTestUtil.waitUntilIndexesAreReady(project)
        val referFile = ReferFileAction()
        val referParent = ReferContainingFolderAction()
        val referFolder = ReferFolderAction()
        val group = DefaultActionGroup(referFile, referParent, referFolder)

        fun assertExpanded(node: Any, psi: PsiElement, vararg expected: ReferenceAction) {
            val readsOnEdt = CopyOnWriteArrayList<Boolean>()
            val panel = object : JPanel(), UiDataProvider {
                override fun uiDataSnapshot(sink: DataSink) {
                    sink.set(CommonDataKeys.PROJECT, project)
                    sink.set(PlatformCoreDataKeys.SELECTED_ITEMS, arrayOf(node))
                    // Like Project View, publish PSI lazily and let the SDK derive the virtual file keys.
                    sink.lazy(PlatformCoreDataKeys.PSI_ELEMENT_ARRAY) {
                        readsOnEdt.add(SwingUtilities.isEventDispatchThread())
                        arrayOf(psi)
                    }
                }
            }
            val snapshot = Utils.createAsyncDataContext(panel)
            val expanded = Utils.expandActionGroupAsync(
                group, PresentationFactory(), snapshot, ActionPlaces.PROJECT_VIEW_POPUP, ActionUiKind.POPUP, false,
            )
            // Pump EDT updates without displaying a popup or executing any action.
            assertEquals(expected.toList(), PlatformTestUtil.assertPromiseSucceeds(expanded))
            assertTrue("The popup must request the lazy PSI data", readsOnEdt.isNotEmpty())
            assertFalse("The lazy PSI data must not be read on EDT", true in readsOnEdt)
        }
        assertExpanded(fileNode, checkNotNull(fileNode.value), referFile, referParent)
        assertExpanded(folderNode, checkNotNull(folderNode.value), referFolder)
    }

    fun testRejectsEmptyMultiAndMixedSelectionsEvenWhenFileKeysAreFiltered() {
        assertMenu(context(emptyArray(), arrayOf(file), file))
        assertMenu(context(arrayOf<Any>(fileNode, folderNode), arrayOf(file, folder)))
        assertMenu(context(arrayOf(fileNode, Any()), arrayOf(file), file)) // One non-file item filtered out.
        assertMenu(context(arrayOf<Any>(fileNode, folderNode), single = file))
        assertMenu(context(arrayOf(fileNode), arrayOf(file, folder), file))
        assertMenu(context(files = arrayOf(file, folder), single = file))
    }

    fun testEmptyFileArrayNeverFallsBack() {
        assertMenu(context(arrayOf(fileNode), emptyArray(), file))
        assertMenu(context(arrayOf(file), emptyArray(), file))
        assertMenu(context(files = emptyArray(), single = file))
    }

    fun testRejectsConflictingFileKeysAndConflictingRawVirtualFile() {
        assertMenu(context(arrayOf(fileNode), arrayOf(file), folder))
        assertMenu(context(files = arrayOf(file), single = folder))
        assertMenu(context(arrayOf(file), arrayOf(folder), folder))
        assertMenu(context(arrayOf(file), single = folder))
    }

    fun testMissingKeysUseOnlyAnUnambiguousSelection() {
        for (selection in listOf(
            context(arrayOf(fileNode), arrayOf(file)), context(arrayOf(fileNode), single = file),
            context(files = arrayOf(file)), context(single = file), context(arrayOf(file)),
        )) {
            assertMenu(selection, filePath = "refs/example.txt", containingFolder = "refs")
        }
        assertMenu(context(arrayOf(fileNode))) // A UI node by itself is not a file key.
        assertMenu(context())
    }

    fun testRejectsInvalidNonlocalAndOutsideFiles() {
        VfsTestUtil.deleteFile(file)
        assertFalse(file.isValid)
        assertMenu(context(files = arrayOf(file)))
        assertMenu(context(single = LightVirtualFile("memory.txt")))
        assertMenu(context(single = checkNotNull(root.parent)))
    }

    fun testUsesBasePathAsTheReferenceRoot() {
        val nestedProject = projectWithBasePath(folder.path)
        assertMenu(context(single = file, contextProject = nestedProject), filePath = "example.txt", containingFolder = ".")
        assertMenu(context(single = folder, contextProject = nestedProject), folderPath = ".")
        assertMenu(context(single = root, contextProject = nestedProject))
    }

    fun testRejectsMissingOrUnavailableProjectRoots() {
        val disposedProject = object : Project by project {
            override fun isDisposed() = true
        }
        for (unavailable in listOf(
            null, ProjectManager.getInstance().defaultProject, disposedProject,
            projectWithBasePath(null), projectWithBasePath(""),
            projectWithBasePath("${root.path}/missing-root"), projectWithBasePath(file.path),
        )) {
            assertMenu(context(single = file, contextProject = unavailable))
            withEditor(file) { editor ->
                assertMenu(context(editor = editor, contextProject = unavailable), place = ActionPlaces.EDITOR_POPUP)
            }
        }
    }

    fun testEditorFileFolderAndSnippet() {
        withEditor(file) { editor ->
            val editorContext = context(editor = editor, single = folder)
            assertMenu(editorContext, filePath = "refs/example.txt", containingFolder = "refs", place = ActionPlaces.EDITOR_POPUP)
            // The selection ends at the beginning of line 3, so only lines 1 and 2 are referenced.
            editor.selectionModel.setSelection(1, editor.document.getLineStartOffset(2))
            assertMenu(editorContext, snippet = DshReference("refs/example.txt", DshReference.Kind.FILE, LineRange(1, 2)), place = ActionPlaces.EDITOR_POPUP)

            assertNotNull(editor.caretModel.addCaret(LogicalPosition(2, 1), false))
            assertMenu(editorContext, place = ActionPlaces.EDITOR_POPUP)
        }
        val topFile = VfsTestUtil.createFile(root, "top.txt", "text")
        withEditor(topFile) { editor ->
            assertMenu(context(editor = editor), filePath = "top.txt", containingFolder = ".", place = ActionPlaces.EDITOR_POPUP)
        }
    }

    fun testRejectsOutsideFileInProjectViewAndEditor() {
        val outside = VfsTestUtil.createFile(checkNotNull(root.parent), "${root.name}-outside.txt", "outside")
        try {
            assertMenu(context(single = outside))
            withEditor(outside) { editor ->
                val editorContext = context(editor = editor)
                assertMenu(editorContext, place = ActionPlaces.EDITOR_POPUP)
                editor.selectionModel.setSelection(0, editor.document.textLength)
                assertMenu(editorContext, place = ActionPlaces.EDITOR_POPUP)
            }
        } finally {
            VfsTestUtil.deleteFile(outside)
        }
    }

    // Keep the real project's other properties, including its old base directory, unchanged.
    private fun projectWithBasePath(path: String?): Project = object : Project by project {
        override fun getBasePath(): String? = path
    }

    private fun withEditor(file: VirtualFile, assertions: (Editor) -> Unit) {
        val document = checkNotNull(FileDocumentManager.getInstance().getDocument(file))
        val factory = EditorFactory.getInstance()
        val editor = factory.createEditor(document, project, file, false)
        try {
            assertions(editor)
        } finally {
            factory.releaseEditor(editor)
        }
    }

    // Exact key presence is part of the contract. No IDE data rules may synthesize an absent key here.
    private fun context(
        items: Array<out Any>? = null,
        files: Array<VirtualFile>? = null,
        single: VirtualFile? = null,
        editor: Editor? = null,
        contextProject: Project? = project,
    ) = DataContext { key ->
        when (key) {
            CommonDataKeys.PROJECT.name -> contextProject
            PlatformCoreDataKeys.SELECTED_ITEMS.name -> items
            CommonDataKeys.VIRTUAL_FILE_ARRAY.name -> files
            CommonDataKeys.VIRTUAL_FILE.name -> single
            CommonDataKeys.EDITOR.name -> editor
            else -> null
        }
    }

    private fun assertMenu(
        context: DataContext,
        filePath: String? = null,
        containingFolder: String? = null,
        folderPath: String? = null,
        snippet: DshReference? = null,
        place: String = ActionPlaces.PROJECT_VIEW_POPUP,
    ) {
        fun check(action: ReferenceAction, kind: ReferenceActionKind, expected: DshReference?) {
            val event = AnActionEvent.createEvent(action, context, null, place, ActionUiKind.POPUP, null)
            // Start in the opposite state to verify update actually changes both flags. Never invoke actionPerformed.
            event.presentation.isEnabledAndVisible = expected == null
            action.update(event)
            assertEquals("$kind visible", expected != null, event.presentation.isVisible)
            assertEquals("$kind enabled", expected != null, event.presentation.isEnabled)
            assertEquals("$kind reference", expected, event.project?.let { ReferenceResolver.resolve(event, it, kind) })
        }
        check(ReferFileAction(), ReferenceActionKind.FILE, filePath?.let { DshReference(it, DshReference.Kind.FILE) })
        check(ReferContainingFolderAction(), ReferenceActionKind.CONTAINING_FOLDER, containingFolder?.let { DshReference(it, DshReference.Kind.DIRECTORY) })
        check(ReferFolderAction(), ReferenceActionKind.FOLDER, folderPath?.let { DshReference(it, DshReference.Kind.DIRECTORY) })
        check(ReferCodeSnippetAction(), ReferenceActionKind.SNIPPET, snippet)
    }
}
