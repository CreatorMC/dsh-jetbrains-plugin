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

/** A disk-backed project: the production resolver requires a local file below project.baseDir. */
class ProjectViewReferenceActionTest : HeavyPlatformTestCase() {
    private val root get() = getOrCreateProjectBaseDir()
    private lateinit var folder: VirtualFile
    private lateinit var file: VirtualFile
    private lateinit var fileNode: PsiFileNode
    private lateinit var folderNode: PsiDirectoryNode

    override fun setUp() {
        super.setUp()
        folder = VfsTestUtil.createDir(root, "refs")
        file = VfsTestUtil.createFile(folder, "example.txt")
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

    // Exact key presence is part of the contract. No IDE data rules may synthesize an absent key here.
    private fun context(items: Array<out Any>? = null, files: Array<VirtualFile>? = null, single: VirtualFile? = null) =
        DataContext { key ->
            when (key) {
                CommonDataKeys.PROJECT.name -> project
                PlatformCoreDataKeys.SELECTED_ITEMS.name -> items
                CommonDataKeys.VIRTUAL_FILE_ARRAY.name -> files
                CommonDataKeys.VIRTUAL_FILE.name -> single
                else -> null
            }
        }

    private fun assertMenu(context: DataContext, filePath: String? = null, containingFolder: String? = null, folderPath: String? = null) {
        fun check(action: ReferenceAction, kind: ReferenceActionKind, expected: DshReference?) {
            val event = AnActionEvent.createEvent(action, context, null, ActionPlaces.PROJECT_VIEW_POPUP, ActionUiKind.POPUP, null)
            // Start in the opposite state to verify update actually changes both flags. Never invoke actionPerformed.
            event.presentation.isEnabledAndVisible = expected == null
            action.update(event)
            assertEquals("$kind visible", expected != null, event.presentation.isVisible)
            assertEquals("$kind enabled", expected != null, event.presentation.isEnabled)
            assertEquals("$kind reference", expected, ReferenceResolver.resolve(event, project, kind))
        }
        check(ReferFileAction(), ReferenceActionKind.FILE, filePath?.let { DshReference(it, DshReference.Kind.FILE) })
        check(ReferContainingFolderAction(), ReferenceActionKind.CONTAINING_FOLDER, containingFolder?.let { DshReference(it, DshReference.Kind.DIRECTORY) })
        check(ReferFolderAction(), ReferenceActionKind.FOLDER, folderPath?.let { DshReference(it, DshReference.Kind.DIRECTORY) })
        check(ReferCodeSnippetAction(), ReferenceActionKind.SNIPPET, null)
    }
}
