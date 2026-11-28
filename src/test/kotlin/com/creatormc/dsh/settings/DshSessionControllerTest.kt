package com.creatormc.dsh.settings

import com.intellij.openapi.Disposable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI

class DshSessionControllerTest {
    @Test
    fun localAutoStartWaitsForFirstShowAndDoesNotRestartAfterStop() {
        val fixture = Fixture(local())
        val session = fixture.session
        assertEquals(DshSessionStatus.Idle, session.status)
        assertTrue(fixture.events.isEmpty())

        session.windowVisibilityChanged(true)
        assertEquals(DshSessionStatus.Starting(DshConnectionMode.LOCAL), session.status)
        assertEquals(listOf("launch"), fixture.events)
        fixture.localResult(DshProcessEvent.Ready(LOCAL_URL))
        assertEquals(DshSessionStatus.Ready(1, DshConnectionMode.LOCAL, LOCAL_URL), session.status)

        session.stop()
        session.windowVisibilityChanged(false)
        session.windowVisibilityChanged(true)
        assertEquals(DshSessionStatus.Idle, session.status)
        assertEquals(listOf("launch", "stop"), fixture.events)
    }

    @Test
    fun missingSettingsAndDisabledAutoDoNotStartEitherBackend() {
        for (mode in DshConnectionMode.entries) {
            val noAddress = DshSettingsState(connectionMode = mode, autoStartOnProjectOpen = false)
            val missing = Fixture(noAddress)
            missing.session.windowVisibilityChanged(true)
            assertEquals(DshSessionStatus.NeedsConfiguration(mode), missing.session.status)
            assertTrue(missing.events.isEmpty())

            val configured = Fixture(if (mode == DshConnectionMode.LOCAL) local(auto = false) else remote(auto = false))
            configured.session.windowVisibilityChanged(true)
            assertEquals(DshSessionStatus.Disabled, configured.session.status)
            assertTrue(configured.events.isEmpty())
        }
    }

    @Test
    fun remoteAutoStartWaitsForFirstShowAndForBrowserSuccess() {
        val fixture = Fixture(remote())
        val session = fixture.session
        assertTrue(fixture.events.isEmpty())

        session.windowVisibilityChanged(true)
        assertEquals(DshSessionStatus.Starting(DshConnectionMode.REMOTE), session.status)
        fixture.remoteResult(REMOTE_URL.toString())
        assertEquals(DshSessionStatus.OpeningRemote(1, REMOTE_URL), session.status)
        assertFalse(fixture.timeoutCancelled)
        session.remoteLoaded(1)
        assertEquals(DshSessionStatus.Ready(1, DshConnectionMode.REMOTE, REMOTE_URL), session.status)
        assertTrue(fixture.timeoutCancelled)

        session.stop()
        session.windowVisibilityChanged(false)
        session.windowVisibilityChanged(true)
        assertEquals(DshSessionStatus.Idle, session.status)
        assertEquals(listOf("resolve"), fixture.events)
    }

    @Test
    fun invalidLocalConfigurationPreventsAutomaticLaunch() {
        val fixture = Fixture(local().apply { port = "65536" })
        fixture.session.windowVisibilityChanged(true)
        assertTrue(fixture.events.isEmpty())
        assertEquals(DshSessionStatus.Failed(DshConnectionMode.LOCAL, DshBundle.message("settings.error.port")), fixture.session.status)
    }

    @Test
    fun manualSwitchCancelsOldModeAndIgnoresStaleCallbacks() {
        val fixture = Fixture(local())
        val session = fixture.session
        session.startManually(local())
        val previousLaunch = fixture.localResult
        session.startManually(remote(), parse(REMOTE_URL))
        assertEquals(listOf("launch", "stop"), fixture.events)
        assertEquals(DshSessionStatus.OpeningRemote(2, REMOTE_URL), session.status)
        previousLaunch(DshProcessEvent.Ready(LOCAL_URL))
        assertEquals(DshSessionStatus.OpeningRemote(2, REMOTE_URL), session.status)

        session.startManually(local(auto = false))
        session.remoteLoaded(2)
        session.remoteFailed(2, "obsolete")
        assertEquals(DshSessionStatus.Starting(DshConnectionMode.LOCAL), session.status)
        fixture.localResult(DshProcessEvent.Ready(LOCAL_URL))
        assertEquals(DshSessionStatus.Ready(3, DshConnectionMode.LOCAL, LOCAL_URL), session.status)
    }

