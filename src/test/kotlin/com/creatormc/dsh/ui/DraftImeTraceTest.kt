package com.creatormc.dsh.ui

import com.intellij.testFramework.LightPlatformTestCase
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.ui.jcef.JBCefOSRHandlerFactory
import org.cef.browser.CefBrowser
import org.cef.handler.CefRenderHandler
import org.cef.input.CefCompositionUnderline
import org.cef.misc.CefRange
import org.junit.Assert.assertThrows as junitAssertThrows
import java.awt.event.InputMethodEvent
import java.lang.reflect.Proxy
import java.text.AttributedString
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.SwingUtilities

/**
 * 临时 BUG 排查：首个中文组字覆盖 IDE 引用。删除探针时一并删除本测试。
 * Exercise the real JetBrains OSR selection callback and AWT input-method adapter. Only the
 * final CefBrowser receiver is fake: no native browser, OS IME, web page or user text is needed.
 */
class DraftImeTraceTest : LightPlatformTestCase() {
    fun testNonCollapsedCallbackReachesTheRealAdapterAndFirstImeIsLoggedOnlyOnce() = traced { trace, log ->
        val bridge = OsrBridge()
        bridge.report(CefRange(4, 4), "")
        trace.begin(bridge.receiver.browser, 4)

        val wholeReference = CefRange(0, 4)
        bridge.report(wholeReference, SELECTED)
        // A reporting wrapper must still deliver both original callback arguments to the adapter.
        val selected = bridge.component.inputMethodRequests.getSelectedText(null)
        assertEquals(SELECTED, buildString { for (i in selected.beginIndex until selected.endIndex) append(selected.setIndex(i)) })
        assertTrue(bridge.input(PREEDIT).isConsumed)
        val args = bridge.receiver.once("ImeSetComposition")
        assertSame(wholeReference, args[2])
        assertComposition(args, 0, 4)
        drain()
        assertTrace(log, 4, "[4,4]", "[0,4]", "[0,4]")
        bridge.assertRestored()

        // Later updates must still reach the browser, but are not another first composition.
        bridge.report(CefRange(2, 2), "")
        bridge.input(PREEDIT)
        drain()
        assertEquals(2, bridge.receiver.calls.count { it.name == "ImeSetComposition" })
        assertEquals(1, rows(log, "IME").size)
        assertEquals(1, rows(log, "SEL").size)
    }

    fun testCollapsedReportedCaretIsNotTheActualReplacementRange() = traced { trace, log ->
        val bridge = OsrBridge()
        bridge.report(CefRange(0, 4), SELECTED)
        trace.begin(bridge.receiver.browser, 4)
        bridge.report(CefRange(4, 4), "")
        bridge.input(PREEDIT)
        val args = bridge.receiver.once("ImeSetComposition")
        assertComposition(args, -1, -1)
        drain()
        assertTrace(log, 4, "[0,4]", "[4,4]", "[-1,-1]")
    }

    fun testCommitAndPreeditInOneEventLogsTheArgumentNotTheLastNonCollapsedSelection() = traced { trace, log ->
        val bridge = OsrBridge()
        bridge.report(CefRange(4, 4), "")
        trace.begin(bridge.receiver.browser, 4)
        bridge.report(CefRange(0, 4), SELECTED)
        // The real adapter commits first, resets its own cache, then calls ImeSetComposition
        // in the very same AWT event, with NO intervening OnTextSelectionChanged callback.
        assertTrue(bridge.input(COMMITTED + PREEDIT, COMMITTED.length).isConsumed)
        assertEquals(listOf("ImeCommitText", "ImeSetComposition"), bridge.receiver.calls.map { it.name })
        val commit = bridge.receiver.once("ImeCommitText")
        assertEquals(COMMITTED, commit[0])
        assertEquals(-1 to -1, range(commit[1]))
        assertEquals(0, commit[2])
        assertComposition(bridge.receiver.once("ImeSetComposition"), -1, -1)
        drain()
        assertTrace(log, 4, "[4,4]", "[0,4]", "[-1,-1]")
    }

