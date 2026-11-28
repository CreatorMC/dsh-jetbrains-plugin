package com.creatormc.dsh.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DraftInsertionScriptTest {
    @Test
    fun targetsOnlyUniqueActiveHarnessComposerAndReportsDomEvidence() {
        val script = DraftInsertionScript.create("@src/file.kt ", "window.testQuery")

        assertTrue(script.contains("[data-composer-input][contenteditable=\"true\"][role=\"textbox\"]"))
        assertTrue(script.contains("editors.length !== 1"))
        assertTrue(script.contains("!element.closest('[inert]')"))
        assertTrue(script.contains("data.setData('text/plain', text)"))
        assertTrue(script.contains("new ClipboardEvent('paste', { clipboardData: data"))
        assertTrue(script.contains("editor.dispatchEvent(paste)"))
        assertFalse(script.contains("navigator.clipboard"))
        assertTrue(script.contains("requestAnimationFrame(function ()"))
        assertTrue(script.contains("'dom-updated' : 'not-inserted'"))
        assertFalse(script.contains("fetch("))
        assertFalse(script.contains("XMLHttpRequest"))
    }

    @Test
    fun bridgeRequestIncludesQuotedRequestIdAndOutcome() {
        assertEquals("\"a1b2\" + ':' + outcome", DraftInsertionScript.bridgeRequestExpression("a1b2"))
    }

    @Test
    fun safelyEscapesReferenceTextForJavaScriptLiteral() {
        val value = "@a\\b\"c\n\u2028 "
        val script = DraftInsertionScript.create(value, "window.testQuery")

        assertTrue(script.contains("const text = " + '"' + "@a\\\\b\\\"c\\n\\u2028 " + '"' + ";"))
        assertTrue(script.contains("try { window.testQuery; } catch (_) {}"))
        assertFalse(script.contains("const text = \"$value\""))
    }
}
