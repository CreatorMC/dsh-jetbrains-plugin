package com.creatormc.dsh.ui

/** 生成脚本，用 Lexical 同步编辑当前草稿，不访问系统剪贴板。 */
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
            // 路径中不能包含草稿编辑器为内嵌标签预留的占位字符。
            if (!text || /[\r\n\u0000\uE100-\uE11D\uFFFC]/.test(text)) return notInserted();

            const lexicalEditor = editorRoot._editor || editorRoot.__lexicalEditor;
            const isBoundAndEditable = () => lexicalEditor?.getRootElement() === editorRoot && lexicalEditor.isEditable();
            // 输入法正在组字时，宿主不插入引用，以免打断当前组字。
            if (!isBoundAndEditable() || lexicalEditor.isComposing()) return notInserted();

            lexicalEditor.update(() => {
              // getEditorState() 返回上次提交的状态，本次更新的选区只能从待提交状态中读取。
              const state = lexicalEditor._pendingEditorState;
              const selection = state?._selection;
              if (selection === undefined) return notInserted();
              editorRoot.focus({ preventScroll: true });
              if (document.activeElement !== editorRoot || !isBoundAndEditable()) return notInserted();

              // NodeSelection 的 insertText 是空操作，且没有 setTextNodeRange 方法。
              if (typeof selection?.setTextNodeRange === 'function' && typeof selection.insertText === 'function') {
                selection.insertText(text);
                return;
              }
              const root = state._nodeMap?.get('root');
              if (!root) return notInserted();
              // 在根节点末尾插入新段落，而不是在最后一段的末尾追加文本。
              const end = root.getChildrenSize();
              const paragraph = root.select(end, end).insertParagraph();
              paragraph.selectEnd().insertText(text);
            }, { discrete: true });

          } catch (_) {
            // 编辑器可能已卸载；此次编辑也可能已经提交，因此不能重试。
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
