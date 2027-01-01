package com.rifsxd.ksunext.ui.screen

import android.content.Context
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import androidx.lifecycle.compose.dropUnlessResumed
import com.materialkolor.PaletteStyle
import com.rifsxd.ksunext.R
import com.rifsxd.ksunext.ui.LocalAmoledModeEnabled
import com.rifsxd.ksunext.ui.LocalNavBarEnabled
import com.rifsxd.ksunext.ui.LocalScrollState
import com.rifsxd.ksunext.ui.component.AppTopBar
import com.rifsxd.ksunext.ui.component.SectionTitle
import com.rifsxd.ksunext.ui.component.SwitchItem
import com.rifsxd.ksunext.ui.component.stackShape
import com.rifsxd.ksunext.ui.navigation.DestinationsNavigator
import com.rifsxd.ksunext.ui.rememberScrollConnection
import com.rifsxd.ksunext.ui.theme.ThemeMode
import com.rifsxd.ksunext.ui.theme.ThemeSettings
import com.rifsxd.ksunext.ui.theme.appFadeSpec
import com.rifsxd.ksunext.ui.theme.baseColorScheme
import com.rifsxd.ksunext.ui.theme.isAppInDarkTheme

private val BasicColors = listOf(
    0xFFE53935.toInt() to R.string.theme_color_red,
    0xFFFB8C00.toInt() to R.string.theme_color_orange,
    0xFFFDD835.toInt() to R.string.theme_color_yellow,
    0xFF43A047.toInt() to R.string.theme_color_green,
    0xFF00897B.toInt() to R.string.theme_color_teal,
    0xFF1E88E5.toInt() to R.string.theme_color_blue,
    0xFF8E24AA.toInt() to R.string.theme_color_purple,
    0xFFD81B60.toInt() to R.string.theme_color_pink,
)

// The styles that have a 2025 Expressive color spec
private val WallpaperStyles = listOf(
    PaletteStyle.TonalSpot to R.string.palette_style_tonal_spot,
    PaletteStyle.Vibrant to R.string.palette_style_vibrant,
    PaletteStyle.Expressive to R.string.palette_style_expressive,
    PaletteStyle.Neutral to R.string.palette_style_neutral,
)

// The current choices, such as "Dark · Blue · AMOLED"
@Composable
internal fun themeSummary(): String {
    val prefs = LocalContext.current.getSharedPreferences("settings", Context.MODE_PRIVATE)
    val seedColor = ThemeSettings.seedColor
    val style = ThemeSettings.paletteStyle

    val mode = stringResource(
        when (ThemeSettings.mode) {
            ThemeMode.SYSTEM -> R.string.theme_system
            ThemeMode.LIGHT -> R.string.theme_light
            ThemeMode.DARK -> R.string.theme_dark
        }
    )
    val color = stringResource(
        BasicColors.firstOrNull { it.first == seedColor }?.second
            ?: if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) R.string.theme_wallpaper_colors
            else R.string.theme_color_default
    )
    val styleName = WallpaperStyles
        .firstOrNull { seedColor == null && it.first == style && style != PaletteStyle.TonalSpot }
        ?.let { stringResource(it.second) }
    val amoled = if (isAppInDarkTheme() && prefs.getBoolean("enable_amoled", false)) "AMOLED" else null

    return listOfNotNull(mode, color, styleName, amoled).joinToString(" · ")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThemeScreen(navigator: DestinationsNavigator) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
    val scrollState = LocalScrollState.current
    val bottomBarScrollConnection = scrollState?.let {
        rememberScrollConnection(
            isScrollingDown = it.isScrollingDown,
            scrollOffset = it.scrollOffset,
            previousScrollOffset = it.previousScrollOffset,
            threshold = 30f
        )
    }
    val navBarEnabled = LocalNavBarEnabled.current
    val isNavBarHidden = (scrollState?.isScrollingDown?.value ?: false) || (navBarEnabled?.value == false)
    val navBarPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + if (isNavBarHidden) 0.dp else 112.dp

    Scaffold(
        topBar = {
            AppTopBar(
                title = { Text(stringResource(R.string.theme), fontWeight = FontWeight.Black) },
                navigationIcon = {
                    IconButton(onClick = dropUnlessResumed { navigator.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                },
                scrollBehavior = scrollBehavior
            )
        },
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .padding(paddingValues)
                .let { if (bottomBarScrollConnection != null) it.nestedScroll(bottomBarScrollConnection) else it }
                .nestedScroll(scrollBehavior.nestedScrollConnection)
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 16.dp + navBarPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            HomePreview(Modifier.align(Alignment.CenterHorizontally))
            ColorPicker()
            AppearanceOptions()
            PageScale()
        }
    }
}

