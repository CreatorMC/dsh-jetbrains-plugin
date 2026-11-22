package com.creatormc.dsh.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DshSettingsValidatorTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test
    fun defaultsLeaveHomeUnsetAndEnableAutoStart() {
        val state = DshSettingsState()
        assertEquals("", state.dshHome)
        assertTrue(state.autoStartOnProjectOpen)
        assertNull(DshSettingsValidator.validate(state))
        assertTrue(DshSettingsValidator.commandEnvironment(state).isEmpty())

        state.dshHome = " \t "
        assertNull(DshSettingsValidator.validate(state))
        assertTrue(DshSettingsValidator.commandEnvironment(state).isEmpty())
    }

    @Test
    fun explicitHomeExpandsHomePrefixesAndNormalizesThePath() {
        val userHome = temporaryFolder.root
        val expected = userHome.toPath().resolve(".dsh")
        listOf("~", "\$USER_HOME\$", "%USERPROFILE%", "\$HOME").forEach { prefix ->
            assertEquals(expected, DshSettingsValidator.resolveDshHome("  $prefix/test/../.dsh  ", userHome.path))
        }
        assertEquals(userHome.toPath(), DshSettingsValidator.resolveDshHome("~", userHome.path))
        assertEquals(expected, DshSettingsValidator.resolveDshHome("~\\.dsh", userHome.path))
    }

    @Test
    fun rejectsInvalidExplicitHomeButAllowsDirectoriesThatDoNotYetExist() {
        val file = temporaryFolder.newFile()
        val state = DshSettingsState(dshHome = file.path)
        assertEquals(DshBundle.message("settings.error.home.directory"), DshSettingsValidator.validate(state))
        assertNull(DshSettingsValidator.validate(state, checkHomeDirectory = false))

        state.dshHome = File(temporaryFolder.root, "future home").path
        assertNull(DshSettingsValidator.validate(state))

        state.dshHome = "invalid\u0000path"
        assertEquals(DshBundle.message("settings.error.home.path"), DshSettingsValidator.validate(state, checkHomeDirectory = false))
    }

    @Test
    fun emptyPortRequestsOperatingSystemSelection() {
        assertEquals("0", DshSettingsValidator.portArgument("  "))
        assertEquals("43121", DshSettingsValidator.portArgument("43121"))
    }

    @Test
    fun portValidationDoesNotConstrainCommandPathOrExtension() {
        val state = DshSettingsState()
        state.dshExecutablePath = "relative path\\custom-command.anything"
        assertNull(DshSettingsValidator.validate(state))
        state.port = "65535"
        assertNull(DshSettingsValidator.validate(state))
        state.port = "65536"
        assertTrue(DshSettingsValidator.validate(state)!!.contains("1 to 65535"))
    }

    @Test
    fun processOutputTailKeepsOnlyTheMostRecentCharacters() {
        val tail = DshProcessOutputTail(maxCharacters = 6)
        tail.append("abc")
        tail.append("defgh")
        assertEquals("cdefgh", tail.snapshot())
    }

    @Test
    fun exitDiagnosticsIncludeOutputAndRedactReadyUrlToken() {
        val message = DshProcessDiagnostics.exitMessage(
            1,
            "startup failed\r\ndsh web: http://127.0.0.1:43121/?token=secret-value\r\n",
        )
        assertTrue(message.contains("DSH exited with code 1"))
        assertTrue(message.contains("startup failed"))
        assertTrue(message.contains("token=<redacted>"))
        assertTrue(!message.contains("secret-value"))
        val html = DshProcessDiagnostics.exitHtmlMessage(1, "failed <script>\nline two")
        assertTrue(html.contains("failed &lt;script&gt;<br>line two"))
        assertTrue(!html.contains("<script>"))
    }
}
