package dev.onairtv.app.ui

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ColorScheme
import androidx.tv.material3.ListItemColors
import androidx.tv.material3.ListItemDefaults
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.OutlinedButtonDefaults
import androidx.tv.material3.darkColorScheme
import androidx.tv.material3.lightColorScheme

/** The handful of colours a theme is made of; [colorScheme] maps them onto Material's roles. */
internal data class Palette(
    val background: Color,
    /** Side panels, text fields and progress-bar tracks. */
    val panel: Color,
    /** The selected (but not focused) row. */
    val selected: Color,
    val text: Color,
    val mutedText: Color,
    /** The focused row or button. */
    val highlight: Color,
    val onHighlight: Color,
    val accent: Color,
    val isLight: Boolean = false,
)

/** Behind channel logos in every theme: most logos are drawn for a dark background. */
internal val LogoTile = Color(0xFF242A2F)
internal val OnLogoTile = Color(0xFFEEF1F3)

/**
 * The colour themes a user can pick. [id] is what's stored, so it must never change.
 *
 * [player] is used for everything drawn over video, where a light panel would glare.
 */
enum class AppTheme(
    val id: String,
    val label: String,
    internal val palette: Palette,
    internal val player: Palette = palette,
) {
    OnAir(
        "on-air", "On air",
        Palette(
            background = Color(0xFF0E1113),
            panel = Color(0xFF20262A),
            selected = Color(0xFF2A3136),
            text = Color(0xFFEEF1F3),
            mutedText = Color(0xFFA3ABB2),
            highlight = Color(0xFFF2F3F4),
            onHighlight = Color(0xFF111111),
            accent = Color(0xFFFF6B5E),
        ),
    ),
    Midnight(
        "midnight", "Midnight",
        Palette(
            background = Color(0xFF0A1222),
            panel = Color(0xFF1A2849),
            selected = Color(0xFF22335A),
            text = Color(0xFFECF1FB),
            mutedText = Color(0xFF9FADC9),
            highlight = Color(0xFFF1F5FF),
            onHighlight = Color(0xFF0A1222),
            accent = Color(0xFF7FB2FF),
        ),
    ),
    PureBlack(
        "pure-black", "Pure black",
        Palette(
            background = Color(0xFF000000),
            panel = Color(0xFF1D1D1D),
            selected = Color(0xFF2B2B2B),
            text = Color(0xFFF5F5F5),
            mutedText = Color(0xFFA6A6A6),
            highlight = Color(0xFFFFC14D),
            onHighlight = Color(0xFF1A1200),
            accent = Color(0xFFFFC14D),
        ),
    ),
    Forest(
        "forest", "Forest",
        Palette(
            background = Color(0xFF0B1511),
            panel = Color(0xFF1B3225),
            selected = Color(0xFF24402F),
            text = Color(0xFFECF5EF),
            mutedText = Color(0xFF9DB5A7),
            highlight = Color(0xFFE3F7E9),
            onHighlight = Color(0xFF0B1511),
            accent = Color(0xFF6FDC9A),
        ),
    ),
    Plum(
        "plum", "Plum",
        Palette(
            background = Color(0xFF170F1E),
            panel = Color(0xFF332444),
            selected = Color(0xFF43305A),
            text = Color(0xFFF6EEFA),
            mutedText = Color(0xFFB9A7C6),
            highlight = Color(0xFFFBE9F8),
            onHighlight = Color(0xFF1F1129),
            accent = Color(0xFFF08BD2),
        ),
    ),
    Daylight(
        "daylight", "Daylight",
        Palette(
            background = Color(0xFFF3F5F7),
            panel = Color(0xFFDDE3E8),
            selected = Color(0xFFCBD4DD),
            text = Color(0xFF14191E),
            mutedText = Color(0xFF4D5963),
            highlight = Color(0xFF1D4FC4),
            onHighlight = Color(0xFFFFFFFF),
            accent = Color(0xFF1D4FC4),
            isLight = true,
        ),
        player = Palette(
            background = Color(0xFF0D1420),
            panel = Color(0xFF1D2A3E),
            selected = Color(0xFF25344D),
            text = Color(0xFFF1F5FB),
            mutedText = Color(0xFFA5B2C4),
            highlight = Color(0xFFF2F6FF),
            onHighlight = Color(0xFF14233F),
            accent = Color(0xFF8DB4FF),
        ),
    );

    companion object {
        val Default = OnAir

        /** The theme stored as [id], or [Default] for none (or one this version doesn't have). */
        fun fromId(id: String?): AppTheme = entries.firstOrNull { it.id == id } ?: Default
    }
}

/**
 * tv-material's list rows paint focus with `inverseSurface`, and derive its text colour by looking
 * that colour up in the scheme. Where the highlight is also the accent the lookup finds `primary`
 * first, which is why `onPrimary` has to be the same as `inverseOnSurface`.
 */
internal fun Palette.colorScheme(): ColorScheme =
    if (isLight) {
        lightColorScheme(
            primary = accent,
            onPrimary = onHighlight,
            secondaryContainer = selected,
            onSecondaryContainer = text,
            background = background,
            onBackground = text,
            surface = background,
            onSurface = text,
            surfaceVariant = panel,
            onSurfaceVariant = mutedText,
            inverseSurface = highlight,
            inverseOnSurface = onHighlight,
            border = mutedText,
            borderVariant = selected,
        )
    } else {
        darkColorScheme(
            primary = accent,
            onPrimary = onHighlight,
            secondaryContainer = selected,
            onSecondaryContainer = text,
            background = background,
            onBackground = text,
            surface = background,
            onSurface = text,
            surfaceVariant = panel,
            onSurfaceVariant = mutedText,
            inverseSurface = highlight,
            inverseOnSurface = onHighlight,
            error = Color(0xFFFF8A80),
            border = mutedText,
            borderVariant = selected,
        )
    }

private val LocalAppTheme = staticCompositionLocalOf { AppTheme.Default }

@Composable
fun OnAirTheme(theme: AppTheme, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalAppTheme provides theme) {
        MaterialTheme(colorScheme = theme.palette.colorScheme(), content = content)
    }
}

/** Switches to the current theme's over-video colours. */
@Composable
fun PlayerTheme(content: @Composable () -> Unit) {
    val palette = LocalAppTheme.current.player
    MaterialTheme(colorScheme = palette.colorScheme()) {
        // The app's Surface has already set a content colour, from the palette for its own screens.
        CompositionLocalProvider(LocalContentColor provides palette.text, content = content)
    }
}

/** Shows the selected row in the theme's own colour; tv-material would fade it to 40 %. */
@Composable
internal fun themedListItemColors(): ListItemColors =
    ListItemDefaults.colors(selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer)

/** A [Button] focused in the theme's highlight colour, like the rows, rather than its text colour. */
@Composable
internal fun ThemedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) = Button(
    onClick = onClick,
    modifier = modifier,
    colors = ButtonDefaults.colors(
        focusedContainerColor = MaterialTheme.colorScheme.inverseSurface,
        focusedContentColor = MaterialTheme.colorScheme.inverseOnSurface,
    ),
    content = content,
)

/** The [OutlinedButton] counterpart of [ThemedButton]. */
@Composable
internal fun ThemedOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) = OutlinedButton(
    onClick = onClick,
    modifier = modifier,
    colors = OutlinedButtonDefaults.colors(
        focusedContainerColor = MaterialTheme.colorScheme.inverseSurface,
        focusedContentColor = MaterialTheme.colorScheme.inverseOnSurface,
    ),
    content = content,
)
