package com.rifsxd.ksunext.ui.navigation

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.rememberLifecycleOwner
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.scene.Scene
import androidx.navigation3.ui.NavDisplay
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import com.rifsxd.ksunext.ui.screen.*
import com.rifsxd.ksunext.ui.screen.sulog.SulogScreen
import com.rifsxd.ksunext.ui.viewmodel.ModuleViewModel
import com.rifsxd.ksunext.ui.viewmodel.SuperUserViewModel
import kotlinx.coroutines.flow.drop

private const val DESTINATION_METADATA = "app.destination"

internal data class PagerPreviewState(
    val current: AppDestination?,
    val settled: AppDestination?,
    val selected: AppDestination,
    val isScrolling: Boolean,
    val isSyncing: Boolean,
    val isSwipeEnabled: Boolean,
) {
    fun selection(previous: AppDestination?): AppDestination? = when {
        isSyncing || !isSwipeEnabled -> null
        isScrolling -> current
        settled == selected -> null
        else -> previous
    }

    fun shouldProvideHaptic(previous: AppDestination?, next: AppDestination?): Boolean =
        isScrolling && !isSyncing && isSwipeEnabled &&
            (previous ?: selected) != (next ?: selected)
}

@Composable
private fun PageNavigationEventScope(active: Boolean, content: @Composable () -> Unit) {
    val parent = checkNotNull(LocalNavigationEventDispatcherOwner.current)
    val owner = remember(parent) { PageNavigationEventDispatcher(parent.navigationEventDispatcher, active) }
    SideEffect { owner.setActive(active) }
    DisposableEffect(owner) { onDispose { owner.dispose() } }
    CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides owner, content = content)
}

internal class PageNavigationEventDispatcher(parent: NavigationEventDispatcher, active: Boolean) :
    NavigationEventDispatcherOwner {
    override val navigationEventDispatcher = NavigationEventDispatcher(parent).apply { isEnabled = active }

    fun setActive(active: Boolean) {
        navigationEventDispatcher.isEnabled = active
    }

    fun dispose() = navigationEventDispatcher.dispose()
}

