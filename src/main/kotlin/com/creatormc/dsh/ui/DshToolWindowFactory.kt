package com.creatormc.dsh.ui

import com.creatormc.dsh.settings.DshBundle
import com.creatormc.dsh.settings.DshConnectionMode
import com.creatormc.dsh.settings.DshProjectSessionService
import com.creatormc.dsh.settings.DshSessionController
import com.creatormc.dsh.settings.DshSessionStatus
import com.intellij.ide.ActivityTracker
import com.intellij.openapi.Disposable
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.CheckedDisposable
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.ui.AnimatedIcon
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBPanel
import com.intellij.ui.content.ContentFactory
import com.intellij.util.ui.JBUI
import java.awt.BorderLayout
import java.awt.event.HierarchyEvent
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import javax.swing.JComponent
import javax.swing.SwingConstants

/** Creates the browser lazily, only when the project tool window is actually visible. */
class DshToolWindowFactory internal constructor(
    private val browserSurfaceFactory: BrowserSurfaceFactory,
) : ToolWindowFactory, DumbAware {
    constructor() : this(FallbackBrowserSurfaceFactory(JcefBrowserSurfaceFactory))

    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        val lifetime = Disposer.newCheckedDisposable("DeepSeek Harness tool window")
        val controller = project.getService(DshProjectSessionService::class.java).controller
        val view = ToolWindowView(project, controller, browserSurfaceFactory, lifetime)
        val content = ContentFactory.getInstance().createContent(view.panel, "", false).apply {
            setDisposer(lifetime)
            isCloseable = false
        }
        val actions = DshToolWindowActions()
        toolWindow.setAdditionalGearActions(actions.gearActions)
        toolWindow.setTitleActions(actions.titleActions)
        view.register()
        Disposer.register(lifetime, controller.subscribe { status ->
            view.render(status)
            ActivityTracker.getInstance().inc() // The browser action may now have (or have lost) its URI.
        })
        view.panel.addHierarchyListener { event ->
            if (event.changeFlags and HierarchyEvent.SHOWING_CHANGED.toLong() != 0L && !lifetime.isDisposed) {
                controller.windowVisibilityChanged(view.panel.isShowing)
                if (view.panel.isShowing) view.render(controller.status)
            }
        }
        toolWindow.contentManager.addContent(content)
        controller.windowVisibilityChanged(view.panel.isShowing)
    }

    companion object {
        const val ID = "MyToolWindow" // Keep existing tool window layout and stripe preferences.
        private val viewRegistry = ConcurrentHashMap<Project, ToolWindowView>()

        internal fun activeBrowserView(project: Project): ToolWindowView.BrowserView? =
            viewRegistry[project]?.activeBrowserView()

        internal fun registerView(project: Project, view: ToolWindowView) {
            viewRegistry[project] = view
        }

        internal fun unregisterView(project: Project, view: ToolWindowView) {
            viewRegistry.remove(project, view)
        }
    }
}