    fun testRearmDetachesOldBrowserAndCloseRestoresBothOriginalBindingsSynchronously() = traced { trace, log ->
        val old = OsrBridge()
        val next = OsrBridge()
        trace.begin(old.receiver.browser, 6)
        trace.begin(next.receiver.browser, 7)
        old.assertRestored()
        old.report(CefRange(0, 6), SELECTED)
        old.input(PREEDIT)
        next.report(CefRange(2, 7), SELECTED)
        next.input(PREEDIT)
        drain()
        assertComposition(old.receiver.once("ImeSetComposition"), 0, 6)
        assertComposition(next.receiver.once("ImeSetComposition"), 2, 7)
        val ime = rows(log, "IME").single()
        assertTrue("must not consume the old browser's IME", ime.contains("replace=[2,7]"))
        assertFalse(rows(log, "SEL").any { it.contains("reported=[0,6]") })
        assertEquals(id(rows(log, "ARM").single { it.contains("units=7") }), id(ime))

        // Close an active trace (not just an already-finished one); no EDT pump before identity checks.
        trace.begin(next.receiver.browser, 8)
        trace.close()
        trace.close()
        next.assertRestored()
        next.report(CefRange(0, 8), SELECTED)
        next.input(PREEDIT)
        drain()
        assertEquals(2, next.receiver.calls.count { it.name == "ImeSetComposition" })
        assertEquals(1, rows(log, "IME").size)
        assertFalse(rows(log, "SEL").any { it.contains("reported=[0,8]") })
    }

    fun testGuardedSendIsTracedOnceAndNavigationDoesNotBorrowTheNextDocumentsIme() = traced { trace, log ->
        val bridge = OsrBridge()
        val guard = checkNotNull(DraftImeGuard.attach(bridge.receiver.browser, trace::guardedPreedit))
        try {
            bridge.report(CefRange(0, 12), SELECTED)
            trace.begin(bridge.receiver.browser, 4)
            guard.beforeReferenceInsertion()
            bridge.input(PREEDIT)
            drain()
            assertComposition(bridge.receiver.once("ImeSetComposition"), -1, -1)
            assertTrue(rows(log, "IME").single().contains("replace=[-1,-1]"))

            trace.begin(bridge.receiver.browser, 8)
            trace.onMainFrameNavigation()
            guard.reset()
            bridge.report(CefRange(1, 3), SELECTED)
            bridge.input(PREEDIT)
            drain()
            assertEquals(1, rows(log, "IME").size)
            assertTrue(rows(log, "END").last().contains("reason=navigation"))
            assertComposition(bridge.receiver.calls.last().args, 1, 3)
        } finally {
            guard.close()
        }
        bridge.assertRestored()
    }

    fun testReceiverFailureIsPropagatedUnchangedWithoutRetryOrLeak() = traced { trace, log ->
        val bridge = OsrBridge()
        val failure = IllegalStateException(PRIVATE_ERROR)
        bridge.receiver.failure = failure
        trace.begin(bridge.receiver.browser, 4)
        bridge.report(CefRange(0, 4), SELECTED)
        assertSame(failure, junitAssertThrows(IllegalStateException::class.java) { bridge.input(PREEDIT) })
        drain()
        assertEquals(1, rows(log, "ARM").size)
        assertComposition(bridge.receiver.once("ImeSetComposition"), 0, 4)
    }

    fun testUnsupportedComponentsDoNotInterfereWithExistingInputListeners() = traced { trace, log ->
        val component = JPanel()
        val receiver = Receiver(component, null)
        val original = component.inputMethodListeners.toList()
        trace.begin(receiver.browser, 4)
        drain()
        assertTrue(rows(log, "END").single().contains("reason=UNAVAILABLE"))
        assertTrue(rows(log, "ARM").isEmpty())
        assertTrue(receiver.calls.isEmpty())
        assertEquals(original, component.inputMethodListeners.toList())
    }

    private fun traced(block: (DraftImeTrace, MutableList<String>) -> Unit) {
        check(SwingUtilities.isEventDispatchThread()) { "The temporary OSR probe must be armed on EDT" }
        val log = mutableListOf<String>()
        val trace = DraftImeTrace { log.add(it) }
        try {
            block(trace, log)
        } finally {
            trace.close()
            drain()
        }
        assertFalse("probe exposed test text or exception detail", log.any { line ->
            listOf(SELECTED, PREEDIT, COMMITTED, PRIVATE_ERROR).any { it in line }
        })
    }

    private fun assertComposition(args: List<Any?>, from: Int, to: Int) {
        assertEquals(4, args.size)
        assertEquals(PREEDIT, args[0])
        val underline = (args[1] as List<*>).single() as CefCompositionUnderline
        assertEquals(0 to PREEDIT.length, range(underline.range))
        assertEquals(from to to, range(args[2]))
        assertEquals(PREEDIT.length to PREEDIT.length, range(args[3]))
    }

