package com.rifsxd.ksunext.ui.theme

import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamiccolor.ColorSpec
import com.materialkolor.rememberDynamicColorScheme

private val DarkColorScheme = darkColorScheme(
    primary = PRIMARY,
    secondary = PRIMARY_DARK,
    tertiary = SECONDARY_DARK
)

private val LightColorScheme = lightColorScheme(
    primary = PRIMARY,
    secondary = PRIMARY_LIGHT,
    tertiary = SECONDARY_LIGHT
)

private val ExpressiveShapes = Shapes(
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

fun Color.blend(other: Color, ratio: Float): Color {
    val inverse = 1f - ratio
    return Color(
        red = red * inverse + other.red * ratio,
        green = green * inverse + other.green * ratio,
        blue = blue * inverse + other.blue * ratio,
        alpha = alpha
    )
}

private fun ColorScheme.toAmoled() = copy(
    background = AMOLED_BLACK,
    surface = AMOLED_BLACK,
    surfaceVariant = surfaceVariant.blend(AMOLED_BLACK, 0.6f),
    surfaceContainer = surfaceContainer.blend(AMOLED_BLACK, 0.6f),
    surfaceContainerLow = surfaceContainerLow.blend(AMOLED_BLACK, 0.6f),
    surfaceContainerLowest = surfaceContainerLowest.blend(AMOLED_BLACK, 0.6f),
    surfaceContainerHigh = surfaceContainerHigh.blend(AMOLED_BLACK, 0.6f),
    surfaceContainerHighest = surfaceContainerHighest.blend(AMOLED_BLACK, 0.6f)
)

// The one easing shared by the theme and language fades
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
internal fun <T> appFadeSpec(): FiniteAnimationSpec<T> = MotionScheme.expressive().defaultEffectsSpec()

// Fades between schemes so that switching light, dark or colors doesn't flash
@Composable
private fun ColorScheme.animated(): ColorScheme {
    val spec = remember { appFadeSpec<Color>() }

    @Composable
    fun Color.fade() = animateColorAsState(this, spec, label = "themeColor").value

    return copy(
        primary = primary.fade(),
        onPrimary = onPrimary.fade(),
        primaryContainer = primaryContainer.fade(),
        onPrimaryContainer = onPrimaryContainer.fade(),
        inversePrimary = inversePrimary.fade(),
        secondary = secondary.fade(),
        onSecondary = onSecondary.fade(),
        secondaryContainer = secondaryContainer.fade(),
        onSecondaryContainer = onSecondaryContainer.fade(),
        tertiary = tertiary.fade(),
        onTertiary = onTertiary.fade(),
        tertiaryContainer = tertiaryContainer.fade(),
        onTertiaryContainer = onTertiaryContainer.fade(),
        background = background.fade(),
        onBackground = onBackground.fade(),
        surface = surface.fade(),
        onSurface = onSurface.fade(),
        surfaceVariant = surfaceVariant.fade(),
        onSurfaceVariant = onSurfaceVariant.fade(),
        surfaceTint = surfaceTint.fade(),
        inverseSurface = inverseSurface.fade(),
        inverseOnSurface = inverseOnSurface.fade(),
        error = error.fade(),
        onError = onError.fade(),
        errorContainer = errorContainer.fade(),
        onErrorContainer = onErrorContainer.fade(),
        outline = outline.fade(),
        outlineVariant = outlineVariant.fade(),
        surfaceBright = surfaceBright.fade(),
        surfaceDim = surfaceDim.fade(),
        surfaceContainer = surfaceContainer.fade(),
        surfaceContainerHigh = surfaceContainerHigh.fade(),
        surfaceContainerHighest = surfaceContainerHighest.fade(),
        surfaceContainerLow = surfaceContainerLow.fade(),
        surfaceContainerLowest = surfaceContainerLowest.fade(),
    )
}

// The platform scheme covers the wallpaper default and null means the built-in one;
// anything else is generated
@Composable
internal fun baseColorScheme(
    seedColor: Int?,
    paletteStyle: PaletteStyle,
    darkTheme: Boolean,
    dynamicColor: Boolean = true,
): ColorScheme? {
    val useWallpaper = dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    return if (seedColor != null || paletteStyle != PaletteStyle.TonalSpot) {
        rememberDynamicColorScheme(
            seedColor = when {
                seedColor != null -> Color(seedColor)
                useWallpaper -> colorResource(android.R.color.system_accent1_500)
                else -> PRIMARY
            },
            isDark = darkTheme,
            isAmoled = false,
            style = paletteStyle,
            specVersion = ColorSpec.SpecVersion.SPEC_2025,
        )
    } else if (useWallpaper) {
        val context = LocalContext.current
        if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        null
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun KernelSUTheme(
    darkTheme: Boolean = isAppInDarkTheme(),
    // Dynamic color is available on Android 12+
    dynamicColor: Boolean = true,
    amoledMode: Boolean = false,
    content: @Composable () -> Unit
) {
    val density = LocalDensity.current
    val scaledDensity = remember(density, ThemeSettings.uiScale) {
        Density(
            density = density.density * ThemeSettings.uiScale,
            fontScale = density.fontScale
        )
    }
    val baseScheme = baseColorScheme(
        ThemeSettings.seedColor, ThemeSettings.paletteStyle, darkTheme, dynamicColor
    )

    val colorScheme = when {
        baseScheme != null -> if (amoledMode && darkTheme) baseScheme.toAmoled() else baseScheme
        amoledMode && darkTheme -> {
            DarkColorScheme.copy(
                background = AMOLED_BLACK,
                surface = AMOLED_BLACK,
                surfaceVariant = DARK_GREY.blend(AMOLED_BLACK, 0.8f),
                surfaceContainer = DARK_GREY.blend(AMOLED_BLACK, 0.8f),
                surfaceContainerLow = DARK_GREY.blend(AMOLED_BLACK, 0.8f),
                surfaceContainerLowest = DARK_GREY.blend(AMOLED_BLACK, 0.8f),
                surfaceContainerHigh = DARK_GREY.blend(AMOLED_BLACK, 0.8f),
                surfaceContainerHighest = DARK_GREY.blend(AMOLED_BLACK, 0.8f),
            )
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    SystemBarStyle(
        darkMode = darkTheme
    )

    CompositionLocalProvider(LocalDensity provides scaledDensity) {
        MaterialExpressiveTheme(
            colorScheme = colorScheme.animated(),
            shapes = ExpressiveShapes,
            typography = Typography,
            content = content
        )
    }
}

@Composable
private fun SystemBarStyle(
    darkMode: Boolean,
    statusBarScrim: Color = Color.Transparent,
    navigationBarScrim: Color = Color.Transparent,
) {
    val context = LocalContext.current
    val activity = context as ComponentActivity

    SideEffect {
        activity.enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(
                statusBarScrim.toArgb(),
                statusBarScrim.toArgb(),
            ) { darkMode },
            navigationBarStyle = when {
                darkMode -> SystemBarStyle.dark(
                    navigationBarScrim.toArgb()
                )

                else -> SystemBarStyle.light(
                    navigationBarScrim.toArgb(),
                    navigationBarScrim.toArgb(),
                )
            }
        )
    }
}