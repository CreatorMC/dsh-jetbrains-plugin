package com.creatormc.dsh.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DraftInsertionScriptTest {
    private val script = DraftInsertionScript.create("@src/file.kt ")

    @Test
    fun targetsOnlyTheUniqueAvailableHarnessComposer() {
        assertTrue(script.contains("[data-composer-input][contenteditable=\"true\"][role=\"textbox\"]"))
        assertTrue(script.contains("element.isConnected"))
        assertTrue(script.contains("element.getAttribute('aria-disabled') !== 'true'"))
        assertTrue(script.contains("!element.closest('[inert]')"))
        assertTrue(script.contains("editors.length !== 1"))
        assertTrue(script.contains("editorRoot._editor || editorRoot.__lexicalEditor"))
    }

    @Test
    fun insertsIntoTheWritableRangeOrANewFinalParagraphInOneDiscreteUpdate() {
        val update = script.substringAfter("lexicalEditor.update(() => {").substringBefore("}, { discrete: true });")
        assertTrue(update != script && update.contains("lexicalEditor._pendingEditorState"))
        assertTrue(update.substringBefore("editorRoot.focus(").contains("state?._selection"))
        assertTrue(update.contains("setTextNodeRange")) // NodeSelection.insertText is a no-op.
        assertTrue(update.contains("selection.insertText(text)"))
        assertTrue(update.contains("_nodeMap?.get('root')"))
        assertTrue(update.contains("root.select(end, end).insertParagraph()"))
        assertTrue(update.contains("paragraph.selectEnd().insertText(text)"))
        assertTrue(script.contains("{ discrete: true }"))
        assertFalse(script.contains("._editorState"))
        assertFalse(script.contains("getSelection("))
    }

    @Test
    fun leavesAnActiveCompositionAloneBeforeFocusingOrStartingAnEdit() {
        assertTrue(script.substringBefore("lexicalEditor.update(")
            .contains("lexicalEditor.isComposing()) return notInserted()"))
    }

    @Test
    fun neverSimulatesPasteOrReadsBackTheDom() {
        for (forbidden in listOf("ClipboardEvent", "dispatchEvent(", "navigator.clipboard", "textContent",
                "requestAnimationFrame", "fetch(", "XMLHttpRequest")) {
            assertFalse(forbidden, script.contains(forbidden))
        }
    }

    @Test
    fun safelyEscapesReferenceTextForJavaScriptLiteral() {
        val value = "@a\\b\"c\n\u2028 "
        val script = DraftInsertionScript.create(value)

        assertTrue(script.contains("const text = " + '"' + "@a\\\\b\\\"c\\n\\u2028 " + '"' + ";"))
        assertFalse(script.contains("const text = \"$value\""))
    }
}
