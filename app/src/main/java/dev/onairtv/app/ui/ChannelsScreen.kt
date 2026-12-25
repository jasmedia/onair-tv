package dev.onairtv.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ListItem
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.LocalTextStyle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.onairtv.app.ALL_CHANNELS
import dev.onairtv.app.FAVORITES
import dev.onairtv.app.PlaylistState
import dev.onairtv.app.RECENT
import dev.onairtv.app.data.Channel
import dev.onairtv.app.data.ChannelSearch
import dev.onairtv.app.data.SavedPlaylist
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The channels the list shows. A non-blank query searches the whole playlist, whichever group is
 * selected; a group that's no longer in the playlist falls back to [ALL_CHANNELS].
 */
internal fun visibleChannels(
    state: PlaylistState.Ready,
    selectedGroup: String,
    favorites: Set<String>,
    query: String,
    recents: List<String> = emptyList(),
): List<Channel> {
    val group = if (selectedGroup in state.groups) selectedGroup else ALL_CHANNELS
    return when {
        query.isNotBlank() -> ChannelSearch.filter(state.channels, query)
        group == ALL_CHANNELS -> state.channels
        group == FAVORITES -> state.channels.filter { it.url in favorites }
        group == RECENT -> recentChannels(state.channels, recents)
        else -> state.channels.filter { group in it.groups }
    }
}

/** The channels of [recents] (stream URLs) that are in this playlist, in that order. */
internal fun recentChannels(channels: List<Channel>, recents: List<String>): List<Channel> {
    val wanted = recents.toSet()
    val byUrl = channels.filter { it.url in wanted }.associateBy { it.url }
    return recents.mapNotNull { byUrl[it] }
}

/** What to say for a group with no channels; null is a search. */
internal fun emptyGroupMessage(group: String?): String = when (group) {
    FAVORITES -> "No favorites yet. Hold OK on a channel to add it."
    RECENT -> "Channels you watch will show up here."
    else -> "No channels in this group"
}

/** How many channels each of the playlist's groups shows, for the numbers beside them. */
internal fun groupCounts(
    state: PlaylistState.Ready,
    favorites: Set<String>,
    recents: List<String>,
): Map<String, Int> {
    val counts = HashMap<String, Int>()
    state.channels.forEach { ch -> ch.groups.distinct().forEach { counts[it] = (counts[it] ?: 0) + 1 } }
    counts[ALL_CHANNELS] = state.channels.size
    counts[FAVORITES] = state.channels.count { it.url in favorites }
    counts[RECENT] = recentChannels(state.channels, recents).size
    return counts
}

