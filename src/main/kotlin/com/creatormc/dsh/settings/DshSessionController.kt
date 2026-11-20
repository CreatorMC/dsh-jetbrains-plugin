package com.creatormc.dsh.settings

import com.intellij.openapi.Disposable
import java.net.URI

internal sealed interface DshSessionStatus {
    data object Idle : DshSessionStatus
    data object Disabled : DshSessionStatus
    data object StoppingLocal : DshSessionStatus
    data object LocalStopFailed : DshSessionStatus
    data class NeedsConfiguration(val mode: DshConnectionMode) : DshSessionStatus
    data class Starting(val mode: DshConnectionMode) : DshSessionStatus
    data class OpeningRemote(val id: Long, val uri: URI) : DshSessionStatus
    data class Ready(val id: Long, val mode: DshConnectionMode, val uri: URI) : DshSessionStatus
    data class Failed(val mode: DshConnectionMode, val message: String) : DshSessionStatus
}

/** One session per project. All inputs and callbacks are delivered on the EDT by the adapters. */
internal class DshSessionController(
    initialSettings: DshSettingsState,
    private val launchLocal: (DshSettingsState, (DshProcessEvent) -> Unit) -> Unit,
    private val stopLocal: ((Boolean) -> Unit) -> Unit,
    private val resolveRemote: (DshSettingsState, (String?) -> Unit) -> Unit,
    private val scheduleRemoteTimeout: (() -> Unit) -> Disposable,
) : Disposable {
    private val listeners = mutableSetOf<(DshSessionStatus) -> Unit>()
    private var saved = initialSettings.copyState()
    private var windowVisible = false
    private var autoPending = true
    private var nextId = 0L
    private var attempt: Attempt? = null
    private var localProcess = LocalProcess.NONE
    private var statusWhenIdle = idleStatus(saved)
    private var disposed = false

    var status: DshSessionStatus = statusWhenIdle
        private set

    fun subscribe(listener: (DshSessionStatus) -> Unit): Disposable {
        if (disposed) return Disposable {}
        listeners += listener
        listener(status)
        return Disposable { listeners -= listener }
    }

    fun windowVisibilityChanged(visible: Boolean) {
        if (disposed || windowVisible == visible) return
        windowVisible = visible
        startAutomaticallyIfPending()
    }

    fun startManually(settings: DshSettingsState, address: DshRemoteAddress? = null) {
        if (disposed) return
        autoPending = false
        start(settings, address)
    }

    fun stop() {
        if (disposed) return
        autoPending = false
        endAttempt(idleStatus(saved))
    }

    fun settingsChanged(settings: DshSettingsState, updatedRemoteAddress: DshRemoteAddress?) {
        if (disposed) return
        val previous = saved
        saved = settings.copyState()
        val targetChanged = !previous.sameTargetAs(saved)
        val autoChanged = previous.autoStartOnProjectOpen != saved.autoStartOnProjectOpen
        if (!targetChanged && !autoChanged) return

        val active = attempt
        if (targetChanged && active != null && !active.matches(saved, updatedRemoteAddress)) {
            endAttempt(idleStatus(saved))
        }
        if (attempt == null) {
            autoPending = saved.autoStartOnProjectOpen && (autoPending || targetChanged || autoChanged)
            statusWhenIdle = idleStatus(saved)
            if (localProcess == LocalProcess.NONE) publish(statusWhenIdle)
            startAutomaticallyIfPending()
        }
    }

    /** Only the tool window can confirm the initial main-frame navigation. */
    fun remoteLoaded(id: Long) {
        val opening = status as? DshSessionStatus.OpeningRemote ?: return
        val current = attempt?.takeIf { it.id == id && opening.id == id } ?: return
        current.cancelTimeout()
        publish(DshSessionStatus.Ready(id, DshConnectionMode.REMOTE, opening.uri))
    }

    fun remoteFailed(id: Long, message: String) {
        if ((status as? DshSessionStatus.OpeningRemote)?.id == id) fail(id, message)
    }

    override fun dispose() {
        if (disposed) return
        disposed = true
        listeners.clear()
        clearAttempt()
        if (localProcess == LocalProcess.RUNNING || localProcess == LocalProcess.STOP_FAILED) stopLocal { }
    }

    private fun startAutomaticallyIfPending() {
        if (!windowVisible || !autoPending || attempt != null || localProcess != LocalProcess.NONE) return
        autoPending = false
        if (saved.autoStartOnProjectOpen && !saved.isUnconfigured()) start(saved, null)
    }

    private fun start(settings: DshSettingsState, explicitAddress: DshRemoteAddress?) {
        // Validate before replacing a working session. Each backend receives only its own mode's input.
        val mode = settings.connectionMode
        if (explicitAddress == null && settings.isUnconfigured()) {
            if (attempt == null) publish(DshSessionStatus.NeedsConfiguration(mode))
            return
        }
        if (mode == DshConnectionMode.LOCAL) {
            DshSettingsValidator.validate(settings, checkHomeDirectory = false)?.let {
                if (attempt == null) publish(DshSessionStatus.Failed(mode, it))
                return
            }
        }

        val next = Attempt(++nextId, settings.copyState(), explicitAddress)
        clearAttempt()
        attempt = next
        publish(DshSessionStatus.Starting(mode))
        if (attempt !== next) return
        if (localProcess == LocalProcess.NONE) beginAttempt(next) else stopPreviousLocal()
    }

    private fun beginAttempt(next: Attempt) {
        when (next.mode) {
            DshConnectionMode.LOCAL -> {
                localProcess = LocalProcess.RUNNING
                launchLocal(next.settings) { event ->
                    if (attempt !== next) return@launchLocal
                    when (event) {
                        is DshProcessEvent.Ready -> publish(DshSessionStatus.Ready(next.id, next.mode, event.uri))
                        is DshProcessEvent.Failed -> fail(next.id, event.message)
                    }
                }
            }
            DshConnectionMode.REMOTE -> {
                next.timeout = scheduleRemoteTimeout {
                    if (attempt === next && status !is DshSessionStatus.Ready) {
                        fail(next.id, DshBundle.message("remote.error.timeout"))
                    }
                }
                val explicitAddress = next.remoteAddress
                if (explicitAddress != null) {
                    openRemote(next, explicitAddress)
                } else {
                    resolveRemote(next.settings) { text ->
                        if (attempt !== next) return@resolveRemote
                        val address = text?.let(DshRemoteAddress::parse)
                        when {
                            text == null -> fail(next.id, DshBundle.message("remote.error.credentials"))
                            address == null -> fail(next.id, DshBundle.message("settings.error.remote.url"))
                            else -> openRemote(next, address)
                        }
                    }
                }
            }
        }
    }

    private fun openRemote(current: Attempt, address: DshRemoteAddress) {
        if (attempt !== current) return
        current.remoteAddress = address
        publish(DshSessionStatus.OpeningRemote(current.id, address.uri))
    }

    private fun fail(id: Long, message: String) {
        val current = attempt?.takeIf { it.id == id } ?: return
        endAttempt(DshSessionStatus.Failed(current.mode, message))
    }

    private fun endAttempt(next: DshSessionStatus) {
        clearAttempt()
        statusWhenIdle = next
        if (localProcess == LocalProcess.NONE) {
            publish(next)
        } else {
            publish(DshSessionStatus.StoppingLocal)
            stopPreviousLocal()
        }
    }

    private fun clearAttempt() {
        attempt?.cancelTimeout()
        attempt = null
    }

    private fun stopPreviousLocal() {
        if (localProcess == LocalProcess.NONE || localProcess == LocalProcess.STOPPING) return
        localProcess = LocalProcess.STOPPING
        stopLocal { stopped ->
            if (disposed) return@stopLocal
            if (!stopped) {
                localProcess = LocalProcess.STOP_FAILED
                clearAttempt()
                publish(DshSessionStatus.LocalStopFailed)
                return@stopLocal
            }
            localProcess = LocalProcess.NONE
            val next = attempt
            if (next == null) {
                publish(statusWhenIdle)
                startAutomaticallyIfPending()
            } else {
                beginAttempt(next)
            }
        }
    }

    private fun publish(next: DshSessionStatus) {
        if (status == next) return
        status = next
        // A view may synchronously report a failure (e.g. unavailable browser).
        for (listener in listeners.toList()) {
            if (status !== next) break
            if (listener in listeners) listener(next)
        }
    }

    private enum class LocalProcess { NONE, RUNNING, STOPPING, STOP_FAILED }

    private class Attempt(val id: Long, val settings: DshSettingsState, explicitAddress: DshRemoteAddress?) {
        val mode = settings.connectionMode
        val hasExplicitAddress = explicitAddress != null
        var remoteAddress = explicitAddress
        var timeout: Disposable? = null

        fun cancelTimeout() {
            timeout?.dispose()
            timeout = null
        }

        fun matches(saved: DshSettingsState, updatedRemoteAddress: DshRemoteAddress?): Boolean =
            mode == saved.connectionMode && when (mode) {
                DshConnectionMode.LOCAL -> settings.sameTargetAs(saved)
                DshConnectionMode.REMOTE -> if (updatedRemoteAddress != null) {
                    remoteAddress?.uri == updatedRemoteAddress.uri
                } else {
                    !hasExplicitAddress && settings.sameTargetAs(saved)
                }
            }
    }

    private companion object {
        fun idleStatus(settings: DshSettingsState): DshSessionStatus = when {
            settings.isUnconfigured() -> DshSessionStatus.NeedsConfiguration(settings.connectionMode)
            !settings.autoStartOnProjectOpen -> DshSessionStatus.Disabled
            else -> DshSessionStatus.Idle
        }
    }
}

private fun DshSettingsState.isUnconfigured(): Boolean = when (connectionMode) {
    DshConnectionMode.LOCAL -> dshExecutablePath.isBlank()
    DshConnectionMode.REMOTE -> remoteAddress.isBlank()
}

private fun DshSettingsState.sameTargetAs(other: DshSettingsState): Boolean =
    connectionMode == other.connectionMode && when (connectionMode) {
        DshConnectionMode.LOCAL -> dshExecutablePath == other.dshExecutablePath && port == other.port && dshHome == other.dshHome
        DshConnectionMode.REMOTE -> remoteAddress == other.remoteAddress &&
            remoteAddressHasPrivateSuffix == other.remoteAddressHasPrivateSuffix &&
            remoteAddressCredentialId == other.remoteAddressCredentialId
    }
