package com.creatormc.dsh.settings

import com.creatormc.dsh.integration.DshReadyUrl
import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.process.OSProcessHandler
import com.intellij.execution.process.ProcessEvent
import com.intellij.execution.process.ProcessListener
import com.intellij.openapi.Disposable
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Key
import com.intellij.util.concurrency.AppExecutorUtil
import java.io.File
import java.net.URI
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

internal sealed interface DshProcessEvent {
    data class Ready(val uri: URI) : DshProcessEvent
    data class Failed(val message: String) : DshProcessEvent
}

/** Owns the local process only. Launch, callbacks and termination are serialized off the EDT. */
internal class DshProjectProcessService(private val project: Project) : Disposable {
    private val log = Logger.getInstance(DshProjectProcessService::class.java)
    private val worker = AppExecutorUtil.createBoundedApplicationPoolExecutor("DeepSeek Harness process", 1)
    private val generation = AtomicLong()
    @Volatile private var disposed = false

    // Accessed only on the worker. Retain a stopping process until it actually exits.
    private var current: Run? = null

    fun start(settings: DshSettingsState, onEvent: (DshProcessEvent) -> Unit) {
        val ticket = generation.incrementAndGet()
        submit {
            if (!isCurrent(ticket)) return@submit
            try {
                if (current?.let { !terminate(it) } == true) {
                    onEvent(DshProcessEvent.Failed(DshBundle.message("process.error.stop.timeout")))
                    return@submit
                }
                if (!isCurrent(ticket)) return@submit
                DshSettingsValidator.validate(settings)?.let {
                    onEvent(DshProcessEvent.Failed(it))
                    return@submit
                }
                if (isCurrent(ticket)) launch(settings, ticket, onEvent)
            } catch (failure: Exception) {
                current?.takeIf { it.ticket == ticket }?.let(::terminate)
                log.warn("Failed to start the configured DSH command script", failure)
                if (isCurrent(ticket)) {
                    onEvent(DshProcessEvent.Failed(DshBundle.message("process.error.start", failure.message ?: failure.javaClass.simpleName)))
                }
            }
        }
    }

    fun stop(onStopped: (Boolean) -> Unit) {
        generation.incrementAndGet()
        submit {
            val stopped = try {
                current?.let(::terminate) ?: true
            } catch (failure: Exception) {
                log.warn("Failed to stop the local DSH process", failure)
                false
            }
            onStopped(stopped)
        }
    }

    override fun dispose() {
        disposed = true
        generation.incrementAndGet()
        submit { current?.let(::terminate) }
        worker.shutdown()
    }

    private fun launch(settings: DshSettingsState, ticket: Long, onEvent: (DshProcessEvent) -> Unit) {
        val script = File(settings.dshExecutablePath).absoluteFile
        val commandLine = GeneralCommandLine("cmd.exe")
            .withParameters(DshSettingsValidator.commandInterpreterArguments(settings))
            .withWorkDirectory(project.basePath?.takeIf { it.isNotBlank() } ?: script.parent)
            .withEnvironment(DshSettingsValidator.commandEnvironment(settings))
            .withRedirectErrorStream(true)
            .withParentEnvironmentType(GeneralCommandLine.ParentEnvironmentType.SYSTEM)
        val run = Run(ticket, OSProcessHandler(commandLine))
        current = run
        val outputTail = DshProcessOutputTail()
        run.handler.addProcessListener(object : ProcessListener {
            override fun onTextAvailable(event: ProcessEvent, outputType: Key<*>) {
                outputTail.append(event.text)
                val line = event.text.lineSequence().map(String::trim).firstOrNull { it.startsWith("dsh web:") } ?: return
                submit {
                    if (!acceptsEvents(run) || run.ready) return@submit
                    val ready = runCatching { DshReadyUrl.parse(line.substringAfter("dsh web:").trim()) }.getOrNull()
                    if (ready == null) {
                        log.warn("Ignoring invalid DSH ready URL")
                        onEvent(DshProcessEvent.Failed(DshBundle.message("process.error.invalid.url")))
                        terminate(run)
                    } else {
                        run.ready = true
                        run.timeout?.cancel(false)
                        onEvent(DshProcessEvent.Ready(ready.uri))
                    }
                }
            }

            override fun processTerminated(event: ProcessEvent) {
                val exitCode = event.exitCode
                submit {
                    if (current !== run) return@submit
                    val unexpected = acceptsEvents(run)
                    current = null
                    run.timeout?.cancel(false)
                    if (unexpected) {
                        val output = outputTail.snapshot()
                        log.warn(DshProcessDiagnostics.exitMessage(exitCode, output))
                        onEvent(DshProcessEvent.Failed(DshProcessDiagnostics.exitHtmlMessage(exitCode, output)))
                    }
                }
            }
        })
        run.handler.startNotify()
        if (!isCurrent(ticket)) {
            terminate(run)
            return
        }
        run.timeout = AppExecutorUtil.getAppScheduledExecutorService().schedule({
            submit {
                if (acceptsEvents(run) && !run.ready) {
                    onEvent(DshProcessEvent.Failed(DshBundle.message("process.error.timeout")))
                    terminate(run)
                }
            }
        }, STARTUP_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
    }

    private fun terminate(run: Run): Boolean {
        run.stopping = true
        run.timeout?.cancel(false)
        val handler = run.handler
        if (!handler.isProcessTerminated) {
            handler.destroyProcess() // OSProcessHandler terminates the process tree by default.
            if (!handler.waitFor(TERMINATION_WAIT_MILLIS)) {
                handler.process.destroyForcibly()
                if (!handler.waitFor(TERMINATION_WAIT_MILLIS)) return false
            }
        }
        if (current === run) current = null
        return true
    }

    private fun isCurrent(ticket: Long): Boolean = !disposed && generation.get() == ticket

    private fun acceptsEvents(run: Run): Boolean = current === run && !run.stopping && isCurrent(run.ticket)

    private fun submit(action: () -> Unit) {
        try {
            worker.execute(action)
        } catch (failure: RejectedExecutionException) {
            if (!disposed) throw failure
        }
    }

    private class Run(val ticket: Long, val handler: OSProcessHandler) {
        var timeout: ScheduledFuture<*>? = null
        var ready = false
        var stopping = false
    }

    private companion object {
        const val STARTUP_TIMEOUT_MILLIS = 90_000L
        const val TERMINATION_WAIT_MILLIS = 1_500L
    }
}