private fun navigationTransition(
    initial: Scene<NavigationEntry>,
    target: Scene<NavigationEntry>,
    layoutDirection: LayoutDirection,
    spatialSpec: FiniteAnimationSpec<Float>,
    effectsSpec: FiniteAnimationSpec<Float>,
): ContentTransform {
    val initialDestination = initial.entries.last().metadata[DESTINATION_METADATA]
    val targetDestination = target.entries.last().metadata[DESTINATION_METADATA]
    val initialIndex = BottomBarDestination.entries.indexOfFirst { it.direction == initialDestination }
    val targetIndex = BottomBarDestination.entries.indexOfFirst { it.direction == targetDestination }
    if (initialIndex < 0 || targetIndex < 0) {
        return (
            fadeIn(animationSpec = effectsSpec) +
                scaleIn(initialScale = 0.94f, animationSpec = spatialSpec)
            ) togetherWith (
            fadeOut(animationSpec = effectsSpec) +
                scaleOut(targetScale = 0.98f, animationSpec = spatialSpec)
            )
    }

    val direction = if (layoutDirection == LayoutDirection.Rtl) -1 else 1
    val sign = when {
        targetIndex > initialIndex -> 1
        else -> -1
    } * direction
    return slideInHorizontally(initialOffsetX = { it * sign }, animationSpec = tween(300)) togetherWith
        slideOutHorizontally(targetOffsetX = { -it * sign }, animationSpec = tween(300))
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AppNavDisplay(
    navigator: DestinationsNavigator,
    superUserViewModel: SuperUserViewModel,
    moduleViewModel: ModuleViewModel,
    visibleDestinations: List<BottomBarDestination>,
    onPagePreviewChanged: (AppDestination?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val layoutDirection = LocalLayoutDirection.current
    val haptic = LocalHapticFeedback.current
    val detailSpatialSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    val detailEffectsSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val onPreviewChanged by rememberUpdatedState(onPagePreviewChanged)
    val scopedNavigators = remember(navigator) {
        navigator.stacks.indices.map(navigator::forTab)
    }
    val entryProviders: List<(NavigationEntry) -> NavEntry<NavigationEntry>> = remember(
        navigator, superUserViewModel, moduleViewModel
    ) {
        scopedNavigators.map { scopedNavigator ->
            { entry ->
                NavEntry(
                    entry,
                    contentKey = entry.id,
                    metadata = mapOf(DESTINATION_METADATA to entry.destination),
                ) {
                    when (val destination = entry.destination) {
                        HomeScreenDestination -> HomeScreen(scopedNavigator)
                        SuperUserScreenDestination -> SuperUserScreen(scopedNavigator, superUserViewModel)
                        ModuleScreenDestination -> ModuleScreen(scopedNavigator, moduleViewModel)
                        SettingScreenDestination -> SettingScreen(scopedNavigator)
                        InstallScreenDestination -> InstallScreen(scopedNavigator)
                        ModuleRepoScreenDestination -> ModuleRepoScreen(scopedNavigator)
                        MetaModuleScreenDestination -> MetaModuleScreen(scopedNavigator)
                        AppProfileTemplateScreenDestination -> AppProfileTemplateScreen(
                            navigator = scopedNavigator,
                            editorResult = navigator.editorResults[entry.id],
                            onEditorResultHandled = { navigator.consumeEditorResult(entry.id) },
                        )
                        BackupRestoreScreenDestination -> BackupRestoreScreen(scopedNavigator)
                        DeveloperScreenDestination -> DeveloperScreen(scopedNavigator)
                        CustomizationScreenDestination -> CustomizationScreen(scopedNavigator)
                        ThemeScreenDestination -> ThemeScreen(scopedNavigator)
                        SulogScreenDestination -> SulogScreen(scopedNavigator)
                        is FlashScreenDestination -> FlashScreen(
                            scopedNavigator, destination.flashIt,
                        )
                        is ExecuteModuleActionScreenDestination -> ExecuteModuleActionScreen(
                            scopedNavigator, destination.moduleId,
                        )
                        is AppProfileScreenDestination -> AppProfileScreen(scopedNavigator, destination.appInfo)
                        is TemplateEditorScreenDestination -> TemplateEditorScreen(
                            scopedNavigator, destination.initialTemplate, destination.readOnly
                        )
                    }
                }
            }
        }
    }

    val rememberTabEntries: @Composable (Int) -> List<NavEntry<NavigationEntry>> = { index ->
        val decorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator<NavigationEntry>(),
            rememberViewModelStoreNavEntryDecorator<NavigationEntry>(),
        )
        rememberDecoratedNavEntries(
            backStack = navigator.stacks[index],
            entryDecorators = decorators,
            entryProvider = entryProviders[index],
        )
    }
    val selectedPage = visibleDestinations.indexOfFirst { it.direction == navigator.currentTopLevel }
    val pagerState = rememberPagerState(initialPage = selectedPage.coerceAtLeast(0)) {
        visibleDestinations.size
    }
    val pagerAnimation = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    var syncingPager by remember { mutableStateOf(false) }
    val shortcutNavigationVersion = navigator.shortcutNavigationVersion
    var lastShortcutNavigationVersion by remember { mutableStateOf(shortcutNavigationVersion) }

    LaunchedEffect(selectedPage, pagerState, pagerAnimation, shortcutNavigationVersion) {
        val fromShortcut = shortcutNavigationVersion != lastShortcutNavigationVersion
        lastShortcutNavigationVersion = shortcutNavigationVersion
        if (selectedPage >= 0 && pagerState.settledPage != selectedPage) {
            syncingPager = true
            try {
                if (navigator.isSwipeEnabled && !fromShortcut) {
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
            if (!syncingPager && navigator.isSwipeEnabled && destination != navigator.currentTopLevel) {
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
                isSwipeEnabled = navigator.isSwipeEnabled,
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
        NavDisplay(
            entries = rememberTabEntries(0) + rememberTabEntries(navigator.currentTab),
            onBack = { navigator.popBackStack() },
            modifier = modifier,
            transitionSpec = {
                navigationTransition(
                    initialState, targetState, layoutDirection, detailSpatialSpec, detailEffectsSpec
                )
            },
            popTransitionSpec = {
                navigationTransition(
                    initialState, targetState, layoutDirection, detailSpatialSpec, detailEffectsSpec
                )
            },
            predictivePopTransitionSpec = {
                navigationTransition(
                    initialState, targetState, layoutDirection, detailSpatialSpec, detailEffectsSpec
                )
            },
        )
    } else {
        HorizontalPager(
            state = pagerState,
            modifier = modifier,
            userScrollEnabled = navigator.isSwipeEnabled,
            key = { visibleDestinations[it].name },
            beyondViewportPageCount = visibleDestinations.size - 1,
        ) { page ->
            val tab = navigator.topLevelIndex(visibleDestinations[page].direction)
            check(tab >= 0) { "Pager destination is not a top-level screen" }
            val active = tab == navigator.currentTab
            val destination = navigator.stacks[tab].last().destination
            val tabEntries = rememberTabEntries(tab)
            val entries = if (shouldDisplayDestination(destination, active)) {
                tabEntries
            } else {
                tabEntries.dropLast(1)
            }
            val lifecycleOwner = rememberLifecycleOwner(
                maxLifecycle = if (active) Lifecycle.State.RESUMED else Lifecycle.State.CREATED
            )
            PageNavigationEventScope(active) {
                CompositionLocalProvider(
                    LocalLifecycleOwner provides lifecycleOwner,
                    LocalNavigationTabActive provides active,
                ) {
                    NavDisplay(
                        entries = entries,
                        onBack = { scopedNavigators[tab].popBackStack() },
                        modifier = Modifier.fillMaxSize(),
                        transitionSpec = {
                            navigationTransition(
                                initialState, targetState, layoutDirection, detailSpatialSpec, detailEffectsSpec
                            )
                        },
                        popTransitionSpec = {
                            navigationTransition(
                                initialState, targetState, layoutDirection, detailSpatialSpec, detailEffectsSpec
                            )
                        },
                        predictivePopTransitionSpec = {
                            navigationTransition(
                                initialState, targetState, layoutDirection, detailSpatialSpec, detailEffectsSpec
                            )
                        },
                    )
                }
            }
        }
    }
}
