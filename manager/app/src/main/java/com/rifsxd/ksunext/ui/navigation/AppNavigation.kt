package com.rifsxd.ksunext.ui.navigation

import android.net.Uri
import android.os.Parcelable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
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
@Parcelize data class ExternalZipScreenDestination(val uris: List<Uri>) : AppDestination
@Parcelize data class ExecuteModuleActionScreenDestination(val moduleId: String) : AppDestination
@Parcelize data class AppProfileScreenDestination(val appInfo: SuperUserViewModel.AppInfo) : AppDestination
@Parcelize data class TemplateEditorScreenDestination(
    val initialTemplate: TemplateViewModel.TemplateInfo,
    val readOnly: Boolean = true,
) : AppDestination

@Parcelize
data class NavigationEntry(
    val destination: AppDestination,
    val id: String = UUID.randomUUID().toString(),
) : Parcelable

@Parcelize
internal data class NavigationSnapshot(
    val currentTab: Int,
    val tabEntries: List<NavigationEntry>,
    val activityEntry: NavigationEntry?,
    val editorResults: Map<String, Boolean>,
) : Parcelable

private class NavigationState(snapshot: NavigationSnapshot) {
    val tabEntries = TOP_LEVEL_DESTINATIONS.mapIndexed { index, destination ->
        snapshot.tabEntries.getOrNull(index)
            ?.takeIf { it.destination == destination }
            ?: NavigationEntry(destination)
    }
    var currentTab by mutableIntStateOf(snapshot.currentTab.coerceIn(tabEntries.indices))
    var shortcutNavigationVersion by mutableIntStateOf(0)
    var activityEntry by mutableStateOf(snapshot.activityEntry)
    val editorResults = mutableStateMapOf<String, Boolean>().apply {
        putAll(snapshot.editorResults)
    }
    var activityHost: DestinationActivityHost? = null
    var finishActivityOnBack = false
}

private val TOP_LEVEL_DESTINATIONS = listOf(
    HomeScreenDestination,
    SuperUserScreenDestination,
    ModuleScreenDestination,
    SettingScreenDestination,
)

class DestinationsNavigator private constructor(
    private val state: NavigationState,
) {
    internal val tabEntries get() = state.tabEntries
    internal val currentTab get() = state.currentTab
    internal val shortcutNavigationVersion get() = state.shortcutNavigationVersion
    internal val editorResults get() = state.editorResults
    internal val currentEntry get() = state.activityEntry ?: tabEntries[currentTab]
    internal val currentTopLevel get() = tabEntries[currentTab].destination

    val currentDestination: AppDestination get() = currentTopLevel

    internal fun topLevelIndex(destination: AppDestination): Int =
        TOP_LEVEL_DESTINATIONS.indexOf(destination)

    fun navigate(destination: AppDestination) {
        val tab = topLevelIndex(destination)
        if (tab >= 0 && !state.finishActivityOnBack) {
            state.currentTab = tab
            return
        }
        val activityHost = state.activityHost
        if (activityHost != null) {
            activityHost.open(destination)
        }
    }

    internal fun navigateFromShortcut(destination: AppDestination) {
        require(topLevelIndex(destination) >= 0) { "Shortcut destination must be a top-level screen" }
        state.shortcutNavigationVersion++
        navigate(destination)
    }

    fun popBackStack(): Boolean {
        if (state.finishActivityOnBack) {
            state.activityHost?.finish() ?: return false
            return true
        }
        return false
    }

    fun navigateBack(result: Boolean) {
        if (state.finishActivityOnBack) {
            state.activityHost?.finish(result)
        }
    }

    internal fun consumeEditorResult(id: String) {
        editorResults.remove(id)
    }

    internal fun recordEditorResult(result: Boolean) {
        editorResults[currentEntry.id] = result
    }

    internal fun bindActivityHost(host: DestinationActivityHost?, finishOnBack: Boolean) {
        state.activityHost = host
        state.finishActivityOnBack = finishOnBack
        if (!finishOnBack) state.activityEntry = null
    }

    private fun snapshot(): NavigationSnapshot {
        return NavigationSnapshot(
            currentTab = currentTab,
            tabEntries = tabEntries,
            activityEntry = state.activityEntry.takeIf { state.finishActivityOnBack },
            editorResults = editorResults.toMap(),
        )
    }

    companion object {
        private fun initialSnapshot(initialDestination: AppDestination): NavigationSnapshot {
            val destinationTab = TOP_LEVEL_DESTINATIONS.indexOf(initialDestination)
            val initialTab = destinationTab.takeIf { it >= 0 } ?: 0
            return NavigationSnapshot(
                currentTab = initialTab,
                tabEntries = TOP_LEVEL_DESTINATIONS.map { NavigationEntry(it) },
                activityEntry = if (destinationTab < 0) {
                    NavigationEntry(initialDestination)
                } else {
                    null
                },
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

internal interface DestinationActivityHost {
    fun open(destination: AppDestination)
    fun finish(result: Boolean? = null)
}

val EmptyDestinationsNavigator = DestinationsNavigator.create()

@Composable
internal fun rememberAppNavigator(
    initialDestination: AppDestination = HomeScreenDestination,
    activityHost: DestinationActivityHost? = null,
    finishActivityOnBack: Boolean = false,
): DestinationsNavigator {
    val navigator = rememberSaveable(
        saver = DestinationsNavigator.saver,
    ) {
        DestinationsNavigator.create(initialDestination)
    }
    SideEffect { navigator.bindActivityHost(activityHost, finishActivityOnBack) }
    return navigator
}
