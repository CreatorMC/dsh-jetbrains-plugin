package com.creatormc.dsh.reference

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DshReferenceTest {
    @Test
    fun formatsFileFolderAndWhitespacePaths() {
        assertEquals("@src/Main.kt ", format("src/Main.kt"))
        assertEquals("@src/ ", format("src", DshReference.Kind.DIRECTORY))
        assertEquals("@\"src/my file.kt\" ", format("src/my file.kt"))
        assertEquals("@./ ", format(".", DshReference.Kind.DIRECTORY))
    }

    @Test
    fun appendsInclusiveLineRangeDirectlyAfterThePath() {
        val path = "src/main/kotlin/com/creatormc/dsh/settings/DshBundle.kt"
        assertEquals("@$path:100-109 ", format(path, lines = LineRange(100, 109)))
        assertEquals("@src/Main.kt:3-3 ", format("src/Main.kt", lines = LineRange(3)))
        assertEquals("@\"src/my file.kt\":2-4 ", format("src/my file.kt", lines = LineRange(2, 4)))
        assertNull(format("src", DshReference.Kind.DIRECTORY, LineRange(1)))
    }

    @Test
    fun rejectsUnsafePathsAndInvalidRootKinds() {
        listOf("", "/root/file", "../outside", "src/../outside", "src/./file", "src//file", "src\\\"quoted.kt", "bad\npath").forEach {
            assertNull("should reject $it", format(it))
        }
        assertNull(format("."))
    }

    @Test
    fun turnsHalfOpenSelectionIntoOneBasedInclusiveLines() {
        val lines = listOf(0, 0, 0, 1, 1, 2)
        assertEquals(LineRange(1, 1), selectedLineRange(6, lines::get, 0, 3))
        assertEquals(LineRange(2, 3), selectedLineRange(6, lines::get, 3, 6))
        assertNull(selectedLineRange(6, lines::get, 0, 0))
        assertNull(selectedLineRange(6, lines::get, -1, 2))
        assertNull(selectedLineRange(6, lines::get, 2, 7))
    }

    private fun format(
        path: String,
        kind: DshReference.Kind = DshReference.Kind.FILE,
        lines: LineRange? = null,
    ) = DshReferenceFormatter.format(DshReference(path, kind, lines))
}
