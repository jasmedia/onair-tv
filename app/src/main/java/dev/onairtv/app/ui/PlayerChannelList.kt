package dev.onairtv.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.onairtv.app.data.Channel
import kotlinx.coroutines.delay

/**
 * The channel list over the video. It opens on the list being zapped through, focused on the
 * channel playing. ◀ goes to the groups, where OK lists another group; ◀ again, or Back, closes it,
 * as do 10 s without a key press.
 *
 * [group] is null when playing search results, which aren't a group.
 */
@Composable
internal fun PlayerChannelList(
    channels: List<Channel>,
    position: Int,
    group: String?,
    groups: List<String>,
    channelsIn: (group: String) -> List<Channel>,
    favorites: Set<String>,
    epg: EpgSource,
    onSelect: (channels: List<Channel>, position: Int, group: String?) -> Unit,
    onToggleFavorite: (Channel) -> Unit,
    onDismiss: () -> Unit,
) {
    // The group being looked at. The channel keeps playing from its own list until one is picked.
    var shownGroup by remember { mutableStateOf(group) }
    var shown by remember { mutableStateOf(channels) }
    val playing = channels.getOrNull(position)
    val start = if (shown === channels) position
    else shown.indexOfFirst { it.url == playing?.url }.coerceAtLeast(0)

    val listState = remember(shown) { LazyListState((start - 3).coerceAtLeast(0)) }
    val groupState = rememberLazyListState((groups.indexOf(group) - 3).coerceAtLeast(0))
    val rowFocus = remember { FocusRequester() }
    val groupFocus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    var keyNonce by remember { mutableIntStateOf(0) }

    LaunchedEffect(shown) {
        delay(50) // let the row compose before focusing it
        runCatching { rowFocus.requestFocus() }
    }
    LaunchedEffect(keyNonce) {
        delay(PANEL_TIMEOUT_MS)
        onDismiss()
    }

    Row(
        Modifier
            .fillMaxHeight()
            .onPreviewKeyEvent { event ->
                keyNonce++
                // Not a BackHandler: Compose spends Back on moving focus out of the focused row, so
                // the back dispatcher would never see it.
                if (event.key != Key.Back) return@onPreviewKeyEvent false
                if (event.type == KeyEventType.KeyUp) onDismiss()
                true
            },
    ) {
        LazyColumn(
            state = groupState,
            modifier = Modifier
                .fillMaxHeight()
                .width(200.dp)
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.97f))
                .onPreviewKeyEvent { event ->
                    when (event.key) {
                        // Not on repeats: holding ◀ to reach the groups must not also close the list.
                        Key.DirectionLeft -> {
                            if (event.type == KeyEventType.KeyDown &&
                                event.nativeKeyEvent.repeatCount == 0
                            ) onDismiss()
                            true
                        }
                        Key.DirectionRight -> {
                            if (event.type == KeyEventType.KeyDown) {
                                focusManager.moveTo(rowFocus, FocusDirection.Right)
                            }
                            true
                        }
                        else -> false
                    }
                },
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            items(groups, key = { it }) { g ->
                ListItem(
                    selected = g == shownGroup,
                    onClick = {
                        if (g == shownGroup) {
                            focusManager.moveTo(rowFocus, FocusDirection.Right)
                        } else {
                            shownGroup = g
                            shown = channelsIn(g)
                        }
                    },
                    colors = themedListItemColors(),
                    modifier = if (g == (shownGroup ?: groups.first())) {
                        Modifier.focusRequester(groupFocus)
                    } else Modifier,
                    headlineContent = { Text(g, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
        }

        Column(
            Modifier
                .fillMaxHeight()
                .width(400.dp)
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f))
                .padding(start = 12.dp, end = 12.dp, top = 24.dp)
                .onPreviewKeyEvent { event ->
                    if (event.key != Key.DirectionLeft) return@onPreviewKeyEvent false
                    // Not on repeats: holding ◀ to open the list shouldn't run on into the groups.
                    if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
                        focusManager.moveTo(groupFocus, FocusDirection.Left)
                    }
                    true
                },
        ) {
            Text(
                "${shownGroup ?: "Search results"} · ${shown.size}",
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 16.dp, bottom = 8.dp),
            )
            if (shown.isEmpty()) {
                Text(
                    emptyGroupMessage(shownGroup),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp),
                )
            }
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                itemsIndexed(shown, key = { _, ch -> ch.index }) { index, ch ->
                    ChannelRow(
                        channel = ch,
                        number = index + 1,
                        isFavorite = ch.url in favorites,
                        epg = epg,
                        onClick = { onSelect(shown, index, shownGroup) },
                        onLongClick = { onToggleFavorite(ch) },
                        modifier = if (index == start) Modifier.focusRequester(rowFocus) else Modifier,
                    )
                }
            }
        }
    }
}

/** Focuses [target], or whatever is nearest in [direction] when it's scrolled out of sight. */
private fun androidx.compose.ui.focus.FocusManager.moveTo(
    target: FocusRequester,
    direction: FocusDirection,
) {
    runCatching { target.requestFocus() }.onFailure { moveFocus(direction) }
}
