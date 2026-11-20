package com.creatormc.dsh.settings

import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.process.OSProcessHandler
import com.intellij.execution.process.ProcessAdapter
import com.intellij.execution.process.ProcessEvent
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.ProjectManager
import com.intellij.openapi.util.Key
import com.intellij.util.concurrency.AppExecutorUtil
import com.creatormc.dsh.integration.DshReadyUrl
import java.io.File
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.swing.SwingUtilities

/** Owns only the DSH process launched for this IDE project. */
class DshProjectProcessService(private val project: Project) : Disposable {
    private val log = Logger.getInstance(DshProjectProcessService::class.java)
    private val listeners = CopyOnWriteArraySet<(Status) -> Unit>()
    private val current = AtomicReference<OSProcessHandler?>()
    private val timeoutFuture = AtomicReference<ScheduledFuture<*>?>()
    private val generation = AtomicReference(0L)
    private val disposed = AtomicBoolean(false)
    @Volatile private var status: Status = Status.Stopped

    fun currentStatus(): Status = status

    fun subscribe(listener: (Status) -> Unit): Disposable {
        listeners += listener
        dispatch(listener, status)
        return Disposable { listeners -= listener }
    }

    fun startIfEnabled() {
        val settings = DshSettingsService.getInstance().settings()
        DshProcessStatusPolicy.statusForSettings(settings)?.let(::publish) ?: start(settings)
    }

    fun restartWithCurrentSettings() {
        stop()
        val settings = DshSettingsService.getInstance().settings()
        if (disposed.get()) return
        DshProcessStatusPolicy.statusForSettings(settings)?.let(::publish) ?: start(settings)
    }

    fun stop() {
        generation.updateAndGet { it + 1 }
        timeoutFuture.getAndSet(null)?.cancel(true)
        val handler = current.getAndSet(null)
        if (handler != null && !handler.isProcessTerminated) {
            handler.destroyProcess()
            scheduleForcedTermination(handler)
        }
        if (!disposed.get()) publish(Status.Stopped)
    }

    override fun dispose() {
        if (!disposed.compareAndSet(false, true)) return
        generation.updateAndGet { it + 1 }
        timeoutFuture.getAndSet(null)?.cancel(true)
        val handler = current.getAndSet(null)
        if (handler != null && !handler.isProcessTerminated) {
            handler.destroyProcess()
            scheduleForcedTermination(handler)
        }
        listeners.clear()
    }

    private fun start(settings: DshSettingsState) {
        if (disposed.get()) return
        if (settings.dshExecutablePath.isBlank()) {
            publish(Status.NeedsConfiguration)
            return
        }
        val commandScript = File(settings.dshExecutablePath).absoluteFile

        val ticket = generation.updateAndGet { it + 1 }
        publish(Status.Starting)
        ApplicationManager.getApplication().executeOnPooledThread {
            try {
                if (disposed.get() || generation.get() != ticket) return@executeOnPooledThread
                val commandLine = GeneralCommandLine("cmd.exe")
                    .withParameters(DshSettingsValidator.commandInterpreterArguments(settings))
                    .withWorkDirectory(project.basePath?.takeIf { it.isNotBlank() } ?: commandScript.parent)
                    .withEnvironment(DshSettingsValidator.commandEnvironment(settings))
                    .withRedirectErrorStream(true)
                    .withParentEnvironmentType(GeneralCommandLine.ParentEnvironmentType.SYSTEM)
                val handler = OSProcessHandler(commandLine)
                if (disposed.get() || generation.get() != ticket) {
                    handler.destroyProcess()
                    return@executeOnPooledThread
                }
                if (!current.compareAndSet(null, handler)) {
                    handler.destroyProcess()
                    return@executeOnPooledThread
                }
                val outputTail = DshProcessOutputTail()
                handler.addProcessListener(object : ProcessAdapter() {
                    override fun onTextAvailable(event: ProcessEvent, outputType: Key<*>) {
                        outputTail.append(event.text)
                        val line = event.text.lineSequence().map(String::trim).firstOrNull { it.startsWith("dsh web:") }
                            ?: return
                        val announcedUrl = line.substringAfter("dsh web:").trim()
                        try {
                            val ready = DshReadyUrl.parse(announcedUrl)
                            if (generation.get() == ticket && current.get() === handler && !disposed.get()) {
                                timeoutFuture.getAndSet(null)?.cancel(true)
                                publish(Status.Ready(ready.uri))
                            }
                        } catch (failure: Exception) {
                            log.warn("Ignoring invalid DSH ready URL")
                            if (generation.get() == ticket && current.get() === handler && !disposed.get()) {
                                publish(Status.Failed(DshBundle.message("process.error.invalid.url")))
                                stopHandler(handler)
                            }
                        }
                    }

                    override fun processTerminated(event: ProcessEvent) {
                        current.compareAndSet(handler, null)
                        if (generation.get() == ticket && !disposed.get()) {
                            timeoutFuture.getAndSet(null)?.cancel(true)
                            val output = outputTail.snapshot()
                            val message = DshProcessDiagnostics.exitMessage(event.exitCode, output)
                            log.warn(message)
                            publish(Status.Failed(DshProcessDiagnostics.exitHtmlMessage(event.exitCode, output)))
                        }
                    }
                })
                handler.startNotify()
                timeoutFuture.getAndSet(
                    AppExecutorUtil.getAppScheduledExecutorService().schedule({
                        if (generation.get() == ticket && current.get() === handler && status == Status.Starting) {
                            publish(Status.Failed(DshBundle.message("process.error.timeout")))
                            stopHandler(handler)
                        }
                    }, STARTUP_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS),
                )?.cancel(true)
                if (handler.isProcessTerminated || status != Status.Starting) timeoutFuture.getAndSet(null)?.cancel(true)
            } catch (failure: Exception) {
                log.warn("Failed to start configured DSH command script", failure)
                if (generation.get() == ticket && !disposed.get()) {
                    publish(Status.Failed(DshBundle.message("process.error.start", failure.message ?: failure.javaClass.simpleName)))
                }
            }
        }
    }

    private fun stopHandler(handler: OSProcessHandler) {
        current.compareAndSet(handler, null)
        if (!handler.isProcessTerminated) {
            handler.destroyProcess()
            scheduleForcedTermination(handler)
        }
    }

    private fun scheduleForcedTermination(handler: OSProcessHandler) {
        AppExecutorUtil.getAppScheduledExecutorService().schedule({
            if (!handler.isProcessTerminated) {
                handler.process.destroyForcibly()
            }
        }, FORCED_TERMINATION_DELAY_MILLIS, TimeUnit.MILLISECONDS)
    }

    private fun publish(next: Status) {
        status = next
        listeners.forEach { listener -> dispatch(listener, next) }
    }

    private fun dispatch(listener: (Status) -> Unit, value: Status) {
        if (disposed.get()) return
        SwingUtilities.invokeLater {
            if (!disposed.get() && listener in listeners) listener(value)
        }
    }

    sealed class Status {
        data object Stopped : Status()
        data object Disabled : Status()
        data object Starting : Status()
        data object NeedsConfiguration : Status()
        data class Ready(val uri: java.net.URI) : Status()
        data class Failed(val message: String) : Status()
    }

    companion object {
        private const val STARTUP_TIMEOUT_MILLIS = 90_000L
        private const val FORCED_TERMINATION_DELAY_MILLIS = 1_500L

        fun restartForOpenProjects() {
            val projects = ProjectManager.getInstance().openProjects
            projects.forEach { project ->
                if (!project.isDisposed) project.getService(DshProjectProcessService::class.java).restartWithCurrentSettings()
            }
        }
    }
}
