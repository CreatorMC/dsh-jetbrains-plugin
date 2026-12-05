package com.creatormc.dsh.ui

import com.intellij.testFramework.LightPlatformTestCase
import com.intellij.ui.jcef.JBCefOSRHandlerFactory
import org.cef.browser.CefBrowser
import org.cef.handler.CefRenderHandler
import org.cef.input.CefCompositionUnderline
import org.cef.misc.CefRange
import org.junit.Assert.assertThrows as junitAssertThrows
import java.awt.event.InputMethodEvent
import java.awt.event.InputMethodListener
import java.awt.font.TextHitInfo
import java.lang.reflect.Proxy
import java.text.AttributedString
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.SwingUtilities

/** Real OSR selection callbacks and AWT adapter; only the native-bound receiver is fake.
 * These tests check the Java arguments, not what Chromium does with the live selection. */
class DraftImeGuardTest : LightPlatformTestCase() {
    fun testOnlyDocumentRangeChangesAcrossPreeditUpdates() {
        val control = Osr()
        val osr = Osr()
        control.select(0, 12)
        osr.select(0, 12)
        osr.guarded { guard ->
            assertEquals(0 to 12, osr.preedit("n").replacement)
            guard.beforeReferenceInsertion()
            for ((i, text) in listOf("n", "ni", "ni🚩").withIndex()) {
                // Spaced AWT timestamps, not a wall-clock sleep or a timer dependency.
                val time = 1L + i * 60_000L
                val platform = control.preedit(text, time)
                assertEquals(0 to 12, platform.replacement)
                assertEquals(platform.copy(replacement = LIVE), osr.preedit(text, time))
            }
            assertSame(osr.platform, osr.component.inputMethodRequests)
            guard.reset()
            // No new report: the guard must not have overwritten the old platform cache.
            assertEquals(0 to 12, osr.preedit("x").replacement)
        }
    }

    fun testActiveSelectionWithTheSameEndpointsAndSuccessiveArms() {
        val osr = Osr()
        osr.select(0, 12)
        osr.guarded { guard ->
            guard.beforeReferenceInsertion()
            guard.beforeReferenceInsertion()
            osr.select(5, 5)
            osr.select(0, 12) // An actual new report, numerically identical to the old one.
            assertEquals(LIVE, osr.preedit("a").replacement)
            osr.select(3, 8)
            guard.beforeReferenceInsertion()
            assertEquals(LIVE, osr.preedit("ab").replacement)
            guard.reset()
            assertEquals(3 to 8, osr.preedit("z").replacement)
        }
    }

    fun testMixedCommitUsesTheOriginalAdapterAndProtectsItsRemainingPreedit() {
        val control = Osr()
        val osr = Osr()
        control.select(0, 12)
        osr.select(0, 12)
        osr.guarded { guard ->
            guard.beforeReferenceInsertion()
            for (bridge in listOf(control, osr)) assertTrue(bridge.input("字ni", committed = 1).isConsumed)
            val expected = control.takeCalls()
            assertEquals(2, expected.size)
            assertEquals(Commit("字", LIVE, 0), expected[0])
            val remaining = expected[1] as Composition
            assertEquals("ni", remaining.text)
            assertEquals(LIVE, remaining.replacement)
            assertEquals(expected, osr.takeCalls())
            // Bypass the guard just for this probe: the real adapter itself cleared its cached range.
            assertEquals(LIVE, osr.platformPreedit("x").replacement)
            osr.select(3, 7)
            assertEquals(LIVE, osr.preedit("nih").replacement)
            assertTrue(osr.input("好", committed = 1).isConsumed)
            assertEquals(listOf(Commit("好", LIVE, 0)), osr.takeCalls())
            assertEquals(LIVE, osr.platformPreedit("x").replacement)
            osr.select(2, 5)
            assertEquals(2 to 5, osr.preedit("z").replacement)
        }
    }

