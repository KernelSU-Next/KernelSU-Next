package com.rifsxd.ksunext.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.ViewModelProvider
import kotlin.math.abs
import kotlinx.coroutines.launch
import com.rifsxd.ksunext.ui.navigation.*
import com.rifsxd.ksunext.Natives
import com.rifsxd.ksunext.R
import com.rifsxd.ksunext.ksuApp
import com.rifsxd.ksunext.ui.component.DuplicateManager
import com.rifsxd.ksunext.ui.screen.BottomBarDestination
import com.rifsxd.ksunext.ui.screen.FlashIt
import com.rifsxd.ksunext.ui.theme.KernelSUTheme
import com.rifsxd.ksunext.ui.theme.appFadeSpec
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import com.rifsxd.ksunext.ui.util.*
import com.rifsxd.ksunext.ui.viewmodel.ModuleViewModel
import com.rifsxd.ksunext.ui.viewmodel.SuperUserViewModel

data class ScrollState(
    val isScrollingDown: MutableState<Boolean>,
    val scrollOffset: MutableState<Float>,
    val previousScrollOffset: MutableState<Float>,
)

val LocalScrollState = compositionLocalOf<ScrollState?> { null }
val LocalNavBarEnabled = compositionLocalOf<MutableState<Boolean>?> { null }
val LocalAmoledModeEnabled = compositionLocalOf<MutableState<Boolean>?> { null }

@Composable
fun rememberScrollConnection(
    isScrollingDown: MutableState<Boolean>,
    scrollOffset: MutableState<Float>,
    previousScrollOffset: MutableState<Float>,
    threshold: Float = 50f
): NestedScrollConnection {
    return remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val delta = available.y
                
                // Update scroll offset
                val newOffset = scrollOffset.value + delta
                scrollOffset.value = newOffset
                
                // Calculate the scroll delta from previous offset
                val scrollDelta = previousScrollOffset.value - newOffset
                
                // Only update direction if scroll delta exceeds threshold
                if (abs(scrollDelta) > threshold) {
                    isScrollingDown.value = scrollDelta > 0
                    previousScrollOffset.value = newOffset
                }
                
                return Offset.Zero
            }
            
            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                // Reset offset tracking after fling
                previousScrollOffset.value = scrollOffset.value
                return super.onPostFling(consumed, available)
            }
        }
    }
}

fun Modifier.trackScroll(
    isScrollingDown: MutableState<Boolean>,
    scrollOffset: MutableState<Float>,
    previousScrollOffset: MutableState<Float>,
    threshold: Float = 50f
): Modifier {
    val scrollConnection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            val delta = available.y
            
            // Update scroll offset
            val newOffset = scrollOffset.value + delta
            scrollOffset.value = newOffset
            
            // Calculate the scroll delta from previous offset
            val scrollDelta = previousScrollOffset.value - newOffset
            
            // Only update direction if scroll delta exceeds threshold
            if (abs(scrollDelta) > threshold) {
                isScrollingDown.value = scrollDelta > 0
                previousScrollOffset.value = newOffset
            }
            
            return Offset.Zero
        }
        
        override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
            // Reset offset tracking after fling
            previousScrollOffset.value = scrollOffset.value
            return super.onPostFling(consumed, available)
        }
    }
    
    return this.nestedScroll(scrollConnection)
}

class MainActivity : FragmentActivity() {

    private val appLockState = mutableStateOf(false)

    private var pendingIntent: Intent? = null
    var zipUri by mutableStateOf<ArrayList<Uri>?>(null)
    enum class NavigateLocation { SUPERUSER, MODULES, SETTINGS }
    var navigateLoc by mutableStateOf<NavigateLocation?>(null)
    var moduleActionId by mutableStateOf<String?>(null)
    var amoledModeState = mutableStateOf(false)
    var navBarEnabled = mutableStateOf(true)
    private val handler = Handler(Looper.getMainLooper())

    val moduleViewModel: ModuleViewModel by lazy {
        ViewModelProvider(ksuApp)[ModuleViewModel::class.java]
    }
    val superUserViewModel: SuperUserViewModel by lazy {
        ViewModelProvider(ksuApp)[SuperUserViewModel::class.java]
    }

