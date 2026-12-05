package com.creatormc.dsh.ui

import java.awt.Color
import java.awt.Component
import java.awt.event.InputMethodEvent
import java.awt.event.InputMethodListener
import java.text.AttributedCharacterIterator
import java.util.concurrent.atomic.AtomicReference
import javax.swing.SwingUtilities
import org.cef.browser.CefBrowser
import org.cef.input.CefCompositionUnderline
import org.cef.misc.CefRange

/**
 * 在离屏渲染（OSR）浏览器中，宿主编辑草稿后，JBCefInputMethodAdapter 记录的选区可能仍停留在编辑前。
 * 在输入法下次提交文本前，不把编辑前的绝对范围传给 Chromium，
 * 而是让它使用渲染器的实时选区，或更新正在组字的文本。
 * 即使用户在插入后重新选中了相同范围，也会按实际选区替换。
 * 输入法请求（InputMethodRequests）、选区上报、候选窗位置和文本提交仍由平台处理。
 */
internal class DraftImeGuard private constructor(
    private val component: Component,
    private val platform: InputMethodListener,
    private val browser: CefBrowser,
) : InputMethodListener, AutoCloseable {
    // 每次派发引用都用独立标记，不用选区偏移量区分。旧提交不能解除对新派发的保护，即使发生重入也是如此。
    // CEF 可能在事件派发线程（EDT）之外报告新文档。
    private class Dispatch(val hasPreedit: Boolean = false)
    private val active = AtomicReference<Dispatch?>()

    fun beforeReferenceInsertion() {
        active.updateAndGet { if (it === CLOSED) CLOSED else Dispatch(it?.hasPreedit == true) }
    }

    fun reset() {
        active.updateAndGet { if (it === CLOSED) CLOSED else null }
    }

    override fun inputMethodTextChanged(event: InputMethodEvent) {
        val dispatch = active.get()
        if (dispatch == null || dispatch === CLOSED || event.source !== component) {
            platform.inputMethodTextChanged(event)
            return
        }
        val chars = event.text
        if (event.committedCharacterCount > 0) {
            // 平台按默认范围提交文本并清空自己的缓存，也会处理同一事件中剩余的预编辑文本。
            // 不要拆分或重放事件，等平台返回后再结束本次保护。
            // 若同一事件还包含预编辑文本，下一轮组字已经开始，仍需保护。
            val continues = chars != null && chars.endIndex - chars.beginIndex > event.committedCharacterCount
            platform.inputMethodTextChanged(event)
            active.compareAndSet(dispatch, if (continues) Dispatch(hasPreedit = true) else null)
            return
        }
        if (chars == null || chars.beginIndex == chars.endIndex) {
            // WInputMethod 可能用空的 TEXT_CHANGED 事件表示行内预编辑结束，但平台不会将它转发给浏览器。
            // 只有本次派发确实向当前文档转发过预编辑文本时，才取消组字。
            // Java 端仍保留旧选区，因此取消后也要继续保护。
            if (dispatch.hasPreedit && event.id == InputMethodEvent.INPUT_METHOD_TEXT_CHANGED &&
                active.compareAndSet(dispatch, Dispatch())) browser.ImeCancelComposing()
            platform.inputMethodTextChanged(event)
            return
        }
        val text = preeditText(chars)
        val size = text.length // CEF 范围和 AWT 迭代器都以 UTF-16 码元计数。
        val underline = CefCompositionUnderline(
            CefRange(0, size), TRANSPARENT, TRANSPARENT, 0, CefCompositionUnderline.Style.SOLID,
        )
        // 下划线和预编辑光标沿用平台适配器的设置，只改变文档中的替换范围。
        // 无需通过 JavaScript 往返查询，也不写入私有状态或读取选中的文本。
        val replacement = CefRange(-1, -1)
        val caret = CefRange(size, size)
        browser.ImeSetComposition(text, listOf(underline), replacement, caret)
        if (!dispatch.hasPreedit) active.compareAndSet(dispatch, Dispatch(hasPreedit = true))
        event.consume()
    }

    override fun caretPositionChanged(event: InputMethodEvent) = platform.caretPositionChanged(event)

    override fun close() {
        if (active.getAndSet(CLOSED) === CLOSED) return
        // AWT 允许跨线程管理监听器。不要替换其他组件安装的监听器。
        if (component.inputMethodListeners.any { it === this }) {
            component.removeInputMethodListener(this)
            if (component.inputMethodListeners.none { it === platform }) component.addInputMethodListener(platform)
        }
    }

    companion object {
        private val CLOSED = Dispatch()
        private val TRANSPARENT = Color(0, true)

        @JvmStatic
        fun attach(browser: CefBrowser): DraftImeGuard? {
            if (!SwingUtilities.isEventDispatchThread() || !browser.isWindowless) return null
            val component = browser.uiComponent ?: return null
            val platform = component.inputMethodRequests as? InputMethodListener ?: return null
            // 这里只实现了平台 OSR 适配器的预编辑约定，因此仅在使用该适配器时接管输入。
            // 不额外添加第二个输入处理器，也不替换自定义组件的监听器链。
            if (platform.javaClass.name != "com.intellij.ui.jcef.JBCefInputMethodAdapter" ||
                component.inputMethodListeners.singleOrNull() !== platform) return null
            val guard = DraftImeGuard(component, platform, browser)
            component.removeInputMethodListener(platform)
            try {
                component.addInputMethodListener(guard)
            } catch (failure: RuntimeException) {
                component.addInputMethodListener(platform)
                throw failure
            }
            return guard
        }

        private fun preeditText(chars: AttributedCharacterIterator): String = buildString(chars.endIndex - chars.beginIndex) {
            for (i in chars.beginIndex until chars.endIndex) append(chars.setIndex(i))
        }
    }
}