    fun testNullAndEmptyCancelOnlyAnOutstandingGuardedPreedit() {
        for (cancel in listOf(null, "")) {
            val osr = Osr()
            osr.select(0, 12)
            osr.guarded { guard ->
                fun cancelEvent() = assertEquals(cancel != null, osr.input(cancel).isConsumed)
                cancelEvent() // Not armed.
                guard.beforeReferenceInsertion()
                cancelEvent() // Armed, but nothing sent yet.
                assertTrue(osr.takeCalls().isEmpty())
                assertEquals(LIVE, osr.preedit("n").replacement)
                guard.beforeReferenceInsertion() // Same document; an outstanding preedit still exists.
                val caret = InputMethodEvent(osr.component, InputMethodEvent.CARET_POSITION_CHANGED, TextHitInfo.leading(0), null)
                osr.component.dispatchEvent(caret)
                assertFalse(caret.isConsumed)
                assertTrue(osr.takeCalls().isEmpty())
                cancelEvent()
                assertEquals(listOf(Cancel), osr.takeCalls())
                cancelEvent()
                assertTrue(osr.takeCalls().isEmpty())
                assertEquals(LIVE, osr.preedit("h").replacement)
                guard.reset()
                assertEquals(0 to 12, osr.preedit("x").replacement)
            }
        }
    }

    fun testReceiverFailuresAreNotRetriedAndFailedCommitDoesNotExposeTheOldRange() {
        val osr = Osr()
        osr.select(0, 12)
        osr.guarded { guard ->
            guard.beforeReferenceInsertion()
            val failure = IllegalStateException("synthetic receiver failure")
            osr.receiver.failWith = failure
            assertSame(failure, junitAssertThrows(IllegalStateException::class.java) { osr.input("n") })
            assertEquals(LIVE, (osr.takeCalls().single() as Composition).replacement)
            assertSame(failure, junitAssertThrows(IllegalStateException::class.java) { osr.input("字n", committed = 1) })
            assertEquals(listOf(Commit("字", LIVE, 0)), osr.takeCalls())
            osr.receiver.failWith = null
            assertEquals(LIVE, osr.preedit("h").replacement)
        }
    }

    fun testSeparateWindowsAndRepeatedClosePreserveListeners() {
        val first = Osr()
        val second = Osr()
        first.select(0, 12)
        second.select(4, 9)
        val extra = Counter()
        first.guarded { a -> second.guarded { b ->
            a.beforeReferenceInsertion()
            first.component.addInputMethodListener(extra)
            assertEquals(LIVE, first.preedit("n").replacement)
            assertEquals(4 to 9, second.preedit("n").replacement)
            b.beforeReferenceInsertion()
            a.close()
            a.close()
            a.beforeReferenceInsertion()
            assertEquals(0 to 12, first.preedit("ni").replacement)
            assertEquals(LIVE, second.preedit("ni").replacement)
            assertEquals(1, first.component.inputMethodListeners.count { it === first.platform })
            assertEquals(1, first.component.inputMethodListeners.count { it === extra })
            assertEquals(2, extra.textEvents)
        } }
    }

    fun testWindowedBrowserKeepsItsOriginalInputListener() {
        // Even an otherwise eligible AWT component must not take over a native window's input.
        val osr = Osr()
        val windowed = Receiver(osr.component, null, windowless = false)
        assertNull(DraftImeGuard.attach(windowed.browser))
        assertSame(osr.platform, osr.component.inputMethodListeners.single())
    }

    fun testShapeMismatchAndOffEdtAttachLeaveExistingInputAlone() {
        val other = JPanel()
        val counter = Counter()
        other.addInputMethodListener(counter)
        assertNull(DraftImeGuard.attach(Receiver(other, null).browser))
        assertSame(counter, other.inputMethodListeners.single())

        val osr = Osr()
        assertNull(CompletableFuture.supplyAsync { DraftImeGuard.attach(osr.receiver.browser) }.get(5, TimeUnit.SECONDS))
        assertSame(osr.platform, osr.component.inputMethodListeners.single())
        osr.component.addInputMethodListener(counter)
        val before = osr.component.inputMethodListeners.toList()
        assertNull(DraftImeGuard.attach(osr.receiver.browser))
        assertEquals(before, osr.component.inputMethodListeners.toList())
        osr.select(2, 7)
        assertEquals(2 to 7, osr.preedit("n").replacement)
        assertEquals(1, counter.textEvents)
    }

