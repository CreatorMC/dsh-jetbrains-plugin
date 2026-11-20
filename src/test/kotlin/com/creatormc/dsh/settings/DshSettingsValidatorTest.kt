package com.creatormc.dsh.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DshSettingsValidatorTest {
    @Test
    fun defaultsUseCurrentUserHomeAndAutoStart() {
        val state = DshSettingsState()
        val userHome = if (System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) {
            System.getenv("USERPROFILE")?.takeIf { it.isNotBlank() } ?: System.getProperty("user.home")
        } else {
            System.getProperty("user.home")
        }
        assertEquals(File(userHome, ".dsh").absoluteFile.normalize().path, state.dshHome)
        assertTrue(state.autoStartOnProjectOpen)
        assertEquals(state.dshHome, DshSettingsValidator.commandEnvironment(state)["DSH_HOME"])
        assertEquals("C:\\Users\\Alice\\.dsh", DshSettingsValidator.resolveDshHome(DshSettingsState.LEGACY_DEFAULT_DSH_HOME, "C:\\Users\\Alice"))
    }

    @Test
    fun oldPlaceholderSettingIsUpgradedWithoutChangingCustomPaths() {
        val service = DshSettingsService()
        val legacy = DshSettingsState().also { it.dshHome = DshSettingsState.LEGACY_DEFAULT_DSH_HOME }
        service.loadState(legacy)
        assertEquals(DshSettingsState.DEFAULT_DSH_HOME, service.settings().dshHome)

        val custom = DshSettingsState().also { it.dshHome = "C:\\Other\\dsh-data" }
        service.loadState(custom)
        assertEquals(custom.dshHome, service.settings().dshHome)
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
    fun missingExecutablePathRequiresConfigurationEvenWhenAutomaticStartupIsDisabled() {
        val missing = DshSettingsState()
        assertEquals(DshProjectProcessService.Status.NeedsConfiguration, DshProcessStatusPolicy.statusForSettings(missing))

        missing.autoStartOnProjectOpen = false
        assertEquals(DshProjectProcessService.Status.NeedsConfiguration, DshProcessStatusPolicy.statusForSettings(missing))

        missing.dshExecutablePath = "dsh.cmd"
        assertEquals(DshProjectProcessService.Status.Disabled, DshProcessStatusPolicy.statusForSettings(missing))
        missing.autoStartOnProjectOpen = true
        assertNull(DshProcessStatusPolicy.statusForSettings(missing))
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

    @Test
    fun commandUsesConfiguredCmdScriptAndDshHomeEnvironment() {
        val state = DshSettingsState().also {
            it.dshExecutablePath = "C:\\Tools\\dsh.cmd"
            it.port = ""
            it.dshHome = DshSettingsState.LEGACY_DEFAULT_DSH_HOME
        }
        assertEquals(listOf("web", "--port", "0", "--no-open"), DshSettingsValidator.commandArguments(state))
        assertEquals(listOf("/d", "/s", "/c", "call", "C:\\Tools\\dsh.cmd", "web", "--port", "0", "--no-open"), DshSettingsValidator.commandInterpreterArguments(state))
        assertEquals("C:\\Users\\Alice\\.dsh", DshSettingsValidator.commandEnvironment(state, "C:\\Users\\Alice")["DSH_HOME"])
    }
}