    @Test
    fun waitsForLocalTerminationBeforeOpeningRemoteAndLetsStopBeRetried() {
        val fixture = Fixture(local(), stopImmediately = false)
        val session = fixture.session
        session.startManually(local())
        session.startManually(remote(), parse(REMOTE_URL))
        assertEquals(DshSessionStatus.Starting(DshConnectionMode.REMOTE), session.status)
        assertEquals(listOf("launch", "stop"), fixture.events)

        fixture.localStopped(false)
        assertEquals(DshSessionStatus.LocalStopFailed, session.status)
        session.startManually(remote(), parse(REMOTE_URL))
        assertEquals(DshSessionStatus.Starting(DshConnectionMode.REMOTE), session.status)
        fixture.localStopped(true)
        assertEquals(DshSessionStatus.OpeningRemote(3, REMOTE_URL), session.status)
    }

    @Test
    fun cancelledTimeoutCannotDisconnectAnAlreadyLoadedRemotePage() {
        val fixture = Fixture(remote())
        val session = fixture.session
        session.startManually(remote(), parse(REMOTE_URL))
        session.remoteLoaded(1)
        fixture.timeout() // A timer may already have posted to the EDT when cancel is called.
        assertEquals(DshSessionStatus.Ready(1, DshConnectionMode.REMOTE, REMOTE_URL), session.status)
    }

    @Test
    fun remoteTimeoutAndFailureAllowRetryAndIgnoreOldCompletion() {
        val fixture = Fixture(remote())
        val session = fixture.session
        session.windowVisibilityChanged(true)
        val obsoleteResolution = fixture.remoteResult
        fixture.timeout()
        assertEquals(DshSessionStatus.Failed(DshConnectionMode.REMOTE, DshBundle.message("remote.error.timeout")), session.status)
        obsoleteResolution(REMOTE_URL.toString())
        assertTrue(session.status is DshSessionStatus.Failed)

        session.startManually(remote(), parse(REMOTE_URL))
        session.remoteFailed(2, "unavailable")
        assertEquals(DshSessionStatus.Failed(DshConnectionMode.REMOTE, "unavailable"), session.status)
        session.startManually(remote(), parse(REMOTE_URL))
        session.remoteLoaded(2)
        assertEquals(DshSessionStatus.OpeningRemote(3, REMOTE_URL), session.status)
        session.remoteLoaded(3)
        assertEquals(DshSessionStatus.Ready(3, DshConnectionMode.REMOTE, REMOTE_URL), session.status)
    }

    @Test
    fun requiredRemoteCredentialIsNotSilentlyOmitted() {
        val fixture = Fixture(remote())
        fixture.session.windowVisibilityChanged(true)
        fixture.remoteResult(null)
        assertEquals(
            DshSessionStatus.Failed(DshConnectionMode.REMOTE, DshBundle.message("remote.error.credentials")),
            fixture.session.status,
        )
    }

    @Test
    fun applyingUnselectedFieldsOrClipboardPreferenceDoesNotDisturbRunningSession() {
        val fixture = Fixture(local())
        val session = fixture.session
        session.windowVisibilityChanged(true)
        fixture.localResult(DshProcessEvent.Ready(LOCAL_URL))
        val saved = local().apply { remoteAddress = REMOTE_URL.toString() }
        session.settingsChanged(saved, parse(REMOTE_URL))
        session.settingsChanged(saved.copy(copyReferenceToClipboard = true), null)
        assertEquals(DshSessionStatus.Ready(1, DshConnectionMode.LOCAL, LOCAL_URL), session.status)
        assertEquals(listOf("launch"), fixture.events)
    }

    @Test
    fun changedTargetWaitsForNextShowWhenWindowIsHidden() {
        val fixture = Fixture(local())
        val session = fixture.session
        session.windowVisibilityChanged(true)
        session.windowVisibilityChanged(false)
        session.settingsChanged(remote(), parse(REMOTE_URL))
        assertEquals(DshSessionStatus.Idle, session.status)
        assertEquals(listOf("launch", "stop"), fixture.events)
        session.windowVisibilityChanged(true)
        assertEquals(listOf("launch", "stop", "resolve"), fixture.events)
        fixture.remoteResult(REMOTE_URL.toString())
        assertEquals(DshSessionStatus.OpeningRemote(2, REMOTE_URL), session.status)
    }

