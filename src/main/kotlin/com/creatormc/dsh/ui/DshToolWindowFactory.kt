package com.creatormc.dsh.ui

import com.creatormc.dsh.settings.DshBundle
import com.creatormc.dsh.settings.DshProjectProcessService
import com.creatormc.dsh.settings.DshSettingsConfigurable
import com.intellij.openapi.options.ShowSettingsUtil
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.ui.content.ContentFactory
import java.awt.BorderLayout
import java.awt.event.HierarchyEvent
import java.awt.event.HierarchyListener
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.SwingConstants

/** Creates the DeepSeek Harness browser panel lazily when the user first opens it. */
class DshToolWindowFactory internal constructor(
    private val browserSurfaceFactory: BrowserSurfaceFactory,
) : ToolWindowFactory {
    constructor() : this(FallbackBrowserSurfaceFactory(JcefBrowserSurfaceFactory))

    override fun shouldBeAvailable(project: Project): Boolean = true

    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        val panel = JPanel(BorderLayout())
        panel.add(JLabel(DshBundle.message("toolwindow.status.starting"), SwingConstants.CENTER), BorderLayout.CENTER)
        val windowContent = ContentFactory.getInstance().createContent(panel, "", false)
        val contentLifetime = Disposer.newDisposable("DeepSeekHarnessToolWindowContent")
        windowContent.setDisposer(contentLifetime)
        val processService = project.getService(DshProjectProcessService::class.java)
        var browserSurface: BrowserSurface? = null
        var lastReadyUrl: java.net.URI? = null
        fun showBrowser(uri: java.net.URI?) {
            val existing = browserSurface
            if (existing != null) {
                if (existing.component.parent !== panel) {
                    panel.removeAll()
                    panel.add(existing.component, BorderLayout.CENTER)
                    panel.revalidate()
                    panel.repaint()
                }
                if (uri != null) existing.navigate(uri)
                return
            }
            val created = browserSurfaceFactory.create(contentLifetime)
            browserSurface = created
            panel.removeAll()
            panel.add(created.component, BorderLayout.CENTER)
            if (uri != null) created.navigate(uri)
            panel.revalidate()
            panel.repaint()
        }

        fun showMissingSettings() {
            panel.removeAll()
            panel.add(MissingSettingsPanel.create {
                ShowSettingsUtil.getInstance().showSettingsDialog(project, DshSettingsConfigurable::class.java)
            }, BorderLayout.CENTER)
            panel.revalidate()
            panel.repaint()
        }

        val updateStatus: (DshProjectProcessService.Status) -> Unit = { status ->
            when (status) {
                is DshProjectProcessService.Status.Ready -> {
                    lastReadyUrl = status.uri
                    if (panel.isShowing) showBrowser(status.uri)
                    else setPanelMessage(panel, DshBundle.message("toolwindow.status.ready"))
                }
                DshProjectProcessService.Status.Starting -> setPanelMessage(panel, DshBundle.message("toolwindow.status.starting"))
                DshProjectProcessService.Status.NeedsConfiguration -> showMissingSettings()
                DshProjectProcessService.Status.Disabled -> setPanelMessage(panel, DshBundle.message("toolwindow.status.disabled"))
                DshProjectProcessService.Status.Stopped -> setPanelMessage(panel, DshBundle.message("toolwindow.status.stopped"))
                is DshProjectProcessService.Status.Failed -> setPanelMessage(panel, status.message)
            }
        }
        val processSubscription = processService.subscribe(updateStatus)
        Disposer.register(contentLifetime, processSubscription)

        val browserInitializer = object : HierarchyListener {
            override fun hierarchyChanged(event: HierarchyEvent) {
                if (event.changeFlags and HierarchyEvent.SHOWING_CHANGED.toLong() == 0L || !panel.isShowing) return
                val readyUrl = lastReadyUrl ?: return
                panel.removeHierarchyListener(this)
                // JCEF native resources are created only once the tool window is actually shown.
                showBrowser(readyUrl)
            }
        }
        panel.addHierarchyListener(browserInitializer)
        toolWindow.contentManager.addContent(windowContent)
    }

    private fun setPanelMessage(panel: JPanel, message: String) {
        panel.removeAll()
        panel.add(JLabel(message, SwingConstants.CENTER), BorderLayout.CENTER)
        panel.revalidate()
        panel.repaint()
    }
}
