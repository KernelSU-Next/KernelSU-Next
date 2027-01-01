package com.rifsxd.ksunext.ui.navigation

import androidx.compose.runtime.saveable.SaverScope
import com.rifsxd.ksunext.ui.viewmodel.TemplateViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppNavigationTest {
    @Test
    fun mainTabsStayInTheMainActivity() {
        val navigator = DestinationsNavigator.create()
        val host = RecordingActivityHost()
        navigator.bindActivityHost(host, finishOnBack = false)

        navigator.navigate(SettingScreenDestination)
        navigator.navigate(ModuleScreenDestination)

        assertEquals(ModuleScreenDestination, navigator.currentTopLevel)
        assertTrue(host.opened.isEmpty())
        assertEquals(
            listOf(
                HomeScreenDestination,
                SuperUserScreenDestination,
                ModuleScreenDestination,
                SettingScreenDestination,
            ),
            navigator.tabEntries.map { it.destination },
        )
    }

    @Test
    fun detailNavigationLaunchesAnActivityWithoutMutatingTheTabState() {
        val navigator = DestinationsNavigator.create()
        val host = RecordingActivityHost()
        navigator.bindActivityHost(host, finishOnBack = false)

        navigator.navigate(BackupRestoreScreenDestination)

        assertEquals(listOf(BackupRestoreScreenDestination), host.opened)
        assertEquals(HomeScreenDestination, navigator.currentTopLevel)
    }

    @Test
    fun detailNavigationFormsAnActivityBackStack() {
        val first = AppProfileTemplateScreenDestination
        val second = TemplateEditorScreenDestination(TemplateViewModel.TemplateInfo())
        val navigator = DestinationsNavigator.create(first)
        val host = RecordingActivityHost()
        navigator.bindActivityHost(host, finishOnBack = true)

        navigator.navigate(second)

        assertEquals(listOf(second), host.opened)
        assertEquals(first, navigator.currentEntry.destination)
    }

    @Test
    fun detailBackFinishesTheActivityAndReturnsTheEditorResult() {
        val destination = TemplateEditorScreenDestination(TemplateViewModel.TemplateInfo())
        val navigator = DestinationsNavigator.create(destination)
        val host = RecordingActivityHost()
        navigator.bindActivityHost(host, finishOnBack = true)

        navigator.navigateBack(result = true)

        assertEquals(listOf(true), host.finishResults)
        assertEquals(destination, navigator.currentEntry.destination)
    }

    @Test
    fun editorResultsAreStoredForTheCurrentDetailEntry() {
        val navigator = DestinationsNavigator.create(AppProfileTemplateScreenDestination)
        val entryId = navigator.currentEntry.id

        navigator.recordEditorResult(true)

        assertEquals(true, navigator.editorResults[entryId])
        navigator.consumeEditorResult(entryId)
        assertNull(navigator.editorResults[entryId])
    }

    @Test
    fun selectedTabAndDetailRouteSurviveStateRestoration() {
        val tabNavigator = DestinationsNavigator.create()
        tabNavigator.navigate(ModuleScreenDestination)
        val savedTabs = save(tabNavigator)
        val restoredTabs = DestinationsNavigator.saver.restore(savedTabs)!!
        assertEquals(ModuleScreenDestination, restoredTabs.currentTopLevel)

        val destination = TemplateEditorScreenDestination(TemplateViewModel.TemplateInfo())
        val detailNavigator = DestinationsNavigator.create(destination)
        detailNavigator.bindActivityHost(RecordingActivityHost(), finishOnBack = true)
        val savedDetail = save(detailNavigator)
        val restoredDetail = DestinationsNavigator.saver.restore(savedDetail)!!
        assertEquals(destination, restoredDetail.currentEntry.destination)
    }

    @Test
    fun pagerPreviewFollowsTheCurrentPageUntilNavigationCatchesUp() {
        val dragging = PagerPreviewState(
            current = ModuleScreenDestination,
            settled = HomeScreenDestination,
            selected = HomeScreenDestination,
            isScrolling = true,
            isSyncing = false,
        )
        val preview = dragging.selection(null)
        assertEquals(ModuleScreenDestination, preview)
        assertEquals(
            ModuleScreenDestination,
            dragging.copy(settled = ModuleScreenDestination, isScrolling = false).selection(preview),
        )
        assertNull(
            dragging.copy(
                current = ModuleScreenDestination,
                settled = ModuleScreenDestination,
                selected = ModuleScreenDestination,
                isScrolling = false,
            ).selection(preview)
        )
    }

    @Test
    fun pagerPreviewClearsWhenTheSwipeCancelsOrNavigationIsSyncing() {
        val state = PagerPreviewState(
            current = HomeScreenDestination,
            settled = HomeScreenDestination,
            selected = HomeScreenDestination,
            isScrolling = false,
            isSyncing = false,
        )
        assertNull(state.selection(ModuleScreenDestination))
        assertNull(state.copy(isScrolling = true, isSyncing = true).selection(ModuleScreenDestination))
    }

    @Test
    fun swipeHapticsOnlyFollowPreviewSelectionChanges() {
        val state = PagerPreviewState(
            current = ModuleScreenDestination,
            settled = HomeScreenDestination,
            selected = HomeScreenDestination,
            isScrolling = true,
            isSyncing = false,
        )
        val preview = state.selection(null)

        assertTrue(state.shouldProvideHaptic(null, preview))
        assertEquals(false, state.shouldProvideHaptic(preview, state.selection(preview)))
        assertEquals(false, state.copy(isScrolling = false).shouldProvideHaptic(null, preview))
        assertEquals(false, state.copy(isSyncing = true).shouldProvideHaptic(null, preview))
    }

    private fun save(navigator: DestinationsNavigator) =
        with(DestinationsNavigator.saver) {
            SaverScope { true }.save(navigator)
        }!!

    private class RecordingActivityHost : DestinationActivityHost {
        val opened = mutableListOf<AppDestination>()
        val finishResults = mutableListOf<Boolean?>()

        override fun open(destination: AppDestination) {
            opened += destination
        }

        override fun finish(result: Boolean?) {
            finishResults += result
        }
    }
}
