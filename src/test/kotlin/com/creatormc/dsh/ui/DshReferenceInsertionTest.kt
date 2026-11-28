package com.creatormc.dsh.ui

import java.net.URI
import javax.swing.JPanel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DshReferenceInsertionTest {
    private val reference = "@\"src/My File.kt\" (lines 2-4) "
    private val clipboardWrites = mutableListOf<String>()
    private val surface = FakeSurface()
    private var disposed = false

    @Test
    fun domUpdateInsertsTheOriginalReferenceWithoutCopying() {
        insert()
        assertEquals(listOf(reference), surface.insertions)
        surface.reply(BrowserTextInsertionResult.DomUpdated)
        assertTrue(clipboardWrites.isEmpty())
    }

    @Test
    fun notInsertedCopiesTheOriginalReferenceOnce() {
        insert()
        assertTrue(clipboardWrites.isEmpty())
        surface.reply(BrowserTextInsertionResult.NotInserted)
        assertEquals(listOf(reference), clipboardWrites)
    }

    @Test
    fun missingSurfaceCopiesTheOriginalReferenceOnce() {
        insert { it(null) }
        assertEquals(listOf(reference), clipboardWrites)
    }

    @Test
    fun clipboardFailureDoesNotEscapeOrTriggerARetry() {
        for (failure in listOf(IllegalStateException("clipboard busy"), UnsatisfiedLinkError("clipboard unavailable"))) {
            val attempts = mutableListOf<String>()
            insertReferenceOrCopy(reference, { false }, { it(surface) }) { text ->
                attempts += text
                throw failure
            }
            surface.reply(BrowserTextInsertionResult.NotInserted)
            assertEquals(listOf(reference), attempts)
        }
    }

    @Test
    fun malformedReferencesNeitherRequestASurfaceNorCopy() {
        for (text in listOf("file.kt ", "@file.kt", "@a\nb ", "@a\rb ", "@a\u0000b ")) {
            assertIgnored(text)
        }
    }

    @Test
    fun disposedRequestNeitherRequestsASurfaceNorCopies() {
        disposed = true
        assertIgnored(reference)
    }

    @Test
    fun disposalWhileWaitingForInsertionSuppressesTheClipboardFallback() {
        insert()
        disposed = true
        surface.reply(BrowserTextInsertionResult.NotInserted)
        assertTrue(clipboardWrites.isEmpty())
    }

    @Test
    fun disposalWhileWaitingForTheSurfacePreventsBothInsertionAndCopy() {
        lateinit var provideSurface: (BrowserSurface?) -> Unit
        insert { provideSurface = it }
        disposed = true
        provideSurface(surface)
        assertTrue(surface.insertions.isEmpty())
        assertTrue(clipboardWrites.isEmpty())
    }

    private fun insert(text: String = reference, withSurface: ((BrowserSurface?) -> Unit) -> Unit = { it(surface) }) =
        insertReferenceOrCopy(text, { disposed }, withSurface, clipboardWrites::add)

    private fun assertIgnored(text: String) {
        var requests = 0
        insert(text) { requests++ }
        assertEquals("Unexpected surface request for $text", 0, requests)
        assertTrue(clipboardWrites.isEmpty())
    }

    private class FakeSurface : BrowserSurface {
        val insertions = mutableListOf<String>()
        lateinit var reply: (BrowserTextInsertionResult) -> Unit
            private set

        override val component = JPanel()
        override val supportsDraftInsertion = true
        override fun navigate(uri: URI, onResult: ((BrowserLoadResult) -> Unit)?) = Unit
        override fun tryInsertDraftText(text: String, onResult: (BrowserTextInsertionResult) -> Unit) {
            insertions += text
            reply = onResult
        }
        override fun dispose() = Unit
    }
}
