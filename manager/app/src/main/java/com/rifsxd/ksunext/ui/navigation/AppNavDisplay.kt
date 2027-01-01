package com.rifsxd.ksunext.ui.navigation

import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.rifsxd.ksunext.ui.screen.*
import com.rifsxd.ksunext.ui.screen.sulog.SulogScreen
import com.rifsxd.ksunext.ui.viewmodel.ModuleViewModel
import com.rifsxd.ksunext.ui.viewmodel.SuperUserViewModel
import kotlinx.coroutines.flow.drop

private class TabPageLifecycleOwner : LifecycleOwner {
    override val lifecycle = LifecycleRegistry(this)
}

@Composable
private fun rememberTabPageLifecycleOwner(active: Boolean): LifecycleOwner {
    val parent = LocalLifecycleOwner.current
    val owner = remember(parent) { TabPageLifecycleOwner() }
    val isActive by rememberUpdatedState(active)

    fun updateLifecycle() {
        val parentState = parent.lifecycle.currentState
        owner.lifecycle.currentState = when {
            isActive -> parentState
            parentState == Lifecycle.State.DESTROYED -> Lifecycle.State.DESTROYED
            parentState == Lifecycle.State.INITIALIZED -> Lifecycle.State.INITIALIZED
            else -> Lifecycle.State.CREATED
        }
    }

    SideEffect { updateLifecycle() }
    DisposableEffect(parent, owner) {
        val observer = LifecycleEventObserver { _, _ -> updateLifecycle() }
        parent.lifecycle.addObserver(observer)
        updateLifecycle()
        onDispose {
            parent.lifecycle.removeObserver(observer)
            owner.lifecycle.currentState = Lifecycle.State.DESTROYED
        }
    }
    return owner
}

internal data class PagerPreviewState(
    val current: AppDestination?,
    val settled: AppDestination?,
    val selected: AppDestination,
    val isScrolling: Boolean,
    val isSyncing: Boolean,
) {
    fun selection(previous: AppDestination?): AppDestination? = when {
        isSyncing -> null
        isScrolling -> current
        settled == selected -> null
        else -> previous
    }

    fun shouldProvideHaptic(previous: AppDestination?, next: AppDestination?): Boolean =
        isScrolling && !isSyncing &&
            (previous ?: selected) != (next ?: selected)
}

@Composable
internal fun AppDestinationContent(
    entry: NavigationEntry,
    navigator: DestinationsNavigator,
    superUserViewModel: SuperUserViewModel,
    moduleViewModel: ModuleViewModel,
) {
    when (val destination = entry.destination) {
        HomeScreenDestination -> HomeScreen(navigator)
        SuperUserScreenDestination -> SuperUserScreen(navigator, superUserViewModel)
        ModuleScreenDestination -> ModuleScreen(navigator, moduleViewModel)
        SettingScreenDestination -> SettingScreen(navigator)
        InstallScreenDestination -> InstallScreen(navigator)
        ModuleRepoScreenDestination -> ModuleRepoScreen(navigator)
        MetaModuleScreenDestination -> MetaModuleScreen(navigator)
        AppProfileTemplateScreenDestination -> AppProfileTemplateScreen(
            navigator = navigator,
            editorResult = navigator.editorResults[entry.id],
            onEditorResultHandled = { navigator.consumeEditorResult(entry.id) },
        )
        BackupRestoreScreenDestination -> BackupRestoreScreen(navigator)
        DeveloperScreenDestination -> DeveloperScreen(navigator)
        CustomizationScreenDestination -> CustomizationScreen(navigator)
        ThemeScreenDestination -> ThemeScreen(navigator)
        SulogScreenDestination -> SulogScreen(navigator)
        is FlashScreenDestination -> FlashScreen(navigator, destination.flashIt)
        is ExternalZipScreenDestination -> ExternalZipScreen(navigator, destination.uris)
        is ExecuteModuleActionScreenDestination -> ExecuteModuleActionScreen(
            navigator, destination.moduleId,
        )
        is AppProfileScreenDestination -> AppProfileScreen(navigator, destination.appInfo)
        is TemplateEditorScreenDestination -> TemplateEditorScreen(
            navigator, destination.initialTemplate, destination.readOnly,
        )
    }
}