    @Test
    fun applyingManuallyConnectedDraftDoesNotReloadSamePage() {
        val fixture = Fixture(local())
        val session = fixture.session
        val address = parse(REMOTE_URL)
        session.startManually(remote(), address)
        session.windowVisibilityChanged(true)
        session.remoteLoaded(1)
        session.settingsChanged(remote(), address)
        assertEquals(DshSessionStatus.Ready(1, DshConnectionMode.REMOTE, REMOTE_URL), session.status)
        assertTrue(fixture.events.isEmpty())
    }

    @Test
    fun disposingRunningLocalSessionRequestsStopOnceAndIgnoresLateCallbacks() {
        val fixture = Fixture(local(), stopImmediately = false)
        val session = fixture.session
        session.startManually(local())
        val lateResult = fixture.localResult

        session.dispose()
        session.dispose()
        assertEquals(listOf("launch", "stop"), fixture.events)

        fixture.localStopped(true)
        lateResult(DshProcessEvent.Ready(LOCAL_URL))
        assertEquals(DshSessionStatus.Starting(DshConnectionMode.LOCAL), session.status)
        assertEquals(listOf("launch", "stop"), fixture.events)
    }

    @Test
    fun disposingRemoteSessionCancelsTimeoutWithoutStoppingLocalProcess() {
        val fixture = Fixture(remote())
        val session = fixture.session
        session.startManually(remote(), parse(REMOTE_URL))
        session.dispose()

        assertTrue(fixture.timeoutCancelled)
        assertEquals(listOf<String>(), fixture.events)
        session.remoteLoaded(1)
        assertEquals(DshSessionStatus.OpeningRemote(1, REMOTE_URL), session.status)
    }

    @Test
    fun buttonStateTracksBusyCompletionAndMutualExclusion() {
        val local = DshConnectionMode.LOCAL
        val remote = DshConnectionMode.REMOTE
        assertEquals(DshActionPresentation("settings.action.start", false, true), DshSessionStatus.Idle.actionPresentation(local, local))
        assertEquals(DshActionPresentation("settings.action.connect", false, false), DshSessionStatus.Idle.actionPresentation(remote, local))
        val starting = DshSessionStatus.Starting(local)
        assertEquals(DshActionPresentation("settings.action.starting", true, true), starting.actionPresentation(local, local))
        val connecting = DshSessionStatus.OpeningRemote(1, REMOTE_URL)
        assertEquals(DshActionPresentation("settings.action.connecting", true, true), connecting.actionPresentation(remote, remote))
        val running = DshSessionStatus.Ready(1, local, LOCAL_URL)
        assertEquals(DshActionPresentation("settings.action.stop", false, true), running.actionPresentation(local, remote))
        val connected = DshSessionStatus.Ready(1, remote, REMOTE_URL)
        assertEquals(DshActionPresentation("settings.action.disconnect", false, true), connected.actionPresentation(remote, remote))
    }

    private class Fixture(initial: DshSettingsState, private val stopImmediately: Boolean = true) {
        val events = mutableListOf<String>()
        lateinit var localStopped: (Boolean) -> Unit
        lateinit var localResult: (DshProcessEvent) -> Unit
        lateinit var remoteResult: (String?) -> Unit
        lateinit var timeout: () -> Unit
        var timeoutCancelled = false
        val session = DshSessionController(
            initial,
            launchLocal = { _, callback -> events += "launch"; localResult = callback },
            stopLocal = { callback ->
                events += "stop"
                localStopped = callback
                if (stopImmediately) callback(true)
            },
            resolveRemote = { _, callback -> events += "resolve"; remoteResult = callback },
            scheduleRemoteTimeout = { callback ->
                timeout = callback
                timeoutCancelled = false
                Disposable { timeoutCancelled = true }
            },
        )
    }

    companion object {
        private val LOCAL_URL = URI("http://127.0.0.1:3080/?token=sample")
        private val REMOTE_URL = URI("https://harness.example.com/ui/?token=sample")
        private fun local(auto: Boolean = true) = DshSettingsState(dshExecutablePath = "dsh.cmd", autoStartOnProjectOpen = auto)
        private fun remote(auto: Boolean = true) = DshSettingsState(
            connectionMode = DshConnectionMode.REMOTE, remoteAddress = "https://harness.example.com/ui/", autoStartOnProjectOpen = auto,
        )
        private fun parse(uri: URI) = requireNotNull(DshRemoteAddress.parse(uri.toString()))
    }
}
