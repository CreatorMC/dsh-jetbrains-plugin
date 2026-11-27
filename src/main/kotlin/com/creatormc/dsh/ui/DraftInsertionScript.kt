package com.creatormc.dsh.ui

/** Builds a plain-text paste event for the active composer without accessing the system clipboard. */
internal object DraftInsertionScript {
    fun bridgeRequestExpression(requestId: String): String = "${jsStringLiteral(requestId)} + ':' + outcome"

    fun create(referenceText: String, reportExpression: String): String = """
        (function () {
          const finish = function (outcome) {
            try { $reportExpression; } catch (_) {}
          };
          try {
            const editors = Array.from(document.querySelectorAll(
              '[data-composer-input][contenteditable="true"][role="textbox"]'
            )).filter(function (element) {
              return element.isConnected && element.getAttribute('aria-disabled') !== 'true' && !element.closest('[inert]');
            });
            if (editors.length !== 1) { finish('not-inserted'); return; }
            const editor = editors[0];
            const text = ${jsStringLiteral(referenceText)};
            if (!text || /[\r\n\u0000]/.test(text)) { finish('not-inserted'); return; }

            editor.focus({ preventScroll: true });
            if (document.activeElement !== editor) { finish('not-inserted'); return; }
            const before = editor.textContent;
            const data = new DataTransfer();
            data.setData('text/plain', text);
            const paste = new ClipboardEvent('paste', { clipboardData: data, bubbles: true, cancelable: true });
            editor.dispatchEvent(paste);
            if (!paste.defaultPrevented) { finish('not-inserted'); return; }

            // DSH consumes the event and edits its own selection. Cancellation alone isn't proof of an edit.
            requestAnimationFrame(function () {
              const after = editor.textContent;
              finish(editor.isConnected && after !== before && after.includes(text) ? 'dom-updated' : 'not-inserted');
            });
          } catch (_) {
            finish('not-inserted');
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
