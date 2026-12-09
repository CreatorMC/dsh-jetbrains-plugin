package com.creatormc.dsh.ui

import java.net.URI
import java.util.concurrent.atomic.AtomicReference
import javax.swing.SwingUtilities

/** 通过浏览器生命周期通知，在原生浏览器就绪后仅加载一次初始 URI。 */
internal class BrowserInitialNavigation(
    private val load: BrowserLoadObserver,
    private val loadUri: (URI) -> Unit,
) {
    private enum class Phase { WAITING, READY, CLOSED }
    private data class State(val phase: Phase, val pendingUri: URI? = null)

    private val state = AtomicReference(State(Phase.WAITING))
    val isReady: Boolean get() = !load.isDisposed && state.get().phase == Phase.READY

    fun navigate(uri: URI, onResult: ((BrowserLoadResult) -> Unit)?) {
        if (!load.start(onResult)) return
        // 生命周期通知可能来自 CEF 线程。就绪状态和待加载 URI 一起更新，避免遗漏加载请求。
        val next = state.updateAndGet {
            if (it.phase == Phase.CLOSED) it else it.copy(pendingUri = uri)
        }
        when (next.phase) {
            Phase.WAITING -> Unit
            Phase.READY -> if (SwingUtilities.isEventDispatchThread()) loadPendingUri()
            else SwingUtilities.invokeLater(::loadPendingUri)
            Phase.CLOSED -> load.report(BrowserLoadResult.Unavailable)
        }
    }

    fun onCreated() {
        val previous = state.getAndUpdate {
            if (it.phase == Phase.WAITING) it.copy(phase = Phase.READY) else it
        }
        if (previous.phase == Phase.WAITING && previous.pendingUri != null) {
            // 不在 CEF 生命周期回调内直接发起导航。
            SwingUtilities.invokeLater(::loadPendingUri)
        }
    }

    fun onClosed() {
        state.set(State(Phase.CLOSED))
        load.report(BrowserLoadResult.Unavailable)
    }

    private fun loadPendingUri() {
        val previous = state.getAndUpdate {
            if (it.phase == Phase.READY) it.copy(pendingUri = null) else it
        }
        if (previous.phase != Phase.READY || !isReady) return
        val uri = previous.pendingUri ?: return
        try {
            loadUri(uri)
        } catch (_: Exception) {
            load.report(BrowserLoadResult.Unavailable)
        } catch (_: LinkageError) {
            load.report(BrowserLoadResult.Unavailable)
        }
    }

    fun dispose(): Boolean {
        if (!load.dispose()) return false
        state.set(State(Phase.CLOSED))
        return true
    }
}
