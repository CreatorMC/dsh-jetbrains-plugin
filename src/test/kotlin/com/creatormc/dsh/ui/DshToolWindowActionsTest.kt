package com.creatormc.dsh.ui

import com.creatormc.dsh.settings.DshBundle
import com.creatormc.dsh.settings.DshConnectionMode
import com.creatormc.dsh.settings.DshSessionStatus
import com.intellij.openapi.actionSystem.ActionPlaces
import com.intellij.openapi.actionSystem.ActionUiKind
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.ToggleAction
import com.intellij.openapi.actionSystem.impl.PresentationFactory
import com.intellij.openapi.actionSystem.impl.SimpleDataContext
import com.intellij.openapi.actionSystem.impl.Utils
import com.intellij.testFramework.LightPlatformTestCase
import com.intellij.testFramework.PlatformTestUtil
import java.net.URI

class DshToolWindowActionsTest : LightPlatformTestCase() {
    fun testMenuActionsCanBePinnedIndependentlyAndRestoredInTitleOrder() {
        val actions = DshToolWindowActions()
        val menu = actions.gearActions.childActionsOrStubs
        val (browser, settings) = actions.titleActions
        assertEquals(listOf(browser, settings), menu.take(2))
        assertNotNull(browser.templatePresentation.icon)
        assertNotNull(settings.templatePresentation.icon)
        val pins = (menu.last() as DefaultActionGroup).also { assertTrue(it.isPopup) }.childActionsOrStubs
        val (pinBrowser, pinSettings) = pins.map { it as ToggleAction }
        assertEquals(listOf(browser, settings).map { it.templatePresentation.text }, pins.map { it.templatePresentation.text })

        val context = SimpleDataContext.getProjectContext(project)
        fun shown(bar: DshToolWindowActions): List<AnAction> {
            val expanded = Utils.expandActionGroupAsync(
                DefaultActionGroup(bar.titleActions), PresentationFactory(), context,
                ActionPlaces.TOOLWINDOW_TITLE, ActionUiKind.TOOLBAR, false,
            )
            return checkNotNull(PlatformTestUtil.assertPromiseSucceeds(expanded))
        }
        fun toggle(pin: ToggleAction) = pin.actionPerformed(event(pin))
        try {
            assertFalse(pinBrowser.isSelected(event(pinBrowser)))
            assertFalse(pinSettings.isSelected(event(pinSettings)))
            assertEmpty(shown(actions))
            toggle(pinSettings)
            assertEquals(listOf(settings), shown(actions))
            toggle(pinBrowser)
            assertEquals(listOf(browser, settings), shown(actions)) // Independent of click order.
            assertTrue(event(browser).presentation.isVisible)
            assertTrue(event(settings).presentation.isVisible)

            val reopened = DshToolWindowActions()
            assertEquals(reopened.titleActions, shown(reopened))
            toggle(pinSettings)
            assertEquals(listOf(reopened.titleActions.first()), shown(reopened))
            toggle(pinBrowser)
            assertEmpty(shown(reopened))
        } finally {
            pinBrowser.setSelected(event(pinBrowser), false)
            pinSettings.setSelected(event(pinSettings), false)
        }
    }

    fun testBrowserUsesCurrentSessionAtClickTimeWithoutLosingPrivateSuffixOrMountPath() {
        val local = URI("http://127.0.0.1:49152/?token=test-only")
        val remote = URI("https://example.invalid/harness%20ui/?token=a%2Bb#route%2Fone")
        var status: DshSessionStatus = DshSessionStatus.Ready(1, DshConnectionMode.LOCAL, local)
        val opened = mutableListOf<URI>()
        val browser = DshToolWindowActions(sessionStatus = { status }, openBrowser = { p, uri ->
            assertSame(project, p)
            opened.add(uri)
        }).titleActions.first()
        val menuItem = event(browser)
        assertTrue(menuItem.presentation.isEnabledAndVisible)
        browser.actionPerformed(menuItem)
        status = DshSessionStatus.OpeningRemote(2, remote)
        assertTrue(event(browser).presentation.isEnabled)
        browser.actionPerformed(menuItem) // Same menu item, different active entry URL.
        status = DshSessionStatus.Ready(2, DshConnectionMode.REMOTE, remote)
        browser.actionPerformed(menuItem)
        for (unavailable in listOf(
            DshSessionStatus.Idle, DshSessionStatus.Disabled, DshSessionStatus.StoppingLocal, DshSessionStatus.LocalStopFailed,
            DshSessionStatus.NeedsConfiguration(DshConnectionMode.LOCAL), DshSessionStatus.Starting(DshConnectionMode.REMOTE),
            DshSessionStatus.Failed(DshConnectionMode.REMOTE, "failed"),
        )) {
            status = unavailable
            val presentation = event(browser).presentation
            assertTrue(presentation.isVisible)
            assertFalse(presentation.isEnabled)
            assertFalse(event(browser, title = true).presentation.isEnabled)
            browser.actionPerformed(menuItem)
        }
        assertEquals(listOf(local, remote, remote), opened)
    }

    fun testSettingsOpensForCurrentProjectEvenWithoutASession() {
        var calls = 0
        val actions = DshToolWindowActions(sessionStatus = { null }, openSettings = {
            assertSame(project, it)
            calls++
        })
        val settings = actions.titleActions.last()
        val menuItem = event(settings)
        assertTrue(menuItem.presentation.isEnabledAndVisible)
        assertEquals(DshBundle.message("toolwindow.action.openSettings"), menuItem.presentation.text)
        settings.actionPerformed(menuItem)
        val noProject = event(settings, context = DataContext.EMPTY_CONTEXT)
        assertFalse(noProject.presentation.isEnabled)
        settings.actionPerformed(noProject)
        assertEquals(1, calls)
    }

    private fun event(
        action: AnAction,
        title: Boolean = false,
        context: DataContext = DataContext { if (it == CommonDataKeys.PROJECT.name) project else null },
    ): AnActionEvent = AnActionEvent.createEvent(
        action, context, null, if (title) ActionPlaces.TOOLWINDOW_TITLE else ActionPlaces.TOOLWINDOW_POPUP,
        if (title) ActionUiKind.TOOLBAR else ActionUiKind.POPUP, null,
    ).also(action::update)
}