    override fun attachBaseContext(newBase: Context?) {
        super.attachBaseContext(newBase?.let { LocaleHelper.applyLanguage(it) })
    }

    override fun onCreate(savedInstanceState: Bundle?) {

        installSplashScreen()
        super.onCreate(savedInstanceState)

        if (!moduleViewModel.hasLoaded && !moduleViewModel.isRefreshing) {
            moduleViewModel.fetchModuleList()
        }
        lifecycleScope.launch {
            if (superUserViewModel.appList.isEmpty() && !superUserViewModel.isRefreshing) {
                superUserViewModel.fetchAppList()
            }
        }

        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }

        syncUiPreferences()

        val isManager = Natives.isManager
        if (isManager) install()

        if ((intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) {
            intent.extras?.clear()
            intent = null
        }

        val prefsInit = getSharedPreferences("settings", MODE_PRIVATE)
        val requireBiometric = prefsInit.getBoolean("enable_biometric_lock", false)

        if (savedInstanceState != null) {
            appLockState.value = savedInstanceState.getBoolean("appLockState", requireBiometric)
        } else {
            appLockState.value = requireBiometric
        }

        if(intent != null)
            handleIntent(intent)

        val initialDestination = if (savedInstanceState == null && zipUri.isNullOrEmpty() && moduleActionId == null) {
            navigateLoc?.destination()?.also { navigateLoc = null }
        } else {
            null
        }

        setContent {
            Box(modifier = Modifier.fillMaxSize()) {
                KernelSUTheme(amoledMode = amoledModeState.value) {
                    val activityNavigator = remember(this@MainActivity) {
                        object : DestinationActivityHost {
                            override fun open(destination: AppDestination) {
                                startActivity(
                                    Intent(this@MainActivity, DestinationActivity::class.java)
                                        .putExtra(EXTRA_APP_DESTINATION, destination)
                                )
                            }

                            override fun finish(result: Boolean?) {
                                if (result != null) {
                                    setResult(RESULT_OK, Intent().putExtra(EXTRA_EDITOR_RESULT, result))
                                }
                                this@MainActivity.finish()
                            }
                        }
                    }
                    val navigator = rememberAppNavigator(
                        initialDestination = initialDestination ?: HomeScreenDestination,
                        activityHost = activityNavigator,
                    )
                    val bottomBarRoutes = remember {
                        BottomBarDestination.entries.map { it.direction }.toSet()
                    }

                    val fullFeatured = Natives.isFullFeatured()

                    if (!appLockState.value) DuplicateManager()

                    val currentRoute = navigator.currentDestination

                    val homeDestination = BottomBarDestination.entries.firstOrNull()
                    val startRoute = homeDestination?.direction

                    if (homeDestination != null && startRoute != null) {
                        BackHandler(enabled = currentRoute != startRoute && currentRoute in bottomBarRoutes) {
                            navigator.navigate(homeDestination.direction)
                        }
                    }

                    // Scroll state for bottom bar visibility
                    val isScrollingDown = remember { mutableStateOf(false) }
                    val scrollOffset = remember { mutableStateOf(0f) }
                    val previousScrollOffset = remember { mutableStateOf(0f) }

                    // Remember the last valid navbar selection (persists across navbar hide/show)
                    val lastValidNavbarSelection = remember { mutableStateOf(0) }
                    var pagerPreview by remember { mutableStateOf<AppDestination?>(null) }

                    LaunchedEffect(zipUri, navigateLoc, moduleActionId) {
                        if (moduleActionId != null) {
                            navigator.navigate(ExecuteModuleActionScreenDestination(moduleActionId!!))
                            moduleActionId = null
                        }

                        if (!zipUri.isNullOrEmpty()) {
                            val uris = zipUri!!
                            val flashIt = when {
                                // auto-detect: single AnyKernel3 zip flashes as kernel, anything else as module(s)
                                uris.size == 1 && ZipUtils.isAnyKernel3Zip(applicationContext, uris.first()) ->
                                    FlashIt.FlashAnyKernel(uris.first())
                                else -> FlashIt.FlashModules(uris)
                            }

                            navigator.navigate(
                                FlashScreenDestination(flashIt = flashIt)
                            )
                            zipUri = null
                        }

                        if (zipUri.isNullOrEmpty() && navigateLoc != null) {
                            navigateLoc?.let { navigator.navigateFromShortcut(it.destination()) }
                            navigateLoc = null
                        }
                    }

                    val showBottomBar = when (navigator.currentDestination) {
                        is FlashScreenDestination -> false
                        is ExecuteModuleActionScreenDestination -> false
                        else -> !isScrollingDown.value && navBarEnabled.value
                    }

                    val allModules = moduleViewModel.allModules
                    val moduleUpdateCount by produceState(0, allModules, navBarEnabled.value) {
                        value = if (navBarEnabled.value) moduleViewModel.countUpdates(allModules) else 0
                    }

                    Scaffold(
                        contentWindowInsets = WindowInsets(0, 0, 0, 0)
                    ) { innerPadding ->
                        Box(modifier = Modifier.fillMaxSize().fadeInOnLocaleChange()) {
                            CompositionLocalProvider(
                                LocalScrollState provides ScrollState(
                                    isScrollingDown = isScrollingDown,
                                    scrollOffset = scrollOffset,
                                    previousScrollOffset = previousScrollOffset,
                                ),
                                LocalNavBarEnabled provides navBarEnabled,
                                LocalAmoledModeEnabled provides amoledModeState
                            ) {
                                val visibleDestinations = remember(fullFeatured) {
                                    BottomBarDestination.entries.filter { fullFeatured || !it.rootRequired }
                                }

                                val hostModifier = Modifier
                                    .padding(innerPadding)
                                    .fillMaxSize()

                                AppNavDisplay(
                                    navigator = navigator,
                                    superUserViewModel = superUserViewModel,
                                    moduleViewModel = moduleViewModel,
                                    visibleDestinations = visibleDestinations,
                                    onPagePreviewChanged = { pagerPreview = it },
                                    modifier = hostModifier,
                                )
                            }

                            // Floating Bottom Bar as overlay
                            AnimatedVisibility(
                                visible = showBottomBar,
                                modifier = Modifier.align(Alignment.BottomCenter),
                                enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                                exit = slideOutVertically(targetOffsetY = { it }) + fadeOut()
                            ) {
                                BottomBar(navigator, lastValidNavbarSelection, pagerPreview, moduleUpdateCount)
                            }
                        }
                    }
                }

                AppLockOverlay(amoledModeState.value)

            }
        }
    } // onCreate

