package com.creatormc.dsh.settings

/** Coordinates the one-shot destroy request and bounded escalation for a managed process. */
internal class DshProcessTermination(
    private val isTerminated: () -> Boolean,
    private val destroy: () -> Unit,
    private val waitFor: (Long) -> Boolean,
    private val destroyForcibly: () -> Unit,
    private val waitMillis: Long,
) {
    @Volatile
    var stopping: Boolean = false
        private set

    private var destroyRequested = false

    @Synchronized
    fun request() {
        stopping = true
        if (destroyRequested) return
        destroyRequested = true
        if (!isTerminated()) destroy()
    }

    fun terminate(): Boolean {
        val destroyFailed = try {
            request()
            false
        } catch (_: Exception) {
            true
        }
        if (isTerminated()) return true
        if (destroyFailed || !waitFor(waitMillis)) {
            destroyForcibly()
            if (!waitFor(waitMillis)) return false
        }
        return true
    }
}
