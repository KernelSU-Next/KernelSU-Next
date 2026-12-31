package com.rifsxd.ksunext.ui.navigation

import android.os.Parcelable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.toMutableStateList
import com.rifsxd.ksunext.ui.screen.FlashIt
import com.rifsxd.ksunext.ui.viewmodel.SuperUserViewModel
import com.rifsxd.ksunext.ui.viewmodel.TemplateViewModel
import java.util.UUID
import kotlinx.parcelize.Parcelize

sealed interface AppDestination : Parcelable

val LocalNavigationTabActive = staticCompositionLocalOf { true }

@Parcelize data object HomeScreenDestination : AppDestination
@Parcelize data object SuperUserScreenDestination : AppDestination
@Parcelize data object ModuleScreenDestination : AppDestination
@Parcelize data object SettingScreenDestination : AppDestination
@Parcelize data object InstallScreenDestination : AppDestination
@Parcelize data object ModuleRepoScreenDestination : AppDestination
@Parcelize data object MetaModuleScreenDestination : AppDestination
@Parcelize data object AppProfileTemplateScreenDestination : AppDestination {
    operator fun invoke() = this
}
@Parcelize data object BackupRestoreScreenDestination : AppDestination
@Parcelize data object DeveloperScreenDestination : AppDestination
@Parcelize data object CustomizationScreenDestination : AppDestination
@Parcelize data object ThemeScreenDestination : AppDestination
@Parcelize data object SulogScreenDestination : AppDestination
@Parcelize data class FlashScreenDestination(val flashIt: FlashIt) : AppDestination
@Parcelize data class ExecuteModuleActionScreenDestination(val moduleId: String) : AppDestination
@Parcelize data class AppProfileScreenDestination(val appInfo: SuperUserViewModel.AppInfo) : AppDestination
@Parcelize data class TemplateEditorScreenDestination(
    val initialTemplate: TemplateViewModel.TemplateInfo,
    val readOnly: Boolean = true,
) : AppDestination

internal fun AppDestination.isCriticalOperation(): Boolean =
    this is FlashScreenDestination || this is ExecuteModuleActionScreenDestination

internal fun shouldDisplayDestination(destination: AppDestination, isActive: Boolean): Boolean =
    isActive || !destination.isCriticalOperation()

@Parcelize
data class NavigationEntry(
    val destination: AppDestination,
    val id: String = UUID.randomUUID().toString(),
) : Parcelable

@Parcelize
internal data class NavigationSnapshot(
    val currentTab: Int,
    val stacks: List<List<NavigationEntry>>,
    // Kept in the parcel format to restore snapshots saved before detail-screen paging.
    val rootOnly: List<Boolean>,
    val editorResults: Map<String, Boolean>,
) : Parcelable

private class NavigationState(snapshot: NavigationSnapshot) {
    val stacks = snapshot.stacks.map { it.toMutableStateList() }
    var currentTab by mutableIntStateOf(snapshot.currentTab)
    var shortcutNavigationVersion by mutableIntStateOf(0)
    val editorResults = mutableStateMapOf<String, Boolean>().apply {
        putAll(snapshot.editorResults)
    }
}

class DestinationsNavigator private constructor(
    private val state: NavigationState,
    private val scopedTab: Int? = null,
) {
    internal val stacks get() = state.stacks
    internal val currentTab get() = state.currentTab
    internal val shortcutNavigationVersion get() = state.shortcutNavigationVersion
    internal val editorResults get() = state.editorResults
    private val actionTab get() = scopedTab ?: currentTab

    val currentDestination: AppDestination get() = stacks[currentTab].last().destination
    val currentTopLevel: AppDestination get() = topLevelDestinations[currentTab]
    val isSwipeEnabled: Boolean
        get() = !currentDestination.isCriticalOperation()

    internal fun topLevelIndex(destination: AppDestination): Int =
        topLevelDestinations.indexOf(destination)

    internal fun forTab(tab: Int): DestinationsNavigator {
        require(tab in stacks.indices) { "Invalid navigation tab" }
        return DestinationsNavigator(state, tab)
    }

    fun navigate(destination: AppDestination) {
        val tab = topLevelIndex(destination)
        if (tab >= 0) {
            state.currentTab = tab
        } else {
            stacks[actionTab].add(NavigationEntry(destination))
        }
    }

    internal fun navigateFromShortcut(destination: AppDestination) {
        require(topLevelIndex(destination) >= 0) { "Shortcut destination must be a top-level screen" }
        state.shortcutNavigationVersion++
        navigate(destination)
    }

    fun popBackStack(): Boolean {
        val tab = actionTab
        val stack = stacks[tab]
        return when {
            stack.size > 1 -> {
                val entry = stack.removeAt(stack.lastIndex)
                editorResults.remove(entry.id)
                true
            }
            tab == currentTab && currentTab != 0 -> {
                state.currentTab = 0
                true
            }
            else -> false
        }
    }

    fun navigateBack(result: Boolean) {
        val stack = stacks[actionTab]
        if (stack.size > 1 && stack[stack.lastIndex - 1].destination == AppProfileTemplateScreenDestination) {
            editorResults[stack[stack.lastIndex - 1].id] = result
        }
        popBackStack()
    }

    internal fun consumeEditorResult(id: String) {
        editorResults.remove(id)
    }

    private fun snapshot() = NavigationSnapshot(
        currentTab = currentTab,
        stacks = stacks.map { it.toList() },
        rootOnly = List(stacks.size) { false },
        editorResults = editorResults.toMap(),
    )

    companion object {
        private val topLevelDestinations = listOf(
            HomeScreenDestination,
            SuperUserScreenDestination,
            ModuleScreenDestination,
            SettingScreenDestination,
        )
        private fun initialSnapshot(initialDestination: AppDestination): NavigationSnapshot {
            val initialTab = topLevelDestinations.indexOf(initialDestination)
            require(initialTab >= 0) { "Initial destination must be a top-level screen" }
            return NavigationSnapshot(
                currentTab = initialTab,
                stacks = topLevelDestinations.map { listOf(NavigationEntry(it)) },
                rootOnly = List(topLevelDestinations.size) { false },
                editorResults = emptyMap(),
            )
        }
        internal val saver = Saver<DestinationsNavigator, NavigationSnapshot>(
            save = { it.snapshot() },
            restore = { DestinationsNavigator(NavigationState(it)) },
        )
        internal fun create(initialDestination: AppDestination = HomeScreenDestination) =
            DestinationsNavigator(NavigationState(initialSnapshot(initialDestination)))
    }
}

val EmptyDestinationsNavigator = DestinationsNavigator.create()

@Composable
fun rememberAppNavigator(initialDestination: AppDestination = HomeScreenDestination): DestinationsNavigator =
    rememberSaveable(saver = DestinationsNavigator.saver) { DestinationsNavigator.create(initialDestination) }