    // Saved so it also covers the activity restart needed below Android 13
    @Composable
    private fun Modifier.fadeInOnLocaleChange(): Modifier {
        val locales = LocalConfiguration.current.locales.toLanguageTags()
        var shownLocales by rememberSaveable { mutableStateOf(locales) }
        val alpha = remember(locales) { Animatable(if (locales == shownLocales) 1f else 0f) }
        LaunchedEffect(alpha) {
            shownLocales = locales
            alpha.animateTo(1f, appFadeSpec())
        }
        return graphicsLayer { this.alpha = alpha.value }
    }

    @Composable
    private fun AppLockOverlay(amoledMode: Boolean) {
        if (appLockState.value) {
            KernelSUTheme(amoledMode = amoledMode) {
                androidx.compose.material3.Surface(modifier = Modifier.fillMaxSize()) {
                    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
                    var isPromptShowing by remember { mutableStateOf(false) }
                    DisposableEffect(lifecycleOwner) {
                        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                                val prefs = getSharedPreferences("settings", MODE_PRIVATE)
                                val timeout = prefs.getLong("app_lock_timeout", 60000L)
                                if (!com.rifsxd.ksunext.ui.util.AppLockManager.shouldPrompt(timeout)) {
                                    appLockState.value = false
                                    pendingIntent?.let {
                                        handleIntent(it)
                                        pendingIntent = null
                                    }
                                    return@LifecycleEventObserver
                                }

                                if (!isPromptShowing) {
                                    isPromptShowing = true
                                    com.rifsxd.ksunext.ui.util.BiometricAuthenticator(this@MainActivity)
                                        .authenticate(
                                            title = getString(com.rifsxd.ksunext.R.string.biometric_prompt_subtitle),
                                            subtitle = null,
                                            onSuccess = {
                                                isPromptShowing = false
                                                appLockState.value = false
                                                com.rifsxd.ksunext.ui.util.AppLockManager.unlock()
                                                pendingIntent?.let {
                                                    handleIntent(it)
                                                    pendingIntent = null
                                                }
                                            },
                                            onError = {
                                                isPromptShowing = false
                                                Toast.makeText(this@MainActivity, getString(R.string.auth_failed, it), Toast.LENGTH_SHORT).show()
                                                finish()
                                            }
                                        )
                                }
                            }
                        }
                        lifecycleOwner.lifecycle.addObserver(observer)
                        onDispose {
                            lifecycleOwner.lifecycle.removeObserver(observer)
                        }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        com.rifsxd.ksunext.ui.util.AppLockManager.onActivityStart()
    }

    override fun onResume() {
        super.onResume()
        syncUiPreferences()
    }

    private fun syncUiPreferences() {
        val preferences = getSharedPreferences("settings", MODE_PRIVATE)
        amoledModeState.value = preferences.getBoolean("enable_amoled", false)
        navBarEnabled.value = preferences.getBoolean("enable_navbar", true)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
        setIntent(intent)
    }

    override fun onStop() {
        super.onStop()
        com.rifsxd.ksunext.ui.util.AppLockManager.onActivityStop(this)
        val prefsInit = getSharedPreferences("settings", MODE_PRIVATE)
        if (prefsInit.getBoolean("enable_biometric_lock", false)) {
            appLockState.value = true
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("appLockState", appLockState.value)

    }

    private fun handleIntent(intent: Intent) {
        if (appLockState.value) {
            pendingIntent = intent
            return
        }
        val shortcutType = intent.getStringExtra("shortcut_type")
        if (shortcutType == "module_action") {
            moduleActionId = intent.getStringExtra("module_id")
        }

        when (intent.action) {
            Intent.ACTION_VIEW -> {
                zipUri =
                    intent.data?.let { arrayListOf(it) }
                        ?: if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            intent.getParcelableArrayListExtra("uris", Uri::class.java)
                        } else {
                            @Suppress("DEPRECATION")
                            intent.getParcelableArrayListExtra("uris")
                        }
            }

            "ACTION_SETTINGS" -> navigateLoc = NavigateLocation.SETTINGS
            "ACTION_SUPERUSER" -> navigateLoc = NavigateLocation.SUPERUSER
            "ACTION_MODULES" -> navigateLoc = NavigateLocation.MODULES
            else -> { /* ignore other actions */ }
        }
    }

    private fun NavigateLocation.destination(): AppDestination = when (this) {
        NavigateLocation.SUPERUSER -> SuperUserScreenDestination
        NavigateLocation.MODULES -> ModuleScreenDestination
        NavigateLocation.SETTINGS -> SettingScreenDestination
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BottomBar(
    navigator: DestinationsNavigator,
    lastValidSelection: MutableState<Int>,
    pagerPreview: AppDestination?,
    moduleUpdateCount: Int,
) {
    val fullFeatured = Natives.isFullFeatured()

    val visibleDestinations = remember(fullFeatured) {
        BottomBarDestination.entries.filter { fullFeatured || !it.rootRequired }
    }

    val currentRoute = navigator.currentDestination
    val selectedIndex = visibleDestinations.indexOfFirst {
        it.direction == (pagerPreview ?: navigator.currentTopLevel)
    }

    if (selectedIndex != -1) lastValidSelection.value = selectedIndex
    val effectiveSelectedIndex = if (selectedIndex != -1) selectedIndex else lastValidSelection.value

    var isDraggingPill by remember { mutableStateOf(false) }
    var dragTargetIndex by remember { mutableStateOf(effectiveSelectedIndex) }
    val itemBounds = remember(visibleDestinations) { mutableStateMapOf<Int, Rect>() }
    val density = LocalDensity.current

    fun navigateToIndex(index: Int) {
        val destination = visibleDestinations.getOrNull(index) ?: return
        navigator.navigate(destination.direction)
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                bottom = WindowInsets.navigationBars
                    .asPaddingValues()
                    .calculateBottomPadding()
            )
    ) {
        val screenWidth = maxWidth
        val horizontalScreenPadding = when {
            screenWidth > 600.dp -> 32.dp
            screenWidth > 400.dp -> 24.dp
            else -> 16.dp
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalScreenPadding, vertical = 14.dp),
            contentAlignment = Alignment.Center
        ) {
            HorizontalFloatingToolbar(
                expanded = true,
                modifier = Modifier.width(minOf(screenWidth - horizontalScreenPadding * 2, 420.dp)),
                contentPadding = PaddingValues(6.dp),
                expandedShadowElevation = 3.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectableGroup()
                        .pointerInput(visibleDestinations, effectiveSelectedIndex, currentRoute) {
                            detectDragGestures(
                                onDragStart = { offset ->
                                    itemBounds[effectiveSelectedIndex]?.let { bounds ->
                                        val extraTouchArea = with(density) { 20.dp.toPx() }
                                        if (offset.x in (bounds.left - extraTouchArea)..(bounds.right + extraTouchArea)) {
                                            isDraggingPill = true
                                            dragTargetIndex = effectiveSelectedIndex
                                        }
                                    }
                                },
                                onDragEnd = {
                                    if (isDraggingPill) {
                                        navigateToIndex(dragTargetIndex)
                                        isDraggingPill = false
                                    }
                                },
                                onDragCancel = {
                                    isDraggingPill = false
                                },
                                onDrag = { change, _ ->
                                    if (isDraggingPill) {
                                        change.consume()
                                        val x = change.position.x
                                        val target = itemBounds.entries.firstOrNull { (_, bounds) ->
                                            x >= bounds.left && x < bounds.right
                                        } ?: itemBounds.entries.minByOrNull { (_, bounds) ->
                                            abs(x - bounds.center.x)
                                        }
                                        target?.let { dragTargetIndex = it.key }
                                    }
                                }
                            )
                        },
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    visibleDestinations.forEachIndexed { index, destination ->
                        val isSelected = index == (if (isDraggingPill) dragTargetIndex else effectiveSelectedIndex)
                        val label = stringResource(destination.label)
                        val weight by animateFloatAsState(
                            targetValue = if (isSelected) 2.2f else 1f,
                            animationSpec = tween(durationMillis = 300),
                            label = "navigationItemWidth"
                        )
                        val containerColor by animateColorAsState(
                            targetValue = if (isSelected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                            animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                            label = "navigationItemColor"
                        )
                        val pressedShape = MaterialTheme.shapes.small.let {
                            when (index) {
                                0 -> it.copy(topStart = CircleShape.topStart, bottomStart = CircleShape.bottomStart)
                                visibleDestinations.lastIndex -> it.copy(topEnd = CircleShape.topEnd, bottomEnd = CircleShape.bottomEnd)
                                else -> it
                            }
                        }
                        ToggleButton(
                            checked = isSelected,
                            onCheckedChange = { navigateToIndex(index) },
                            modifier = Modifier
                                .weight(weight)
                                .heightIn(min = 56.dp)
                                .onGloballyPositioned { coordinates ->
                                    val position = coordinates.positionInParent()
                                    itemBounds[index] = Rect(
                                        left = position.x,
                                        top = position.y,
                                        right = position.x + coordinates.size.width,
                                        bottom = position.y + coordinates.size.height
                                    )
                                }
                                .semantics {
                                    role = Role.Tab
                                    contentDescription = label
                                },
                            shapes = ToggleButtonDefaults.shapes(pressedShape = pressedShape, checkedShape = CircleShape),
                            colors = ToggleButtonDefaults.toggleButtonColors(
                                containerColor = containerColor,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                checkedContainerColor = containerColor,
                                checkedContentColor = MaterialTheme.colorScheme.onSecondaryContainer
                            ),
                            contentPadding = PaddingValues(8.dp)
                        ) {
                            BadgedBox(
                                badge = {
                                    if (destination == BottomBarDestination.Module && moduleUpdateCount > 0) {
                                        Badge(
                                            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                                        ) { Text(moduleUpdateCount.toString()) }
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = if (isSelected) destination.iconSelected else destination.iconNotSelected,
                                    contentDescription = null
                                )
                            }
                            AnimatedVisibility(
                                visible = isSelected,
                                enter = expandHorizontally() + fadeIn(),
                                exit = shrinkHorizontally() + fadeOut()
                            ) {
                                Text(
                                    text = label,
                                    modifier = Modifier
                                        .padding(start = 8.dp)
                                        .clearAndSetSemantics { },
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
