package com.creatormc.dsh.ui

/** Builds a minimal script for attempting a plain-text append through the composer DOM. */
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
            if (!text || /[\\r\\n\\u0000]/.test(text)) { finish('not-inserted'); return; }

            // Appending is deliberate: context-menu focus may have displaced the user's old caret.
            editor.focus({ preventScroll: true });
            const selection = window.getSelection();
            if (!selection) { finish('not-inserted'); return; }
            const range = document.createRange();
            range.selectNodeContents(editor);
            range.collapse(false);
            selection.removeAllRanges();
            selection.addRange(range);

            const before = editor.textContent || '';
            const separator = before.length && !/\s$/.test(before) ? ' ' : '';
            const insertion = separator + text;
            const accepted = document.execCommand('insertText', false, insertion);
            const expected = before + insertion;
            if (!accepted || editor.textContent !== expected) { finish('not-inserted'); return; }

            // Let Lexical process the beforeinput/input events and reconcile its DOM before reporting.
            requestAnimationFrame(function () {
              requestAnimationFrame(function () {
                const current = document.querySelectorAll(
                  '[data-composer-input][contenteditable="true"][role="textbox"]'
                );
                finish(editor.isConnected && current.length === 1 && editor.textContent === expected
                  ? 'dom-updated' : 'not-inserted');
              });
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
