package com.creatormc.dsh.ui

import java.lang.reflect.Field
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy
import java.util.concurrent.atomic.AtomicLong
import javax.swing.SwingUtilities
import javax.swing.Timer
import org.cef.browser.CefBrowser
import org.cef.input.CefCompositionUnderline
import org.cef.misc.CefRange

/**
 * BUG 排查（临时，DSH-IME）：区分 CEF 上报的选区和 IDE 首次 ImeSetComposition 的实际替换范围。
 * 仅在显式启用后，短暂观察本插件的一个 OSR 实例。不是修复，不更改焦点、选区、文本或 IME 参数。
 * 删除本文件和 JcefBrowserSurface 中同标记的接入点即可移除。不得开启会输出原文的 CEF verbose 日志。
 */
internal class DraftImeTrace(private val emit: (String) -> Unit) : AutoCloseable {
    private var active: Capture? = null
    private var closed = false

    @Synchronized
    fun begin(browser: CefBrowser, referenceUnits: Int) {
        if (closed || !SwingUtilities.isEventDispatchThread()) return
        active?.let { finish(it, "rearmed") }
        val capture = Capture(nextId.incrementAndGet())
        active = capture
        try {
            capture.install(browser, referenceUnits)
        } catch (_: Exception) {
            finish(capture, "UNAVAILABLE")
        } catch (_: LinkageError) {
            // Different IDE/JCEF build: never prevent the real reference insertion.
            finish(capture, "UNAVAILABLE")
        }
    }

    // BUG 排查（临时，DSH-IME）：修复路径直接向浏览器发出预编辑，不经过原适配器的代理。
    @Synchronized
    fun guardedPreedit(replacement: CefRange, caret: CefRange) {
        observeSafely { active?.recordFirstIme(replacement, caret) }
    }

    @Synchronized
    fun onMainFrameNavigation() {
        active?.let { finish(it, "navigation") }
    }

    @Synchronized
    override fun close() {
        closed = true
        active?.let { finish(it, "disposed") }
    }

    @Synchronized
    private fun finish(capture: Capture, reason: String) {
        if (active !== capture) return // A queued first-IME/timeout for an earlier reference.
        active = null
        capture.stop(reason).forEach { row ->
            observeSafely { emit("[DSH-IME] id=${capture.id} $row") }
        }
    }

