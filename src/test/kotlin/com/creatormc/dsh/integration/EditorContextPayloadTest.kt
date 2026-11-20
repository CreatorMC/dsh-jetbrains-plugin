package com.creatormc.dsh.integration

import org.junit.Assert.assertEquals
import org.junit.Test

class EditorContextPayloadTest {
    @Test
    fun selectionCanCarrySourceLocationWithoutIdeTypes() {
        val payload = EditorContextPayload(
            content = "fun answer() = 42",
            source = EditorContextPayload.Source.SELECTION,
            projectRelativePath = "src/Answer.kt",
            languageId = "kotlin",
            startOffset = 10,
            endOffset = 17,
            startLine = 3,
            endLine = 3,
        )

        assertEquals(EditorContextPayload.Source.SELECTION, payload.source)
        assertEquals("src/Answer.kt", payload.projectRelativePath)
        assertEquals(10, payload.startOffset)
        assertEquals(17, payload.endOffset)
    }

    @Test
    fun fileContextRequiresProjectRelativePath() {
        try {
            EditorContextPayload(content = "", source = EditorContextPayload.Source.FILE)
            throw AssertionError("Expected a file context without a path to be rejected")
        } catch (expected: IllegalArgumentException) {
            assertEquals("A file context must include its project-relative path", expected.message)
        }
    }

    @Test
    fun lineRangesMustBePairedAndOrdered() {
        val unmatchedLine = runCatching {
            EditorContextPayload(
                content = "text",
                source = EditorContextPayload.Source.SELECTION,
                startLine = 3,
            )
        }.exceptionOrNull()
        val reversedLines = runCatching {
            EditorContextPayload(
                content = "text",
                source = EditorContextPayload.Source.SELECTION,
                startLine = 4,
                endLine = 2,
            )
        }.exceptionOrNull()

        assertEquals(IllegalArgumentException::class, unmatchedLine!!::class)
        assertEquals(IllegalArgumentException::class, reversedLines!!::class)
    }

    @Test
    fun projectRelativePathsMustBeNormalizedAndRelative() {
        listOf("", " ", "/root.kt", "C:/root.kt", "../secret.kt", "src/../secret.kt", "src\\secret.kt", "src//file.kt", "./file.kt")
            .forEach { path ->
                val failure = runCatching {
                    EditorContextPayload(
                        content = "text",
                        source = EditorContextPayload.Source.FILE,
                        projectRelativePath = path,
                    )
                }.exceptionOrNull()
                assertEquals("Expected invalid path to be rejected: $path", IllegalArgumentException::class, failure!!::class)
            }
    }

    @Test
    fun offsetsMustStayWithinContentAndLinesAreOneBased() {
        val oversizedOffset = runCatching {
            EditorContextPayload(
                content = "hi",
                source = EditorContextPayload.Source.SELECTION,
                startOffset = 1,
                endOffset = 3,
            )
        }.exceptionOrNull()
        val zeroBasedLine = runCatching {
            EditorContextPayload(
                content = "hi",
                source = EditorContextPayload.Source.SELECTION,
                startLine = 0,
                endLine = 1,
            )
        }.exceptionOrNull()

        assertEquals(IllegalArgumentException::class, oversizedOffset!!::class)
        assertEquals(IllegalArgumentException::class, zeroBasedLine!!::class)
    }

    @Test
    fun offsetsMustBeAValidPairAndOrdered() {
        val unmatchedOffset = runCatching {
            EditorContextPayload(
                content = "text",
                source = EditorContextPayload.Source.SELECTION,
                startOffset = 2,
            )
        }.exceptionOrNull()
        val reversedRange = runCatching {
            EditorContextPayload(
                content = "text",
                source = EditorContextPayload.Source.SELECTION,
                startOffset = 5,
                endOffset = 4,
            )
        }.exceptionOrNull()

        assertEquals(IllegalArgumentException::class, unmatchedOffset!!::class)
        assertEquals(IllegalArgumentException::class, reversedRange!!::class)
    }
}
