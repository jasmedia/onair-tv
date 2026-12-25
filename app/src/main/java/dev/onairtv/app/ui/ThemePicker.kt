package dev.onairtv.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text

private val DpadDirections =
    setOf(FocusDirection.Up, FocusDirection.Down, FocusDirection.Left, FocusDirection.Right)

/**
 * The theme list, a panel over the channel list. Focusing a theme calls [onPreview], so the whole
 * app shows it live; OK keeps it, and Back leaves the [current] one.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ThemePicker(
    current: AppTheme,
    onPreview: (AppTheme) -> Unit,
    onSelect: (AppTheme) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { currentFocus.requestFocus() } }

    Column(
        modifier = modifier
            .fillMaxHeight()
            .width(360.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 16.dp, vertical = 24.dp)
            // Not a BackHandler: Compose spends Back on moving focus out of the focused row.
            .onPreviewKeyEvent { event ->
                if (event.key != Key.Back) return@onPreviewKeyEvent false
                if (event.type == KeyEventType.KeyUp) onDismiss()
                true
            }
            // The channel list is still there behind the panel: don't let the D-pad wander into it.
            // Other directions are requestFocus() calls, which is how focus leaves on closing.
            .focusProperties {
                exit = { if (it in DpadDirections) FocusRequester.Cancel else FocusRequester.Default }
            }
            .focusGroup(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            "Theme",
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(start = 16.dp, bottom = 12.dp),
        )
        AppTheme.entries.forEach { theme ->
            ListItem(
                selected = false,
                onClick = { onSelect(theme) },
                modifier = Modifier
                    .then(if (theme == current) Modifier.focusRequester(currentFocus) else Modifier)
                    .onFocusChanged { if (it.isFocused) onPreview(theme) },
                colors = themedListItemColors(),
                headlineContent = {
                    // The swatch isn't leadingContent, which tv-material draws at reduced opacity.
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Swatch(theme.palette)
                        Text(theme.label)
                    }
                },
                trailingContent = if (theme == current) {
                    { Text("Current", style = MaterialTheme.typography.labelMedium) }
                } else null,
            )
        }
        Spacer(Modifier.weight(1f))
        Text(
            "OK keeps the theme. Back cancels.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp),
        )
    }
}

/** The theme's background, selected-row and accent colours, side by side. */
@Composable
private fun Swatch(palette: Palette) {
    val shape = RoundedCornerShape(6.dp)
    Row(
        Modifier
            .size(width = 72.dp, height = 36.dp)
            .clip(shape)
            .border(1.dp, palette.mutedText, shape),
    ) {
        Box(Modifier.weight(2f).fillMaxHeight().background(palette.background))
        Box(Modifier.weight(1f).fillMaxHeight().background(palette.selected))
        Box(Modifier.weight(1f).fillMaxHeight().background(palette.accent))
    }
}
