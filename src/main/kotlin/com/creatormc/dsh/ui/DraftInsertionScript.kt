package com.creatormc.dsh.ui

/** Builds a synchronous Lexical edit for the active composer without accessing the system clipboard. */
internal object DraftInsertionScript {
    fun create(referenceText: String): String = """
        (function () {
          const notInserted = () => console.log('not-inserted');
          try {
            const editors = Array.from(document.querySelectorAll(
              '[data-composer-input][contenteditable="true"][role="textbox"]'
            )).filter(function (element) {
              return element.isConnected && element.getAttribute('aria-disabled') !== 'true' && !element.closest('[inert]');
            });
            if (editors.length !== 1) return notInserted();
            const editorRoot = editors[0];
            const text = ${jsStringLiteral(referenceText)};
            // Never introduce the composer's reserved chip placeholders as literal path characters.
            if (!text || /[\r\n\u0000\uE100-\uE11D\uFFFC]/.test(text)) return notInserted();

            const lexicalEditor = editorRoot._editor || editorRoot.__lexicalEditor;
            const isBoundAndEditable = () => lexicalEditor?.getRootElement() === editorRoot && lexicalEditor.isEditable();
            // An open IME preedit belongs to the current composition, not to a host insertion.
            if (!isBoundAndEditable() || lexicalEditor.isComposing()) return notInserted();

            lexicalEditor.update(() => {
              // getEditorState() is the last commit. Only the pending state owns this update's selection.
              const state = lexicalEditor._pendingEditorState;
              const selection = state?._selection;
              if (selection === undefined) return notInserted();
              editorRoot.focus({ preventScroll: true });
              if (document.activeElement !== editorRoot || !isBoundAndEditable()) return notInserted();

              // NodeSelection also has insertText (a no-op), but not setTextNodeRange.
              if (typeof selection?.setTextNodeRange === 'function' && typeof selection.insertText === 'function') {
                selection.insertText(text);
                return;
              }
              const root = state._nodeMap?.get('root');
              if (!root) return notInserted();
              // Select the root boundary, not the end of the last paragraph.
              const end = root.getChildrenSize();
              const paragraph = root.select(end, end).insertParagraph();
              paragraph.selectEnd().insertText(text);
            }, { discrete: true });

          } catch (_) {
            // The editor may have unmounted. Never retry a possibly committed edit.
          }
        })();
    """.trimIndent()

    private fun jsStringLiteral(value: String): String = buildString(value.length + 2) {
        append('"')
        for (character in value) {
            when (character) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\b' -> append("\\b")
                '\u000c' -> append("\\f")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                '\u2028' -> append("\\u2028")
                '\u2029' -> append("\\u2029")
                else -> if (character.code < 0x20) append("\\u%04x".format(character.code)) else append(character)
            }
        }
        append('"')
    }
}
