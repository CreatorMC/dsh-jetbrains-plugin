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
 * On Windows OSR a host edit can leave JBCefInputMethodAdapter's last reported selection behind
 * the renderer. Until the next commit, let Chromium choose the live selection (or update its
 * ongoing composition) instead of submitting an absolute range from before the edit. This also
 * honors a real selection made *after* insertion, even if it has the same offsets as the old one.
 * The platform still owns InputMethodRequests, selection reports, geometry and committed text.
 */
internal class DraftImeGuard private constructor(
    private val component: Component,
    private val platform: InputMethodListener,
    private val browser: CefBrowser,
    private val observeSend: ((CefRange, CefRange) -> Unit)?,
) : InputMethodListener, AutoCloseable {
    // New dispatches have distinct tokens, not selection offsets. A commit cannot disarm a
    // newer dispatch (even a reentrant one). CEF may report a new document off the EDT.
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
            // The platform commits with the default range, clears its own cache and handles any
            // remaining preedit in this very event. Never split or replay it. Only retire after
            // the platform returns; a mixed event has already started the next composition.
            val continues = chars != null && chars.endIndex - chars.beginIndex > event.committedCharacterCount
            platform.inputMethodTextChanged(event)
            active.compareAndSet(dispatch, if (continues) Dispatch(hasPreedit = true) else null)
            return
        }
        if (chars == null || chars.beginIndex == chars.endIndex) {
            // WInputMethod can signal the end of uncommitted inline text with an empty TEXT_CHANGED.
            // The platform sends nothing for it. Cancel only a preedit we actually forwarded for
            // this dispatch/document; don't clear the gate, as Java still has its old selection.
            if (dispatch.hasPreedit && event.id == InputMethodEvent.INPUT_METHOD_TEXT_CHANGED &&
                active.compareAndSet(dispatch, Dispatch())) browser.ImeCancelComposing()
            platform.inputMethodTextChanged(event)
            return
        }
        val text = preeditText(chars)
        val size = text.length // Both CEF ranges and the AWT iterator use UTF-16 code units.
        val underline = CefCompositionUnderline(
            CefRange(0, size), TRANSPARENT, TRANSPARENT, 0, CefCompositionUnderline.Style.SOLID,
        )
        // Match the target platform adapter's underline and preedit caret. Only the *document*
        // replacement range differs. No JS query/round trip, private state write or selected text.
        val replacement = CefRange(-1, -1)
        val caret = CefRange(size, size)
        observeSend?.invoke(replacement, caret)
        browser.ImeSetComposition(text, listOf(underline), replacement, caret)
        if (!dispatch.hasPreedit) active.compareAndSet(dispatch, Dispatch(hasPreedit = true))
        event.consume()
    }

    override fun caretPositionChanged(event: InputMethodEvent) = platform.caretPositionChanged(event)

    override fun close() {
        if (active.getAndSet(CLOSED) === CLOSED) return
        // AWT listener management is thread-safe. Do not replace a listener installed by another owner.
        if (component.inputMethodListeners.any { it === this }) {
            component.removeInputMethodListener(this)
            if (component.inputMethodListeners.none { it === platform }) component.addInputMethodListener(platform)
        }
    }

    companion object {
        private val CLOSED = Dispatch()
        private val TRANSPARENT = Color(0, true)

        @JvmStatic
        @JvmOverloads
        fun attach(browser: CefBrowser, observeSend: ((CefRange, CefRange) -> Unit)? = null): DraftImeGuard? {
            if (!SwingUtilities.isEventDispatchThread() || !browser.isWindowless) return null
            val component = browser.uiComponent ?: return null
            val platform = component.inputMethodRequests as? InputMethodListener ?: return null
            // Opt in only to the OSR adapter whose preedit contract this workaround replicates.
            // Never add a second input handler or replace a custom component's listener chain.
            if (platform.javaClass.name != "com.intellij.ui.jcef.JBCefInputMethodAdapter" ||
                component.inputMethodListeners.singleOrNull() !== platform) return null
            val guard = DraftImeGuard(component, platform, browser, observeSend)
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
