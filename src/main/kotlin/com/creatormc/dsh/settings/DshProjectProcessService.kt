package com.creatormc.dsh.settings

import com.creatormc.dsh.integration.DshReadyUrl
import com.intellij.execution.process.OSProcessHandler
import com.intellij.execution.process.ProcessEvent
import com.intellij.execution.process.ProcessListener
import com.intellij.openapi.Disposable
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Key
import com.intellij.util.concurrency.AppExecutorUtil
import com.intellij.util.io.BaseOutputReader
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
    private val lifecycleLock = Any()
    @Volatile private var disposed = false

    // Accessed only on the worker. Retain a stopping process until it actually exits.
    private var current: Run? = null
    // Published so dispose can request process-tree termination before the worker drains.
    @Volatile private var activeRun: Run? = null

    fun start(settings: DshSettingsState, onEvent: (DshProcessEvent) -> Unit) {
        val ticket = synchronized(lifecycleLock) {
            if (disposed) return
            generation.incrementAndGet()
        }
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
                log.warn("Failed to start the configured DSH command", failure)
                if (isCurrent(ticket)) {
                    onEvent(DshProcessEvent.Failed(DshBundle.message("process.error.start", failure.message ?: failure.javaClass.simpleName)))
                }
            }
        }
    }

    fun stop(onStopped: (Boolean) -> Unit) {
        synchronized(lifecycleLock) {
            if (disposed) {
                onStopped(true)
                return
            }
            generation.incrementAndGet()
        }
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
        synchronized(lifecycleLock) {
            if (disposed) return
            disposed = true
            generation.incrementAndGet()
        }

        // Request termination immediately, then let the worker perform bounded waiting and escalation.
        // The executor is shut down only after this cleanup task has been accepted.
        activeRun?.let { run ->
            runCatching { run.termination.request() }
                .onFailure { log.warn("Failed to request termination of the local DSH process", it) }
        }
        try {
            worker.execute {
                current?.let { run ->
                    try {
                        if (!terminate(run)) log.warn("Local DSH process did not exit during project disposal")
                    } catch (failure: Exception) {
                        log.warn("Failed to terminate the local DSH process during project disposal", failure)
                    }
                }
            }
        } catch (failure: RejectedExecutionException) {
            log.warn("Could not schedule local DSH process cleanup during project disposal", failure)
        } finally {
            worker.shutdown()
        }
    }

    private fun launch(settings: DshSettingsState, ticket: Long, onEvent: (DshProcessEvent) -> Unit) {
        val handler = object : OSProcessHandler(localDshCommandLine(settings, project.basePath)) {
            override fun readerOptions(): BaseOutputReader.Options = BaseOutputReader.Options.forMostlySilentProcess()
        }
        val run = Run(ticket, handler)
        current = run
        activeRun = run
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
                    if (activeRun === run) activeRun = null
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
        run.timeout?.cancel(false)
        val stopped = run.termination.terminate()
        if (stopped) {
            if (current === run) current = null
            if (activeRun === run) activeRun = null
        }
        return stopped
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
        val termination = DshProcessTermination(
            isTerminated = { handler.isProcessTerminated },
            destroy = { handler.destroyProcess() }, // OSProcessHandler terminates the process tree by default.
            waitFor = handler::waitFor,
            destroyForcibly = {
                handler.process.toHandle().descendants().forEach { it.destroyForcibly() }
                handler.process.destroyForcibly()
            },
            waitMillis = TERMINATION_WAIT_MILLIS,
        )
        var timeout: ScheduledFuture<*>? = null
        var ready = false
        val stopping: Boolean
            get() = termination.stopping
    }

    private companion object {
        const val STARTUP_TIMEOUT_MILLIS = 90_000L
        const val TERMINATION_WAIT_MILLIS = 1_500L
    }
}
