package app.zakhm

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import app.zakhm.core.CarTheme
import app.zakhm.core.ThemeColors
import app.zakhm.core.palette

/** The active car's colours, ready to draw with. */
@Immutable
data class DashColors(
    val background: Color,
    val panel: Color,
    val panelEdge: Color,
    val primary: Color,
    val secondary: Color,
    val track: Color,
    val accent: Color,
    val onAccent: Color,
    val good: Color,
    val alert: Color,
    val isLight: Boolean,
    /** What a control that isn't the main one is filled with, and stands out from a panel by. */
    val control: Color,
    /** The road's own surface and its edge on the app's map, under the colours of the drive. */
    val road: Color,
    val roadEdge: Color,
    /** The panels are so close to the background that only an edge shows where they end. */
    val panelNeedsEdge: Boolean,
)

fun CarTheme.dashColors(): DashColors {
    val p = palette()
    return DashColors(
        background = Color(p.background),
        panel = Color(p.panel),
        panelEdge = Color(p.panelEdge),
        primary = Color(p.primary),
        secondary = Color(p.secondary),
        track = Color(p.track),
        accent = Color(p.accent),
        onAccent = Color(p.onAccent),
        good = Color(p.good),
        alert = Color(p.alert),
        isLight = p.isLight,
        control = Color(ThemeColors.mix(p.panel, p.primary, CONTROL_MIX)),
        road = Color(ThemeColors.mix(p.background, p.primary, ROAD_MIX)),
        roadEdge = Color(ThemeColors.mix(p.background, p.primary, ROAD_EDGE_MIX)),
        panelNeedsEdge = ThemeColors.contrast(p.panel, p.background) < PANEL_EDGE_BELOW,
    )
}

private const val CONTROL_MIX = 0.09
private const val ROAD_MIX = 0.21
private const val ROAD_EDGE_MIX = 0.40
private const val PANEL_EDGE_BELOW = 1.06

/** Material's text sizes without its letter spacing, which pulls joined Arabic letters apart. */
private val Unspaced = Typography().run {
    fun TextStyle.unspaced() = copy(letterSpacing = 0.sp)
    copy(
        displayLarge = displayLarge.unspaced(), displayMedium = displayMedium.unspaced(), displaySmall = displaySmall.unspaced(),
        headlineLarge = headlineLarge.unspaced(), headlineMedium = headlineMedium.unspaced(), headlineSmall = headlineSmall.unspaced(),
        titleLarge = titleLarge.unspaced(), titleMedium = titleMedium.unspaced(), titleSmall = titleSmall.unspaced(),
        bodyLarge = bodyLarge.unspaced(), bodyMedium = bodyMedium.unspaced(), bodySmall = bodySmall.unspaced(),
        labelLarge = labelLarge.unspaced(), labelMedium = labelMedium.unspaced(), labelSmall = labelSmall.unspaced(),
    )
}

val LocalDash = staticCompositionLocalOf { CarTheme.DEFAULT.dashColors() }

internal val Background: Color @Composable @ReadOnlyComposable get() = LocalDash.current.background
internal val Panel: Color @Composable @ReadOnlyComposable get() = LocalDash.current.panel
internal val PanelEdge: Color @Composable @ReadOnlyComposable get() = LocalDash.current.panelEdge
internal val Primary: Color @Composable @ReadOnlyComposable get() = LocalDash.current.primary
internal val Secondary: Color @Composable @ReadOnlyComposable get() = LocalDash.current.secondary
internal val Accent: Color @Composable @ReadOnlyComposable get() = LocalDash.current.accent
internal val OnAccent: Color @Composable @ReadOnlyComposable get() = LocalDash.current.onAccent
internal val Good: Color @Composable @ReadOnlyComposable get() = LocalDash.current.good
internal val Alert: Color @Composable @ReadOnlyComposable get() = LocalDash.current.alert

/** Applies [theme] to everything inside, including dialogs and the settings sheet. */
@Composable
fun DashTheme(theme: CarTheme, content: @Composable () -> Unit) {
    val colors = remember(theme) { theme.dashColors() }
    val scheme = remember(colors) {
        val c = colors
        if (c.isLight) {
            lightColorScheme(
                primary = c.accent,
                onPrimary = c.onAccent,
                background = c.background,
                onBackground = c.primary,
                surface = c.panel,
                onSurface = c.primary,
                onSurfaceVariant = c.secondary,
                surfaceVariant = c.track,
                surfaceContainerLowest = c.panel,
                surfaceContainerLow = c.panel,
                surfaceContainer = c.panel,
                surfaceContainerHigh = c.panel,
                surfaceContainerHighest = c.panel,
                outline = c.panelEdge,
                error = c.alert,
            )
        } else {
            darkColorScheme(
                primary = c.accent,
                onPrimary = c.onAccent,
                background = c.background,
                onBackground = c.primary,
                surface = c.panel,
                onSurface = c.primary,
                onSurfaceVariant = c.secondary,
                surfaceVariant = c.track,
                surfaceContainerLowest = c.panel,
                surfaceContainerLow = c.panel,
                surfaceContainer = c.panel,
                surfaceContainerHigh = c.panel,
                surfaceContainerHighest = c.panel,
                outline = c.panelEdge,
                error = c.alert,
            )
        }
    }
    CompositionLocalProvider(LocalDash provides colors) {
        MaterialTheme(colorScheme = scheme, typography = Unspaced, content = content)
    }
}
