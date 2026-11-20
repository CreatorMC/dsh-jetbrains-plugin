package com.creatormc.dsh.settings

import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.ProjectManager
import com.intellij.util.concurrency.AppExecutorUtil
import java.util.concurrent.TimeUnit
import javax.swing.SwingUtilities

/** Platform adapter for the EDT-confined session controller. */
internal class DshProjectSessionService(private val project: Project) : Disposable {
    private val settings = DshSettingsService.getInstance()
    @Volatile private var disposed = false

    val controller = DshSessionController(
        initialSettings = settings.settings(),
        launchLocal = { config, callback ->
            project.getService(DshProjectProcessService::class.java).start(config) { event ->
                onEdt { callback(event) }
            }
        },
        stopLocal = { callback ->
            if (!project.isDisposed) {
                val process = project.getServiceIfCreated(DshProjectProcessService::class.java)
                if (process == null) callback(true) else process.stop { stopped -> onEdt { callback(stopped) } }
            }
        },
        resolveRemote = { config, callback ->
            ApplicationManager.getApplication().executeOnPooledThread {
                val text = settings.remoteAddressText(config)
                onEdt { callback(text) }
            }
        },
        scheduleRemoteTimeout = { callback ->
            val future = AppExecutorUtil.getAppScheduledExecutorService().schedule(
                { onEdt(callback) }, REMOTE_TIMEOUT_SECONDS, TimeUnit.SECONDS,
            )
            Disposable { future.cancel(false) }
        },
    )

    override fun dispose() {
        disposed = true
        if (SwingUtilities.isEventDispatchThread()) controller.dispose()
        else SwingUtilities.invokeLater(controller::dispose)
    }

    private fun onEdt(action: () -> Unit) {
        SwingUtilities.invokeLater {
            if (!disposed && !project.isDisposed) action()
        }
    }

    companion object {
        private const val REMOTE_TIMEOUT_SECONDS = 30L

        fun notifySettingsChanged(settings: DshSettingsState, updatedRemoteAddress: DshRemoteAddress?) {
            for (project in ProjectManager.getInstance().openProjects) {
                if (!project.isDisposed) {
                    project.getServiceIfCreated(DshProjectSessionService::class.java)
                        ?.controller?.settingsChanged(settings, updatedRemoteAddress)
                }
            }
        }
    }
}