    private inner class Capture(val id: Long) {
        private val timeout = Timer(15_000) { finish(this, "timeout") }.apply { isRepeats = false }
        private var detach: () -> Boolean = { true }
        private var arm: String? = null
        private val reports = ArrayDeque<String>()
        private var reportCount = 0
        private var firstIme: String? = null
        private var stopped = false

        fun install(browser: CefBrowser, units: Int) {
            // BUG 排查：IU-253.33813.99 exposes no additive listener for either of these calls.
            // Validate both slots and their owners before changing either. Do not replace the actual
            // renderer, Swing listener, component browser, or the JBCefBrowser used by JNI/lifecycle.
            val component = browser.uiComponent
            check(component.javaClass.name == JCEF + "JBCefOsrComponent")
            val adapter = checkNotNull(component.inputMethodRequests)
            val adapterClass = adapter.javaClass
            check(adapterClass.name == JCEF + "JBCefInputMethodAdapter")
            val renderer = checkNotNull(browser.renderHandler)
            val rendererBase = generateSequence<Class<*>>(renderer.javaClass) { it.superclass }
                .first { it.name == JCEF + "JBCefOsrHandler" && it.classLoader === adapterClass.classLoader }
            val outbound = adapterClass.getDeclaredField("myBrowser")
            val cache = adapterClass.getDeclaredField("mySelectionRange")
            val inbound = rendererBase.getDeclaredField("myCaretListener")
            check(outbound.type == CefBrowser::class.java && cache.type == CefRange::class.java)
            check(inbound.type.name == JCEF + "JBCefCaretListener" && inbound.type.isInstance(adapter))
            check(listOf(outbound, cache, inbound).all { it.trySetAccessible() })
            check(outbound.get(adapter) === browser && inbound.get(renderer) === adapter)

            val reported = inbound.type.getMethod("onTextSelectionChanged", String::class.java, CefRange::class.java)
            // The interface is package-private. Use the accessible Method instances for forwarding.
            val methods = inbound.type.methods.associateWith { it.also { m -> check(m.trySetAccessible()) } }
            val receiver = Proxy.newProxyInstance(inbound.type.classLoader, arrayOf(inbound.type)) { proxy, method, args ->
                when {
                    method.declaringClass == Any::class.java -> when (method.name) {
                        "equals" -> proxy === args?.get(0)
                        "hashCode" -> System.identityHashCode(proxy)
                        else -> "DSH-IME caret observer"
                    }
                    else -> {
                        if (method == reported) observeSafely { recordSelection(args?.get(1) as CefRange?) }
                        try {
                            methods.getValue(method).invoke(adapter, *(args ?: emptyArray()))
                        } catch (failure: InvocationTargetException) {
                            throw failure.targetException // Preserve the original callback's failure.
                        }
                    }
                }
            }
            val sender = object : CefBrowser by browser {
                override fun ImeSetComposition(
                    text: String?,
                    underlines: List<CefCompositionUnderline>?,
                    replacementRange: CefRange?,
                    selectionRange: CefRange?,
                ) {
                    // Capture the *actual* third argument. A failing diagnostic must still forward
                    // exactly once, and exceptions from the original browser must remain visible.
                    observeSafely { recordFirstIme(replacementRange, selectionRange) }
                    browser.ImeSetComposition(text, underlines, replacementRange, selectionRange)
                }
            }

            // Arm rollback BEFORE the first write: also handles a failure installing the second hook.
            detach = {
                val inboundOk = restoreIfOwned(inbound, renderer, receiver, adapter)
                val outboundOk = restoreIfOwned(outbound, adapter, sender, browser)
                inboundOk && outboundOk
            }
            arm = "ARM t=${System.nanoTime()} units=$units cacheAtDispatch=${range(cache.get(adapter) as CefRange?)}"
            inbound.set(renderer, receiver)
            outbound.set(adapter, sender)
            timeout.start()
        }

        @Synchronized
        private fun recordSelection(value: CefRange?) {
            if (stopped || firstIme != null) return
            if (reports.size == 12) reports.removeFirst()
            reports.addLast("SEL t=${System.nanoTime()} n=${++reportCount} reported=${range(value)}")
        }

        @Synchronized
        fun recordFirstIme(replacement: CefRange?, composingSelection: CefRange?) {
            if (stopped || firstIme != null) return
            firstIme = "IME t=${System.nanoTime()} replace=${range(replacement)} compositionSelection=${range(composingSelection)}"
            // Defer restoration and all log I/O until after the real AWT call has been forwarded.
            SwingUtilities.invokeLater { finish(this, "first-ime") }
        }

        @Synchronized
        fun stop(reason: String): List<String> {
            stopped = true
            timeout.stop()
            val restored = detach()
            // A previously dispatched native callback may still hold our proxy until it returns.
            // It continues to forward; do not retain the component/renderer via a cleanup closure.
            detach = { true }
            return buildList {
                arm?.let(::add)
                addAll(reports)
                firstIme?.let(::add)
                add("END reason=$reason reports=$reportCount restored=$restored")
            }
        }
    }

    companion object {
        private const val JCEF = "com.intellij.ui.jcef."
        private val nextId = AtomicLong()

        fun enabled(): Boolean = java.lang.Boolean.getBoolean("dsh.trace.draftIme") || System.getenv("DSH_TRACE_DRAFT_IME") == "1"

        private fun range(value: CefRange?): String = if (value == null) "null" else "[${value.from},${value.to}]"

        // Fail open for observation only. Never put an original CEF/IDE delegate inside this block.
        private inline fun observeSafely(observe: () -> Unit) {
            try {
                observe()
            } catch (_: Exception) {
                // The timeout or dispose still detaches the observer.
            } catch (_: LinkageError) {
                // The IDE binding may be unloading.
            }
        }

        private fun restoreIfOwned(field: Field, owner: Any, ours: Any, original: Any): Boolean = try {
            if (field.get(owner) === ours) field.set(owner, original)
            true // Never overwrite a newer platform binding.
        } catch (_: Exception) {
            false
        } catch (_: LinkageError) {
            false
        }
    }
}