@Composable
fun AppNavDisplay(
    navigator: DestinationsNavigator,
    superUserViewModel: SuperUserViewModel,
    moduleViewModel: ModuleViewModel,
    visibleDestinations: List<BottomBarDestination>,
    onPagePreviewChanged: (AppDestination?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val onPreviewChanged by rememberUpdatedState(onPagePreviewChanged)
    val selectedPage = visibleDestinations.indexOfFirst { it.direction == navigator.currentTopLevel }
    val pagerState = rememberPagerState(initialPage = selectedPage.coerceAtLeast(0)) {
        visibleDestinations.size
    }
    val pagerAnimation = tween<Float>(durationMillis = 300)
    var syncingPager by remember { mutableStateOf(false) }
    val shortcutNavigationVersion = navigator.shortcutNavigationVersion
    var lastShortcutNavigationVersion by remember { mutableStateOf(shortcutNavigationVersion) }

    LaunchedEffect(selectedPage, pagerState, pagerAnimation, shortcutNavigationVersion) {
        val fromShortcut = shortcutNavigationVersion != lastShortcutNavigationVersion
        lastShortcutNavigationVersion = shortcutNavigationVersion
        if (selectedPage >= 0 && pagerState.settledPage != selectedPage) {
            syncingPager = true
            try {
                if (!fromShortcut) {
                    val layout = pagerState.layoutInfo
                    val pages = selectedPage - pagerState.currentPage - pagerState.currentPageOffsetFraction
                    pagerState.animateScrollBy(pages * (layout.pageSize + layout.pageSpacing), pagerAnimation)
                }
                pagerState.scrollToPage(selectedPage)
            } finally {
                syncingPager = false
            }
        }
    }

    LaunchedEffect(pagerState, visibleDestinations) {
        snapshotFlow { pagerState.settledPage }.drop(1).collect { page ->
            val destination = visibleDestinations[page].direction
            if (!syncingPager && destination != navigator.currentTopLevel) {
                navigator.navigate(destination)
            }
        }
    }

    LaunchedEffect(pagerState, visibleDestinations, navigator) {
        var preview: AppDestination? = null
        snapshotFlow {
            PagerPreviewState(
                current = visibleDestinations.getOrNull(pagerState.currentPage)?.direction,
                settled = visibleDestinations.getOrNull(pagerState.settledPage)?.direction,
                selected = navigator.currentTopLevel,
                isScrolling = pagerState.isScrollInProgress,
                isSyncing = syncingPager,
            )
        }.collect { state ->
            val nextPreview = state.selection(preview)
            if (state.shouldProvideHaptic(preview, nextPreview)) {
                haptic.performHapticFeedback(HapticFeedbackType.GestureEnd)
            }
            preview = nextPreview
            onPreviewChanged(preview)
        }
    }

    if (selectedPage < 0) {
        val tab = navigator.currentTab
        val lifecycleOwner = rememberTabPageLifecycleOwner(active = true)
        CompositionLocalProvider(
            LocalLifecycleOwner provides lifecycleOwner,
            LocalNavigationTabActive provides true,
        ) {
            Box(modifier.fillMaxSize()) {
                AppDestinationContent(
                    entry = navigator.tabEntries[tab],
                    navigator = navigator,
                    superUserViewModel = superUserViewModel,
                    moduleViewModel = moduleViewModel,
                )
            }
        }
    } else {
        HorizontalPager(
            state = pagerState,
            modifier = modifier,
            userScrollEnabled = true,
            key = { visibleDestinations[it].name },
            beyondViewportPageCount = visibleDestinations.size - 1,
        ) { page ->
            val tab = navigator.topLevelIndex(visibleDestinations[page].direction)
            check(tab >= 0) { "Pager destination is not a top-level screen" }
            val active = tab == navigator.currentTab
            val lifecycleOwner = rememberTabPageLifecycleOwner(active)
            CompositionLocalProvider(
                LocalLifecycleOwner provides lifecycleOwner,
                LocalNavigationTabActive provides active,
            ) {
                AppDestinationContent(
                    entry = navigator.tabEntries[tab],
                    navigator = navigator,
                    superUserViewModel = superUserViewModel,
                    moduleViewModel = moduleViewModel,
                    )
            }
        }
    }
}