@Composable
private fun PageScale() {
    val context = LocalContext.current
    val uiScale = ThemeSettings.uiScale
    var sliderValue by remember(uiScale) { mutableFloatStateOf(uiScale) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(stringResource(R.string.theme_scale))
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = stackShape(isFirst = true, isLast = true),
            color = MaterialTheme.colorScheme.surfaceContainerHigh
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.theme_scale_summary),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "${(uiScale * 100).roundToInt()}%",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
                Slider(
                    value = sliderValue,
                    onValueChange = { sliderValue = it },
                    onValueChangeFinished = {
                        ThemeSettings.updateUiScale(context, sliderValue)
                    },
                    valueRange = ThemeSettings.MIN_UI_SCALE..ThemeSettings.MAX_UI_SCALE,
                    steps = 7
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "${(ThemeSettings.MIN_UI_SCALE * 100).roundToInt()}%",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "${(ThemeSettings.MAX_UI_SCALE * 100).roundToInt()}%",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ColorPicker() {
    val context = LocalContext.current
    val hasWallpaperColors = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val seedColor = ThemeSettings.seedColor
    var showBasic by rememberSaveable { mutableStateOf(!hasWallpaperColors || seedColor != null) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(stringResource(R.string.theme_color))
        if (hasWallpaperColors) {
            ConnectedOptions(
                labels = listOf(R.string.theme_wallpaper_colors, R.string.theme_basic_colors),
                selectedIndex = if (showBasic) 1 else 0,
                onSelect = { showBasic = it == 1 },
            )
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = stackShape(isFirst = true, isLast = true),
            color = MaterialTheme.colorScheme.surfaceContainerHigh
        ) {
            FlowRow(
                modifier = Modifier
                    .padding(16.dp)
                    .selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                maxItemsInEachRow = 4
            ) {
                if (!showBasic) {
                    WallpaperStyles.forEach { (style, name) ->
                        ColorSwatch(
                            seedColor = null,
                            style = style,
                            label = stringResource(name),
                            selected = seedColor == null && ThemeSettings.paletteStyle == style,
                        ) { ThemeSettings.updateColors(context, null, style) }
                    }
                } else {
                    // Below Android 12 the built-in colors are picked from here
                    if (!hasWallpaperColors) {
                        ColorSwatch(
                            seedColor = null,
                            style = PaletteStyle.TonalSpot,
                            label = stringResource(R.string.theme_color_default),
                            selected = seedColor == null,
                        ) { ThemeSettings.updateColors(context, null, PaletteStyle.TonalSpot) }
                    }
                    BasicColors.forEach { (color, name) ->
                        ColorSwatch(
                            seedColor = color,
                            style = PaletteStyle.TonalSpot,
                            label = stringResource(name),
                            selected = seedColor == color,
                        ) { ThemeSettings.updateColors(context, color, PaletteStyle.TonalSpot) }
                    }
                }
            }
        }
    }
}

// Round preset in the style of the Android wallpaper & style picker
@Composable
private fun ColorSwatch(
    seedColor: Int?,
    style: PaletteStyle,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val scheme = baseColorScheme(seedColor, style, isAppInDarkTheme()) ?: MaterialTheme.colorScheme
    val ringColor = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent

    Box(
        modifier = Modifier
            .size(64.dp)
            .clip(CircleShape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = label }
            .border(3.dp, ringColor, CircleShape)
            .padding(6.dp),
        contentAlignment = Alignment.Center
    ) {
        val primary by animateColorAsState(scheme.primary, appFadeSpec(), label = "swatchPrimary")
        val secondary by animateColorAsState(scheme.secondaryContainer, appFadeSpec(), label = "swatchSecondary")
        val tertiary by animateColorAsState(scheme.tertiary, appFadeSpec(), label = "swatchTertiary")
        Canvas(Modifier.fillMaxSize()) {
            drawArc(primary, startAngle = 180f, sweepAngle = 180f, useCenter = true)
            drawArc(secondary, startAngle = 90f, sweepAngle = 90f, useCenter = true)
            drawArc(tertiary, startAngle = 0f, sweepAngle = 90f, useCenter = true)
        }
        if (selected) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .background(MaterialTheme.colorScheme.primary, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun AppearanceOptions() {
    val context = LocalContext.current
    val amoledMode = LocalAmoledModeEnabled.current
    val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    var enableAmoled by remember { mutableStateOf(prefs.getBoolean("enable_amoled", false)) }
    val modes = listOf(ThemeMode.SYSTEM, ThemeMode.LIGHT, ThemeMode.DARK)

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(stringResource(R.string.theme_appearance))
        ConnectedOptions(
            labels = listOf(R.string.theme_system, R.string.theme_light, R.string.theme_dark),
            selectedIndex = modes.indexOf(ThemeSettings.mode),
            onSelect = { ThemeSettings.updateMode(context, modes[it]) },
        )
        if (isAppInDarkTheme()) {
            SwitchItem(
                icon = Icons.Filled.Contrast,
                title = stringResource(R.string.settings_amoled_mode),
                summary = stringResource(R.string.settings_amoled_mode_summary),
                checked = enableAmoled,
                shape = stackShape(isFirst = true, isLast = true)
            ) { checked ->
                prefs.edit().putBoolean("enable_amoled", checked).apply()
                amoledMode?.value = checked
                enableAmoled = checked
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ConnectedOptions(labels: List<Int>, selectedIndex: Int, onSelect: (Int) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)
    ) {
        labels.forEachIndexed { index, label ->
            ToggleButton(
                checked = index == selectedIndex,
                onCheckedChange = { onSelect(index) },
                shapes = when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    labels.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                modifier = Modifier
                    .weight(1f)
                    .semantics { role = Role.RadioButton },
            ) {
                Text(stringResource(label), maxLines = 1)
            }
        }
    }
}