    private class Osr {
        private val factory = JBCefOSRHandlerFactory.getInstance()
        val component = factory.createComponent(true)
        private val handler = factory.createCefRenderHandler(component)
        val receiver = Receiver(component, handler)
        val platform = component.inputMethodListeners.single()

        init {
            check(SwingUtilities.isEventDispatchThread())
            check(component.inputMethodRequests === platform)
            // Public binder on a package-private component; no access to platform or guard fields.
            component.javaClass.getMethod("setBrowser", CefBrowser::class.java).apply { isAccessible = true }
                .invoke(component, receiver.browser)
        }

        fun guarded(block: (DraftImeGuard) -> Unit) {
            val guard = checkNotNull(DraftImeGuard.attach(receiver.browser))
            try { block(guard) } finally { guard.close() }
        }

        fun select(from: Int, to: Int) = handler.OnTextSelectionChanged(receiver.browser, "x".repeat(to - from), CefRange(from, to))

        private fun event(text: String?, committed: Int, time: Long) = InputMethodEvent(
            component, InputMethodEvent.INPUT_METHOD_TEXT_CHANGED, time, text?.let { AttributedString(it).iterator },
            committed, TextHitInfo.leading(0), null,
        )

        fun input(text: String?, committed: Int = 0, time: Long = 1L) = event(text, committed, time).also(component::dispatchEvent)
        fun takeCalls(): List<Call> = receiver.calls.toList().also { receiver.calls.clear() }

        fun preedit(text: String, time: Long = 1L): Composition {
            check(input(text, time = time).isConsumed)
            return takeCalls().single() as Composition
        }

        fun platformPreedit(text: String): Composition {
            platform.inputMethodTextChanged(event(text, 0, 1L))
            return takeCalls().single() as Composition
        }
    }

    private class Counter : InputMethodListener {
        var textEvents = 0
        override fun inputMethodTextChanged(event: InputMethodEvent) { textEvents++ }
        override fun caretPositionChanged(event: InputMethodEvent) = Unit
    }

    private sealed interface Call
    private data class Composition(val text: String, val underlines: List<Underline>, val replacement: Pair<Int, Int>, val caret: Pair<Int, Int>) : Call
    private data class Underline(val range: Pair<Int, Int>, val color: Int, val background: Int, val thickness: Int, val style: CefCompositionUnderline.Style)
    private data class Commit(val text: String, val replacement: Pair<Int, Int>, val cursor: Int) : Call
    private object Cancel : Call

    private class Receiver(component: JComponent, handler: CefRenderHandler?, windowless: Boolean = true) {
        val calls = mutableListOf<Call>()
        var failWith: RuntimeException? = null
        val browser = Proxy.newProxyInstance(CefBrowser::class.java.classLoader, arrayOf(CefBrowser::class.java)) { proxy, method, args ->
            when (method.name) {
                "getUIComponent" -> component
                "getRenderHandler" -> handler
                "isWindowless" -> windowless
                "isClosed", "isClosing" -> false
                "getIdentifier", "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.get(0)
                "toString" -> "TestCefBrowser"
                "ImeSetComposition" -> record(Composition(args!![0] as String, (args[1] as List<*>).map {
                    val u = it as CefCompositionUnderline
                    Underline(range(u.range), u.color.rgb, u.backgroundColor.rgb, u.thick, u.style)
                }, range(args[2]), range(args[3])))
                "ImeCommitText" -> record(Commit(args!![0] as String, range(args[1]), args[2] as Int))
                "ImeCancelComposing" -> record(Cancel)
                else -> error("Unexpected CefBrowser call: ${method.name}")
            }
        } as CefBrowser

        private fun record(call: Call) { calls.add(call); failWith?.let { throw it } }
    }

    private companion object {
        val LIVE = -1 to -1
        fun range(arg: Any?) = (arg as CefRange).let { it.from to it.to }
    }
}
