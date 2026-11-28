package com.creatormc.dsh.ui

import java.net.URI
import javax.swing.JPanel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DshReferenceInsertionTest {
    private val reference = "@\"src/My File.kt\" (lines 2-4) "
    private val events = mutableListOf<String>()
    private val surface = FakeSurface { events += "insert:$it" }
    private var copyEnabled = false
    private val clipboard = ReferenceClipboardCopy({ copyEnabled }) { events += "copy:$it" }
    private var disposed = false

    @Test
    fun enabledCopiesAfterDispatchWithoutWaitingForOrRepeatingOnBrowserReply() {
        copyEnabled = true
        for (result in BrowserTextInsertionResult.entries) {
            events.clear()
            insert()
            val expected = listOf("insert:$reference", "copy:$reference")
            assertEquals(expected, events)
            surface.reply(result)
            assertEquals(expected, events)
        }
    }

    @Test
    fun disabledStillInsertsAndNeitherResultCopies() {
        for (result in BrowserTextInsertionResult.entries) {
            events.clear()
            insert()
            surface.reply(result)
            assertEquals(listOf("insert:$reference"), events)
        }
    }

    @Test
    fun missingSurfaceCopiesOnlyWhenEnabled() {
        insert { it(null) }
        assertTrue(events.isEmpty())
        copyEnabled = true
        insert { it(null) }
        assertEquals(listOf("copy:$reference"), events)
    }

    @Test
    fun disablingCopyWhileWaitingForTheSurfaceStillAllowsInsertion() {
        lateinit var provideSurface: (BrowserSurface?) -> Unit
        copyEnabled = true
        insert { provideSurface = it }
        copyEnabled = false
        provideSurface(surface)
        assertEquals(listOf("insert:$reference"), events)
    }

    @Test
    fun clipboardFailureDoesNotEscapeOrTriggerARetry() {
        for (failure in listOf(IllegalStateException("clipboard busy"), UnsatisfiedLinkError("clipboard unavailable"))) {
            events.clear()
            val unavailable = ReferenceClipboardCopy({ true }) { events += "copy:$it"; throw failure }
            insertReference(reference, { false }, { it(surface) }, unavailable::copyIfEnabled)
            surface.reply(BrowserTextInsertionResult.NotInserted)
            assertEquals(listOf("insert:$reference", "copy:$reference"), events)
        }
    }

    @Test
    fun malformedReferencesNeitherRequestASurfaceNorCopy() {
        copyEnabled = true
        for (text in listOf("file.kt ", "@file.kt", "@a\nb ", "@a\rb ", "@a\u0000b ")) {
            assertIgnored(text)
        }
    }

    @Test
    fun disposedRequestNeitherRequestsASurfaceNorCopies() {
        copyEnabled = true
        disposed = true
        assertIgnored(reference)
    }

    @Test
    fun disposalWhileWaitingForTheSurfacePreventsBothInsertionAndCopy() {
        copyEnabled = true
        lateinit var provideSurface: (BrowserSurface?) -> Unit
        insert { provideSurface = it }
        disposed = true
        provideSurface(surface)
        assertTrue(events.isEmpty())
    }

    private fun insert(text: String = reference, withSurface: ((BrowserSurface?) -> Unit) -> Unit = { it(surface) }) =
        insertReference(text, { disposed }, withSurface, clipboard::copyIfEnabled)

    private fun assertIgnored(text: String) {
        insert(text) { error("Unexpected surface request for $text") }
        assertTrue(events.isEmpty())
    }

    private class FakeSurface(private val onInsert: (String) -> Unit) : BrowserSurface {
        lateinit var reply: (BrowserTextInsertionResult) -> Unit
            private set

        override val component = JPanel()
        override val supportsDraftInsertion = true
        override fun navigate(uri: URI, onResult: ((BrowserLoadResult) -> Unit)?) = Unit
        override fun tryInsertDraftText(text: String, onResult: (BrowserTextInsertionResult) -> Unit) {
            onInsert(text)
            reply = onResult
        }
        override fun dispose() = Unit
    }
}
