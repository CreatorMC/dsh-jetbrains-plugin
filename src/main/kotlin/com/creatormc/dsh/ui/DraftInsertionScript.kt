package com.creatormc.dsh.ui

/** Builds a plain-text paste event for the active composer without accessing the system clipboard. */
internal object DraftInsertionScript {
    fun create(referenceText: String): String = """
        (function () {
          let editor;
          let paste;
          try {
            const editors = Array.from(document.querySelectorAll(
              '[data-composer-input][contenteditable="true"][role="textbox"]'
            )).filter(function (element) {
              return element.isConnected && element.getAttribute('aria-disabled') !== 'true' && !element.closest('[inert]');
            });
            if (editors.length !== 1) { console.log('not-inserted'); return; }
            editor = editors[0];
            const text = ${jsStringLiteral(referenceText)};
            if (!text || /[\r\n\u0000]/.test(text)) { console.log('not-inserted'); return; }

            editor.focus({ preventScroll: true });
            if (document.activeElement !== editor) { console.log('not-inserted'); return; }
            const data = new DataTransfer();
            data.setData('text/plain', text);
            paste = new ClipboardEvent('paste', { clipboardData: data, bubbles: true, cancelable: true });
          } catch (_) {
            console.log('not-inserted');
            return;
          }
          try { editor.dispatchEvent(paste); } catch (_) {}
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