/** The groups (and the other playlists) on the left, and the chosen group's channels in the guide. */
@Composable
internal fun ChannelsScreen(
    state: PlaylistState.Ready,
    selectedGroup: String,
    onGroupSelected: (String) -> Unit,
    favorites: Set<String>,
    onToggleFavorite: (Channel) -> Unit,
    recents: List<String>,
    playlists: List<SavedPlaylist>,
    activeUrl: String?,
    onPlaylistSelected: (SavedPlaylist) -> Unit,
    epg: EpgSource,
    tv: TvPlayer,
    gridView: Boolean,
    listState: LazyListState,
    gridState: LazyGridState,
    focusUrl: String?,
    contentFocus: FocusRequester,
    menuFocus: FocusRequester,
    onPlay: (channels: List<Channel>, position: Int) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val group = if (selectedGroup in state.groups) selectedGroup else ALL_CHANNELS

    val visible = remember(state, group, favorites, recents) {
        visibleChannels(state, group, favorites, "", recents)
    }
    val counts = remember(state, favorites, recents) { groupCounts(state, favorites, recents) }

    // Opens on the last watched channel, else the first.
    val focus = remember {
        GuideFocus(visible.indexOfFirst { it.url == focusUrl }.coerceAtLeast(0))
    }
    val gridFocus = remember { FocusRequester() }
    val playing = remember(state, focusUrl) { state.channels.firstOrNull { it.url == focusUrl } }
    val groupState = rememberLazyListState(
        (state.groups.indexOf(group) - 3).coerceAtLeast(0),
    )

    // Also when the view is switched, since each has its own scroll position.
    LaunchedEffect(gridView) {
        if (gridView) {
            val line = focus.row / GRID_COLUMNS
            val lines = gridState.layoutInfo.visibleItemsInfo.map { it.row }.distinct()
            if (line !in lines.drop(1).dropLast(1)) {
                gridState.scrollToItem((line - 1).coerceAtLeast(0) * GRID_COLUMNS)
            }
        } else {
            val onScreen = listState.layoutInfo.visibleItemsInfo.drop(1).dropLast(1).any { it.index == focus.row }
            if (!onScreen) listState.scrollToItem((focus.row - 3).coerceAtLeast(0))
        }
    }
    LaunchedEffect(Unit) {
        delay(50) // let the grid compose before focusing it
        if (visible.isNotEmpty()) runCatching { gridFocus.requestFocus() }
    }
    // There's no grid to focus in an empty group, e.g. after its last favorite was removed.
    LaunchedEffect(visible.isEmpty()) {
        if (visible.isEmpty()) runCatching { contentFocus.requestFocus() }
    }

    // Back returns to what's on now before it leaves for the menu.
    val onBack = {
        if (focus.time != null) focus.backToNow() else runCatching { menuFocus.requestFocus() }
        Unit
    }
    Row(Modifier.fillMaxSize().onBackKey(onBack)) {
        // Groups (select with OK; moving focus alone doesn't switch groups).
        LazyColumn(
            state = groupState,
            modifier = Modifier.width(192.dp).fillMaxHeight().keepsVerticalFocus(),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            val current = playlists.firstOrNull { it.url == activeUrl }
            if (current != null) item(key = "current playlist") {
                Text(
                    current.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 11.dp, end = 11.dp, bottom = 8.dp),
                )
            }
            items(state.groups, key = { "group $it" }) { g ->
                CompactRow(
                    selected = g == group,
                    onClick = {
                        if (g != group) {
                            onGroupSelected(g)
                            focus.row = 0
                            focus.backToNow()
                            scope.launch { if (gridView) gridState.scrollToItem(0) else listState.scrollToItem(0) }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp)
                        .then(if (g == group) Modifier.focusRequester(contentFocus) else Modifier),
                ) {
                    Text(
                        g,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        "${counts[g] ?: 0}",
                        style = MaterialTheme.typography.bodySmall,
                        color = LocalContentColor.current.copy(alpha = 0.72f),
                    )
                }
            }
            val others = playlists.filter { it.url != activeUrl }
            if (others.isNotEmpty()) {
                item(key = "other playlists") {
                    Text(
                        "Other playlists",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 11.dp, top = 14.dp, bottom = 4.dp),
                    )
                }
                items(others, key = { "playlist ${it.url}" }) { playlist ->
                    CompactRow(
                        onClick = { onPlaylistSelected(playlist) },
                        modifier = Modifier.fillMaxWidth().height(34.dp),
                    ) {
                        Text(
                            playlist.name,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        GuidePane(
            channels = visible,
            group = group,
            focus = focus,
            gridView = gridView,
            listState = listState,
            gridState = gridState,
            favorites = favorites,
            onToggleFavorite = onToggleFavorite,
            epg = epg,
            tv = tv,
            playing = playing,
            onPlay = { onPlay(visible, it) },
            onLeave = {
                focus.backToNow()
                focusManager.moveTo(contentFocus, FocusDirection.Left)
            },
            gridModifier = Modifier.focusRequester(gridFocus),
            modifier = Modifier.weight(1f).fillMaxHeight().padding(start = 6.dp),
        )
    }
}

/** The two-line row of the channel list over the video. */
@Composable
internal fun ChannelRow(
    channel: Channel,
    number: Int,
    isFavorite: Boolean,
    epg: EpgSource,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ListItem(
        selected = false,
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier,
        leadingContent = { ChannelLogo(channel) },
        headlineContent = {
            ChannelTitle(channel, isFavorite, LocalTextStyle.current, prefix = "$number  ")
        },
        supportingContent = {
            // The guide wins this slot when there is any: the selected group is already in the
            // screen header, so repeating it on every row says little.
            NowNextSupporting(
                nowNext = rememberNowNext(epg, channel),
                at = epg.clock.value,
                fallback = channel.groups.joinToString(" · "),
            )
        },
    )
}

/** The channel's logo, or its initials, on a dark tile. */
@Composable
internal fun ChannelLogo(channel: Channel, width: Dp = 72.dp, height: Dp = 40.dp) =
    ChannelLogo(channel, Modifier.size(width, height))

@Composable
internal fun ChannelLogo(channel: Channel, modifier: Modifier) {
    Box(
        modifier = modifier
            // Not clipped, which is slow to draw: the padding keeps the logo clear of the corners.
            .background(LogoTile, RoundedCornerShape(6.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (channel.logo != null) {
            AsyncImage(
                model = channel.logo,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(4.dp),
            )
        } else {
            Text(
                channel.name.take(2).uppercase(),
                style = MaterialTheme.typography.labelLarge,
                color = OnLogoTile,
            )
        }
    }
}
