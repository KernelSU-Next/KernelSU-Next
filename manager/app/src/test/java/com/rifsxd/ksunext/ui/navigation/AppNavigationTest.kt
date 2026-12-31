package com.rifsxd.ksunext.ui.navigation

import androidx.compose.runtime.saveable.SaverScope
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventHandler
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.NavigationEventInput
import com.rifsxd.ksunext.ui.screen.FlashIt
import com.rifsxd.ksunext.ui.viewmodel.TemplateViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppNavigationTest {
    @Test
    fun shortcutInitializesSelectedTabWithoutChangingBackNavigation() {
        listOf(SuperUserScreenDestination, ModuleScreenDestination, SettingScreenDestination).forEach {
            val navigator = DestinationsNavigator.create(it)
            assertEquals(it, navigator.currentDestination)
            assertTrue(navigator.popBackStack())
            assertEquals(HomeScreenDestination, navigator.currentDestination)
        }
    }

    @Test
    fun shortcutNavigationPreservesExistingStacks() {
        val navigator = DestinationsNavigator.create()
        navigator.navigate(ModuleScreenDestination)
        navigator.navigate(ModuleRepoScreenDestination)
        navigator.navigate(SettingScreenDestination)
        val version = navigator.shortcutNavigationVersion

        navigator.navigateFromShortcut(ModuleScreenDestination)

        assertEquals(ModuleRepoScreenDestination, navigator.currentDestination)
        assertEquals(version + 1, navigator.shortcutNavigationVersion)
    }

    @Test
    fun switchingTabsRetainsEachBackStack() {
        val navigator = DestinationsNavigator.create()
        navigator.navigate(ModuleScreenDestination)
        navigator.navigate(ModuleRepoScreenDestination)
        navigator.navigate(MetaModuleScreenDestination)
        navigator.navigate(SettingScreenDestination)
        navigator.navigate(DeveloperScreenDestination)

        navigator.navigate(ModuleScreenDestination)
        assertEquals(MetaModuleScreenDestination, navigator.currentDestination)
        assertTrue(navigator.popBackStack())
        assertEquals(ModuleRepoScreenDestination, navigator.currentDestination)
        assertTrue(navigator.popBackStack())
        assertEquals(ModuleScreenDestination, navigator.currentDestination)
        assertTrue(navigator.popBackStack())
        assertEquals(HomeScreenDestination, navigator.currentDestination)
        assertFalse(navigator.popBackStack())

        navigator.navigate(SettingScreenDestination)
        assertEquals(DeveloperScreenDestination, navigator.currentDestination)
    }

    @Test
    fun editorResultAndBackStackAreSavedAndRestored() {
        val navigator = DestinationsNavigator.create()
        navigator.navigate(SettingScreenDestination)
        navigator.navigate(AppProfileTemplateScreenDestination)
        val templateEntry = navigator.stacks[navigator.currentTab].last()
        navigator.navigate(TemplateEditorScreenDestination(TemplateViewModel.TemplateInfo()))
        navigator.navigateBack(true)

        val snapshot = with(DestinationsNavigator.saver) {
            SaverScope { true }.save(navigator)
        }!!
        val restored = DestinationsNavigator.saver.restore(snapshot)!!
        assertEquals(AppProfileTemplateScreenDestination, restored.currentDestination)
        assertEquals(true, restored.editorResults[templateEntry.id])
        restored.consumeEditorResult(templateEntry.id)
        assertFalse(restored.editorResults.containsKey(templateEntry.id))
    }

    @Test
    fun repeatedDestinationsHaveDistinctEntryIds() {
        val navigator = DestinationsNavigator.create()
        navigator.navigate(DeveloperScreenDestination)
        val first = navigator.stacks[navigator.currentTab].last()
        navigator.navigate(DeveloperScreenDestination)
        val second = navigator.stacks[navigator.currentTab].last()
        assertNotEquals(first.id, second.id)
        assertTrue(navigator.popBackStack())
        assertEquals(first, navigator.stacks[navigator.currentTab].last())
    }

    @Test
    fun returningToTabRestoresDetailUntilItIsClosed() {
        val navigator = DestinationsNavigator.create()
        navigator.navigate(ModuleScreenDestination)
        navigator.navigate(ModuleRepoScreenDestination)
        navigator.navigate(SettingScreenDestination)

        navigator.navigate(ModuleScreenDestination)
        assertEquals(ModuleRepoScreenDestination, navigator.currentDestination)
        val snapshot = with(DestinationsNavigator.saver) {
            SaverScope { true }.save(navigator)
        }!!
        val restored = DestinationsNavigator.saver.restore(snapshot.copy(rootOnly = List(4) { true }))!!
        assertEquals(ModuleRepoScreenDestination, restored.currentDestination)
        assertTrue(restored.popBackStack())
        restored.navigate(SettingScreenDestination)
        restored.navigate(ModuleScreenDestination)
        assertEquals(ModuleScreenDestination, restored.currentDestination)
    }

    @Test
    fun inactiveTabNavigationDoesNotChangeTheSelectedTab() {
        val navigator = DestinationsNavigator.create()
        val moduleNavigator = navigator.forTab(navigator.topLevelIndex(ModuleScreenDestination))
        navigator.navigate(SettingScreenDestination)
        moduleNavigator.navigate(ModuleRepoScreenDestination)
        assertEquals(SettingScreenDestination, navigator.currentDestination)

        navigator.navigate(ModuleScreenDestination)
        assertEquals(ModuleRepoScreenDestination, navigator.currentDestination)
        navigator.navigate(SettingScreenDestination)
        assertTrue(moduleNavigator.popBackStack())
        assertEquals(SettingScreenDestination, navigator.currentDestination)
        assertFalse(moduleNavigator.popBackStack())
        assertEquals(SettingScreenDestination, navigator.currentDestination)
    }

    @Test
    fun systemBackOnlyPopsTheActivePage() {
        val navigator = DestinationsNavigator.create()
        navigator.navigate(ModuleScreenDestination)
        navigator.navigate(ModuleRepoScreenDestination)
        navigator.navigate(SettingScreenDestination)
        navigator.navigate(DeveloperScreenDestination)
        navigator.navigate(ModuleScreenDestination)

        val dispatcher = NavigationEventDispatcher()
        val input = object : NavigationEventInput() {
            fun back() = dispatchOnBackCompleted()
        }
        dispatcher.addInput(input)
        val moduleTab = navigator.topLevelIndex(ModuleScreenDestination)
        val settingsTab = navigator.topLevelIndex(SettingScreenDestination)
        val moduleDispatcher = PageNavigationEventDispatcher(dispatcher, active = true)
        val settingsDispatcher = PageNavigationEventDispatcher(dispatcher, active = false)
        var fallbackCount = 0

        dispatcher.addHandler(object : NavigationEventHandler<NavigationEventInfo.None>(NavigationEventInfo.None, true) {
            override fun onBackCompleted() {
                fallbackCount++
            }
        })
        val moduleHandler = object : NavigationEventHandler<NavigationEventInfo.None>(NavigationEventInfo.None, true) {
            override fun onBackCompleted() {
                navigator.forTab(moduleTab).popBackStack()
            }
        }
        moduleDispatcher.navigationEventDispatcher.addHandler(moduleHandler)
        settingsDispatcher.navigationEventDispatcher.addHandler(
            object : NavigationEventHandler<NavigationEventInfo.None>(NavigationEventInfo.None, true) {
                override fun onBackCompleted() {
                    navigator.forTab(settingsTab).popBackStack()
                }
            }
        )

        try {
            input.back()
            assertEquals(ModuleScreenDestination, navigator.currentDestination)
            assertEquals(DeveloperScreenDestination, navigator.stacks[settingsTab].last().destination)

            moduleHandler.isBackEnabled = false
            input.back()
            assertEquals(1, fallbackCount)
            assertEquals(DeveloperScreenDestination, navigator.stacks[settingsTab].last().destination)

            navigator.navigate(SettingScreenDestination)
            moduleDispatcher.setActive(false)
            settingsDispatcher.setActive(true)
            input.back()
            assertEquals(SettingScreenDestination, navigator.currentDestination)
            assertEquals(1, fallbackCount)
        } finally {
            moduleDispatcher.dispose()
            settingsDispatcher.dispose()
            dispatcher.dispose()
        }
    }

    @Test
    fun flashScreenAlwaysBlocksSwiping() {
        val navigator = DestinationsNavigator.create()
        navigator.navigate(FlashScreenDestination(FlashIt.FlashRestore))
        assertFalse(navigator.isSwipeEnabled)
        assertTrue(navigator.popBackStack())
        assertTrue(navigator.isSwipeEnabled)
    }

    @Test
    fun moduleActionAlwaysBlocksSwiping() {
        val navigator = DestinationsNavigator.create()
        navigator.navigate(ExecuteModuleActionScreenDestination("module"))
        assertFalse(navigator.isSwipeEnabled)
        val snapshot = with(DestinationsNavigator.saver) {
            SaverScope { true }.save(navigator)
        }!!
        val restored = DestinationsNavigator.saver.restore(snapshot)!!
        assertFalse(restored.isSwipeEnabled)
        assertTrue(restored.popBackStack())
        assertTrue(restored.isSwipeEnabled)
    }

    @Test
    fun criticalOperationsAreNotComposedInInactivePagePreviews() {
        assertFalse(shouldDisplayDestination(FlashScreenDestination(FlashIt.FlashRestore), false))
        assertFalse(shouldDisplayDestination(ExecuteModuleActionScreenDestination("module"), false))
        assertTrue(shouldDisplayDestination(ExecuteModuleActionScreenDestination("module"), true))
        assertTrue(shouldDisplayDestination(ModuleRepoScreenDestination, false))
    }

    @Test
    fun pagerPreviewFollowsCurrentPageUntilNavigationCatchesUp() {
        val dragging = PagerPreviewState(
            current = ModuleScreenDestination,
            settled = HomeScreenDestination,
            selected = HomeScreenDestination,
            isScrolling = true,
            isSyncing = false,
            isSwipeEnabled = true,
        )
        val preview = dragging.selection(null)
        assertEquals(ModuleScreenDestination, preview)

        val finished = dragging.copy(settled = ModuleScreenDestination, isScrolling = false)
        assertEquals(ModuleScreenDestination, finished.selection(preview))
        assertNull(finished.copy(selected = ModuleScreenDestination).selection(preview))
    }

    @Test
    fun pagerPreviewClearsWhenSwipeCancelsOrNavigationChanges() {
        val state = PagerPreviewState(
            current = HomeScreenDestination,
            settled = HomeScreenDestination,
            selected = HomeScreenDestination,
            isScrolling = false,
            isSyncing = false,
            isSwipeEnabled = true,
        )
        assertNull(state.selection(ModuleScreenDestination))
        assertNull(state.copy(isScrolling = true, isSyncing = true).selection(ModuleScreenDestination))
        assertNull(state.copy(isScrolling = true, isSwipeEnabled = false).selection(ModuleScreenDestination))
    }

    @Test
    fun swipeHapticsFollowPreviewSelectionChanges() {
        val state = PagerPreviewState(
            current = ModuleScreenDestination,
            settled = HomeScreenDestination,
            selected = HomeScreenDestination,
            isScrolling = true,
            isSyncing = false,
            isSwipeEnabled = true,
        )
        val preview = state.selection(null)
        assertTrue(state.shouldProvideHaptic(null, preview))
        assertFalse(state.shouldProvideHaptic(preview, state.selection(preview)))

        val returning = state.copy(current = HomeScreenDestination)
        assertTrue(returning.shouldProvideHaptic(preview, returning.selection(preview)))
        assertFalse(state.copy(isScrolling = false).shouldProvideHaptic(null, preview))
        assertFalse(state.copy(isSyncing = true).shouldProvideHaptic(null, preview))
        assertFalse(state.copy(isSwipeEnabled = false).shouldProvideHaptic(null, preview))
    }
}