    private fun assertTrace(log: List<String>, units: Int, cache: String, reported: String, replacement: String) {
        val arm = rows(log, "ARM").single()
        val sel = rows(log, "SEL").single()
        val ime = rows(log, "IME").single()
        assertTrue(arm.contains("units=$units"))
        assertTrue(arm.contains("cacheAtDispatch=$cache"))
        assertTrue(sel.contains("reported=$reported"))
        assertTrue(ime.contains("replace=$replacement"))
        if ("compositionSelection=" in ime) assertTrue(ime.contains("compositionSelection=[${PREEDIT.length},${PREEDIT.length}]"))
        assertEquals(id(arm), id(sel))
        assertEquals(id(arm), id(ime))
    }

    private class OsrBridge {
        val component: JComponent = JBCefOSRHandlerFactory.getInstance().createComponent(true)
        private val handler = JBCefOSRHandlerFactory.getInstance().createCefRenderHandler(component)
        val receiver = Receiver(component, handler)
        private val adapter = component.inputMethodRequests
        private val listeners = component.inputMethodListeners.toList()
        // Read-only identity checks on the target platform. The fixture never installs the hooks itself.
        private val caretSlot = Class.forName("com.intellij.ui.jcef.JBCefOsrHandler").getDeclaredField("myCaretListener").apply { isAccessible = true }
        private val browserSlot = adapter.javaClass.getDeclaredField("myBrowser").apply { isAccessible = true }
        private val originalCaret = caretSlot.get(handler)

        init {
            // The real setBrowser is public on a package-private Swing component.
            component.javaClass.getMethod("setBrowser", CefBrowser::class.java).apply { isAccessible = true }.invoke(component, receiver.browser)
            check(browserSlot.get(adapter) === receiver.browser && originalCaret === adapter)
        }

        fun report(r: CefRange, selected: String) = handler.OnTextSelectionChanged(receiver.browser, selected, r)

        fun input(text: String, committedCount: Int = 0): InputMethodEvent {
            val e = InputMethodEvent(component, InputMethodEvent.INPUT_METHOD_TEXT_CHANGED, AttributedString(text).iterator, committedCount, null, null)
            component.inputMethodListeners.forEach { it.inputMethodTextChanged(e) }
            return e
        }

        fun assertRestored() {
            check(browserSlot.get(adapter) === receiver.browser) { "IME adapter still points to a trace proxy" }
            check(caretSlot.get(handler) === originalCaret) { "Render handler lost its original caret listener" }
            check(component.inputMethodListeners.toList() == listeners) { "AWT input listeners changed" }
        }
    }

    private data class Call(val name: String, val args: List<Any?>)

    private class Receiver(component: JComponent, handler: CefRenderHandler?) {
        val calls = mutableListOf<Call>()
        var failure: RuntimeException? = null
        val browser = Proxy.newProxyInstance(CefBrowser::class.java.classLoader, arrayOf(CefBrowser::class.java)) { proxy, method, args ->
            when (method.name) {
                "getUIComponent" -> component
                "getRenderHandler" -> handler
                "getIdentifier", "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.get(0)
                "toString" -> "SyntheticCefBrowser"
                "isWindowless" -> handler != null
                "isClosed", "isClosing" -> false
                "ImeSetComposition", "ImeCommitText" -> {
                    calls.add(Call(method.name, args!!.toList()))
                    if (method.name == "ImeSetComposition") failure?.let { throw it }
                    null
                }
                else -> error("Unexpected raw browser call: ${method.name}")
            }
        } as CefBrowser

        fun once(name: String): List<Any?> = calls.single { it.name == name }.args
    }

    private companion object {
        const val SELECTED = "私径.kt"
        const val PREEDIT = "私有拼音🚩"
        const val COMMITTED = "密字"
        const val PRIVATE_ERROR = "private-error-detail-not-for-log"

        fun range(value: Any?): Pair<Int, Int> = (value as CefRange).let { it.from to it.to }
        // Distinguish the actual stage from the common [DSH-IME] tag on every log line.
        fun rows(log: List<String>, stage: String): List<String> = log.filter { Regex("(?:^|\\s)$stage(?=\\s|$)").containsMatchIn(it) }
        fun id(line: String): String = checkNotNull(Regex("\\bid=([^\\s,;\\]]+)").find(line)) { "Missing trace id" }.groupValues[1]
        fun drain() = PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
    }
}
