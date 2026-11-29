package com.creatormc.dsh.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DraftInsertionScriptTest {
    @Test
    fun dispatchesPlainTextPasteToTheUniqueActiveHarnessComposer() {
        val script = DraftInsertionScript.create("@src/file.kt ")

        assertTrue(script.contains("[data-composer-input][contenteditable=\"true\"][role=\"textbox\"]"))
        assertTrue(script.contains("editors.length !== 1"))
        assertTrue(script.contains("!element.closest('[inert]')"))
        assertTrue(script.contains("document.activeElement !== editor"))
        assertTrue(script.contains("data.setData('text/plain', text)"))
        assertTrue(script.contains("new ClipboardEvent('paste', { clipboardData: data"))
        assertTrue(script.contains("editor.dispatchEvent(paste)"))
        assertFalse(script.contains("navigator.clipboard"))
        assertFalse(script.contains("fetch("))
        assertFalse(script.contains("XMLHttpRequest"))
    }

    @Test
    fun logsOnlyBeforeDispatchAndNeverChecksTheInsertionResult() {
        val script = DraftInsertionScript.create("@src/file.kt ")
        val dispatch = "editor.dispatchEvent(paste)"

        assertTrue(script.contains(dispatch))
        assertTrue(script.substringBefore(dispatch).contains("console.log('not-inserted')"))
        assertFalse(script.substringAfter(dispatch).contains("console."))
        assertFalse(script.contains("defaultPrevented"))
        assertFalse(script.contains("textContent"))
        assertFalse(script.contains("requestAnimationFrame"))
    }

    @Test
    fun safelyEscapesReferenceTextForJavaScriptLiteral() {
        val value = "@a\\b\"c\n\u2028 "
        val script = DraftInsertionScript.create(value)

        assertTrue(script.contains("const text = " + '"' + "@a\\\\b\\\"c\\n\\u2028 " + '"' + ";"))
        assertFalse(script.contains("const text = \"$value\""))
    }
}
