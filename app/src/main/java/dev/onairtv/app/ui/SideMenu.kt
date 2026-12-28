package dev.onairtv.app.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.onairtv.app.UpdateState
import dev.onairtv.app.UpdateStep

/** The screens the side menu switches between. */
enum class Section { Search, Tv, Playlists }

private val RailWidth = 56.dp
private val MenuWidth = 176.dp

/**
 * The side menu, with the current screen beside it. It's a strip of icons until it gets focus (◀
 * from the screen, or Back), then opens to show names, sliding the screen over.
 *
 * [contentFocus] is where ▶ goes; each screen attaches it to something. [themeFocus] is the Theme
 * item, for giving focus back when the picker closes. [gridView] is how the channels are shown now, or
 * null on the screens where that can't be switched. [update] is the newer version on offer, if any.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun SideMenuScaffold(
    section: Section,
    onSection: (Section) -> Unit,
    onTheme: () -> Unit,
    gridView: Boolean?,
    onGridView: (Boolean) -> Unit,
    update: UpdateState?,
    onUpdate: () -> Unit,
    contentFocus: FocusRequester,
    themeFocus: FocusRequester,
    menuFocus: FocusRequester,
    content: @Composable () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val width = animateDpAsState(if (open) MenuWidth else RailWidth, label = "menu width")
    val focusManager = LocalFocusManager.current
    val backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    val enterContent = { focusManager.moveTo(contentFocus, FocusDirection.Right) }

    // Only for when nothing has focus; otherwise the screens and the menu see Back first.
    BackHandler(enabled = !open) { runCatching { menuFocus.requestFocus() } }

    Box(Modifier.fillMaxSize().clipToBounds()) {
        // Moved in the draw phase: laying the lists out again on every frame would stutter on a TV.
        Box(
            Modifier
                .fillMaxSize()
                .padding(start = RailWidth)
                .graphicsLayer { translationX = (width.value - RailWidth).toPx() },
        ) { content() }

        val colors = MaterialTheme.colorScheme
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .width(width.value)
                .background(colors.surfaceVariant.copy(alpha = 0.5f).compositeOver(colors.surface))
                .onFocusChanged { open = it.hasFocus }
                .onBackKey { backDispatcher?.onBackPressed() } // leaves the app
                .onKeyPress(Key.DirectionRight) { enterContent() }
                .focusProperties {
                    // Always arrive on the current screen's item, not the one level with the row.
                    enter = { if (it == FocusDirection.Left) menuFocus else FocusRequester.Default }
                }
                .keepsVerticalFocus()
                .padding(horizontal = 8.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                Modifier.height(32.dp).padding(horizontal = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                Logo(size = 22.dp)
                if (open) Text("OnAir TV", style = MaterialTheme.typography.titleMedium, maxLines = 1)
            }
            Spacer(Modifier.weight(1f))
            Section.entries.forEach { item ->
                MenuItem(
                    label = item.label,
                    icon = item.icon,
                    selected = item == section,
                    open = open,
                    onClick = { if (item == section) enterContent() else onSection(item) },
                    modifier = if (item == section) Modifier.focusRequester(menuFocus) else Modifier,
                )
            }
            if (gridView != null) MenuItem(
                // Named after what it switches to.
                label = if (gridView) "List view" else "Grid view",
                icon = if (gridView) ListIcon else GridIcon,
                selected = false,
                open = open,
                onClick = { onGridView(!gridView) },
            )
            MenuItem(
                label = "Theme",
                icon = ThemeIcon,
                selected = false,
                open = open,
                onClick = onTheme,
                modifier = Modifier.focusRequester(themeFocus),
            )
            if (update != null) MenuItem(
                label = update.label,
                icon = UpdateIcon,
                selected = false,
                open = open,
                onClick = onUpdate,
            )
            Spacer(Modifier.weight(1.3f))
        }
    }
}

@Composable
private fun MenuItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    open: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    CompactRow(
        onClick = onClick,
        selected = selected,
        modifier = modifier.fillMaxWidth().height(36.dp),
    ) {
        Icon(icon, contentDescription = label, modifier = Modifier.size(18.dp))
        if (open) Text(label, style = MaterialTheme.typography.titleSmall, maxLines = 1)
    }
}

private val UpdateState.label: String
    get() = when (step) {
        UpdateStep.Available -> "Update to v$version"
        is UpdateStep.Downloading -> "Updating… ${step.percent}%"
        UpdateStep.Installing -> "Installing…"
        is UpdateStep.Failed -> "Retry update"
    }

private val Section.label: String
    get() = when (this) {
        Section.Search -> "Search"
        Section.Tv -> "TV"
        Section.Playlists -> "Playlists"
    }

private val Section.icon: ImageVector
    get() = when (this) {
        Section.Search -> SearchIcon
        Section.Tv -> TvIcon
        Section.Playlists -> PlaylistsIcon
    }

internal val SearchIcon = strokeIcon("Search", "M4,11 a7,7 0 1,0 14,0 a7,7 0 1,0 -14,0 M16.5,16.5 L21,21")
private val TvIcon = strokeIcon("TV", "M5,5 H19 A2,2 0 0 1 21,7 V15 A2,2 0 0 1 19,17 H5 A2,2 0 0 1 3,15 V7 A2,2 0 0 1 5,5 Z M8,21 H16")
private val PlaylistsIcon = strokeIcon("Playlists", "M4,6 H20 M4,12 H20 M4,18 H13")
private val GridIcon = strokeIcon("Grid", "M4,4 H10 V10 H4 Z M14,4 H20 V10 H14 Z M4,14 H10 V20 H4 Z M14,14 H20 V20 H14 Z")
private val ListIcon = strokeIcon("List", "M4,6 H4.01 M9,6 H20 M4,12 H4.01 M9,12 H20 M4,18 H4.01 M9,18 H20")
private val ThemeIcon = strokeIcon("Theme", "M3,12 a9,9 0 1,0 18,0 a9,9 0 1,0 -18,0 M12,3 V21 M12,8 L19,6.5 M12,13 H21 M12,18 L18,18.5")
private val UpdateIcon = strokeIcon("Update", "M12,4 V15 M7,10.5 L12,15.5 L17,10.5 M5,20 H19")

/** Drawn here rather than taken from material-icons, which isn't a dependency. */
private fun strokeIcon(name: String, path: String): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
        pathData = addPathNodes(path),
        stroke = SolidColor(Color.Black), // Icon tints it
        strokeLineWidth = 1.8f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    ).build()