internal class ToolWindowView(
    private val project: Project,
    private val controller: DshSessionController,
    private val browserFactory: BrowserSurfaceFactory,
    private val lifetime: CheckedDisposable,
) {
    val panel = JBPanel<JBPanel<*>>(BorderLayout())
    private var browser: BrowserView? = null

    init {
        Disposer.register(lifetime, Disposable { DshToolWindowFactory.unregisterView(project, this) })
    }

    fun register() {
        DshToolWindowFactory.registerView(project, this)
    }

    fun activeBrowserView(): BrowserView? = browser?.takeIf { it.surface.supportsDraftInsertion }

    fun render(status: DshSessionStatus) {
        when (status) {
            is DshSessionStatus.OpeningRemote -> showBrowser(status.id, status.uri, remotePending = true)
            is DshSessionStatus.Ready -> showBrowser(status.id, status.uri, remotePending = false)
            is DshSessionStatus.Starting -> showStatus(
                if (status.mode == DshConnectionMode.LOCAL) DshBundle.message("toolwindow.status.starting")
                else DshBundle.message("toolwindow.status.connecting"),
                busy = true,
            )
            is DshSessionStatus.NeedsConfiguration -> {
                discardBrowser()
                setContent(MissingSettingsPanel.create(status.mode) { openDshSettings(project) })
            }
            is DshSessionStatus.Failed -> showStatus(status.message)
            DshSessionStatus.StoppingLocal -> showStatus(DshBundle.message("toolwindow.status.stopping"), busy = true)
            DshSessionStatus.LocalStopFailed -> showStatus(DshBundle.message("process.error.stop.timeout"))
            DshSessionStatus.Disabled -> showStatus(DshBundle.message("toolwindow.status.disabled"))
            DshSessionStatus.Idle -> showStatus(DshBundle.message("toolwindow.status.stopped"))
        }
    }

    private fun showBrowser(id: Long, uri: URI, remotePending: Boolean) {
        val existing = browser
        if (existing?.id == id) {
            if (!remotePending) existing.removeProgress()
            return
        }
        discardBrowser()
        if (!panel.isShowing) {
            setContent(statusLabel(
                if (remotePending) DshBundle.message("toolwindow.status.connecting")
                else DshBundle.message("toolwindow.status.ready"),
                remotePending,
            ))
            return
        }

        val browserLifetime = Disposer.newCheckedDisposable(lifetime, "DeepSeek Harness browser session")
        try {
            val surface = browserFactory.create(browserLifetime)
            val view = BrowserView(id, browserLifetime, surface, remotePending)
            browser = view
            setContent(view.panel)
            if (remotePending) {
                surface.navigate(uri) { result ->
                    when (result) {
                        BrowserLoadResult.Loaded -> controller.remoteLoaded(id)
                        BrowserLoadResult.Unavailable -> controller.remoteFailed(id, DshBundle.message("browser.fallback"))
                        BrowserLoadResult.NetworkError -> controller.remoteFailed(id, DshBundle.message("remote.error.network"))
                        is BrowserLoadResult.HttpError -> controller.remoteFailed(
                            id, DshBundle.message("remote.error.http", result.statusCode.toString()),
                        )
                    }
                }
            } else {
                surface.navigate(uri)
            }
        } catch (_: Exception) {
            browserFailed(id, browserLifetime, remotePending)
        } catch (_: LinkageError) {
            browserFailed(id, browserLifetime, remotePending)
        }
    }

    private fun browserFailed(id: Long, browserLifetime: CheckedDisposable, remotePending: Boolean) {
        if (browser?.id == id) discardBrowser()
        else if (!browserLifetime.isDisposed) Disposer.dispose(browserLifetime)
        val message = DshBundle.message("browser.fallback")
        if (remotePending) controller.remoteFailed(id, message) else showStatus(message)
    }

    private fun showStatus(message: String, busy: Boolean = false) {
        discardBrowser()
        setContent(statusLabel(message, busy))
    }

    private fun discardBrowser() {
        val previous = browser ?: return
        browser = null
        panel.remove(previous.panel)
        Disposer.dispose(previous.lifetime)
    }

    private fun setContent(component: JComponent) {
        panel.removeAll()
        panel.add(component, BorderLayout.CENTER)
        panel.revalidate()
        panel.repaint()
    }

    internal class BrowserView internal constructor(
        val id: Long,
        val lifetime: Disposable,
        val surface: BrowserSurface,
        pending: Boolean,
    ) {
        private val progress = if (pending) statusLabel(DshBundle.message("toolwindow.status.connecting"), true) else null
        val panel = JBPanel<JBPanel<*>>(BorderLayout()).apply {
            progress?.let { add(it, BorderLayout.NORTH) }
            add(surface.component, BorderLayout.CENTER)
        }

        fun removeProgress() {
            progress?.takeIf { it.parent === panel }?.let {
                panel.remove(it)
                panel.revalidate()
                panel.repaint()
            }
        }
    }
}

private fun statusLabel(message: String, busy: Boolean): JBLabel = JBLabel(message, SwingConstants.CENTER).apply {
    border = JBUI.Borders.empty(8)
    if (busy) icon = AnimatedIcon.Default.INSTANCE
}
