package com.creatormc.dsh.settings

import com.creatormc.dsh.ui.DshToolWindowFactory
import com.intellij.openapi.Disposable
import com.intellij.openapi.options.Configurable
import com.intellij.openapi.options.ConfigurationException
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.progress.Task
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.ToolWindowManager
import javax.swing.JComponent

/** Preferences are shared, while the manual controls act on the project that opened Settings. */
class DshSettingsConfigurable(private val project: Project) : Configurable {
    private val settings get() = DshSettingsService.getInstance()
    private val controller: DshSessionController?
        get() = if (project.isDefault || project.isDisposed) null
        else project.getService(DshProjectSessionService::class.java).controller
    private var form: DshSettingsForm? = null
    private var subscription: Disposable? = null

    override fun getDisplayName(): String = DshBundle.message("settings.name")

    override fun createComponent(): JComponent {
        form?.let { return it.panel }
        val session = controller
        val view = DshSettingsForm(project, session != null, ::performAction)
        form = view
        view.reset(settings.settings())
        subscription = session?.subscribe(view::render)
        return view.panel
    }

    override fun isModified(): Boolean {
        val view = form ?: return false
        val saved = settings.settings()
        return view.readSettings(saved) != saved || view.editedRemoteText() != null
    }

    override fun reset() {
        form?.let { view ->
            view.reset(settings.settings())
            controller?.let { view.render(it.status) }
        }
    }

    override fun apply() {
        val view = form ?: return
        val service = settings
        val previous = service.settings()
        val draft = view.readSettings(previous)
        if (draft.connectionMode == DshConnectionMode.LOCAL) {
            DshSettingsValidator.validate(draft, checkHomeDirectory = false)?.let { throw ConfigurationException(it) }
        }
        val edited = view.editedRemoteText()
        val address = edited?.takeUnless(String::isBlank)?.let {
            DshRemoteAddress.parse(it) ?: throw ConfigurationException(DshBundle.message("settings.error.remote.url"))
        }
        if (edited != null) {
            try {
                if (previous.remoteAddressHasPrivateSuffix || address?.privateSuffix != null) {
                    // Password Safe can use an OS keychain. Keep that I/O off the EDT without allowing a partial save.
                    ProgressManager.getInstance().run(object : Task.WithResult<Unit, DshRemoteAddressStorageException>(
                        project, DshBundle.message("settings.remote.saving"), false,
                    ) {
                        override fun compute(indicator: ProgressIndicator) = service.saveRemoteAddress(draft, address)
                    })
                } else {
                    service.saveRemoteAddress(draft, address)
                }
            } catch (_: DshRemoteAddressStorageException) {
                throw ConfigurationException(DshBundle.message("settings.error.remote.save"))
            }
        }
        if (draft != previous) {
            service.loadState(draft)
            DshProjectSessionService.notifySettingsChanged(service.settings(), address)
        }
        reset()
    }

    override fun disposeUIResources() {
        subscription?.dispose()
        subscription = null
        form = null
    }

    private fun performAction(mode: DshConnectionMode) {
        val view = form ?: return
        val session = controller ?: return
        if (session.status.activeMode() == mode) {
            session.stop()
            return
        }

        val draft = view.readSettings(settings.settings())
        if (draft.connectionMode != mode) return
        val explicitAddress = if (mode == DshConnectionMode.REMOTE) {
            val edited = view.editedRemoteText()
            if ((edited ?: draft.remoteAddress).isBlank()) {
                view.showError(mode, DshBundle.message("settings.error.remote.empty"))
                return
            }
            edited?.let(DshRemoteAddress::parse).also {
                if (edited != null && it == null) {
                    view.showError(mode, DshBundle.message("settings.error.remote.url"))
                    return
                }
            }
        } else {
            val error = if (draft.dshExecutablePath.isBlank()) DshBundle.message("process.error.command.path")
                else DshSettingsValidator.validate(draft, checkHomeDirectory = false)
            if (error != null) {
                view.showError(mode, error)
                return
            }
            null
        }

        val manager = ToolWindowManager.getInstance(project)
        // Reserve the manual session before showing the window so its first-show auto action cannot take over.
        session.startManually(draft, explicitAddress)
        val window = manager.getToolWindow(DshToolWindowFactory.ID)
        if (window != null) window.show()
        else manager.invokeLater {
            if (!project.isDisposed && session.status.activeMode() == mode) {
                manager.getToolWindow(DshToolWindowFactory.ID)?.show()
            }
        }
    }
}
