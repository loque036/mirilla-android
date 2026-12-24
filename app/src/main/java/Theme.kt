package io.github.loque036.mirilla

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private const val HUE = 265.0 * PI / 180

/** A colour of Mirilla's hue, written as in its web page. */
private fun tone(light: Double, chroma: Double): Color =
    Color(light.toFloat(), (chroma * cos(HUE)).toFloat(), (chroma * sin(HUE)).toFloat(), 1f, ColorSpaces.Oklab).convert(ColorSpaces.Srgb)

private val Light: ColorScheme = lightColorScheme(
    primary = tone(.48, .16), onPrimary = Color.White,
    primaryContainer = tone(.88, .06), onPrimaryContainer = tone(.29, .09),
    secondary = tone(.44, .06), secondaryContainer = tone(.88, .06), onSecondaryContainer = tone(.29, .09),
    tertiary = Color(0xFFD9541A), onTertiary = Color.White, tertiaryContainer = Color(0xFFFFCBB0), onTertiaryContainer = Color(0xFF4A1800),
    background = tone(.985, .006), onBackground = tone(.22, .02), surface = tone(.985, .006), onSurface = tone(.22, .02),
    surfaceVariant = tone(.915, .022), onSurfaceVariant = tone(.44, .025),
    surfaceContainerLowest = Color.White, surfaceContainerLow = tone(.965, .01), surfaceContainer = tone(.95, .014),
    surfaceContainerHigh = tone(.93, .018), surfaceContainerHighest = tone(.915, .022),
    outline = tone(.6, .02), outlineVariant = tone(.82, .02),
)

private val Dark: ColorScheme = darkColorScheme(
    primary = tone(.83, .1), onPrimary = tone(.28, .1),
    primaryContainer = tone(.39, .075), onPrimaryContainer = tone(.93, .04),
    secondary = tone(.79, .05), secondaryContainer = tone(.39, .075), onSecondaryContainer = tone(.93, .04),
    tertiary = Color(0xFFFFB08A), onTertiary = Color(0xFF4A1800), tertiaryContainer = Color(0xFFFFCBB0), onTertiaryContainer = Color(0xFF4A1800),
    background = tone(.17, .012), onBackground = tone(.93, .01), surface = tone(.17, .012), onSurface = tone(.93, .01),
    surfaceVariant = tone(.29, .022), onSurfaceVariant = tone(.79, .02),
    surfaceContainerLowest = tone(.14, .01), surfaceContainerLow = tone(.2, .014), surfaceContainer = tone(.225, .016),
    surfaceContainerHigh = tone(.26, .02), surfaceContainerHighest = tone(.29, .022),
    outline = tone(.6, .02), outlineVariant = tone(.4, .02),
)

@Composable
fun MirillaTheme(content: @Composable () -> Unit) =
    MaterialExpressiveTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, motionScheme = MotionScheme.expressive(), content = content)
