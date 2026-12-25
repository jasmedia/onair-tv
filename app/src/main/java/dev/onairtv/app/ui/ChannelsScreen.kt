package dev.onairtv.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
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
import coil.compose.AsyncImage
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

/** The groups (and the other playlists) on the left, and the chosen group's channels. */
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
    listState: LazyListState,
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

    // Which row should get focus when this screen appears: the last watched channel, else the first.
    val initialFocusIndex = remember(visible) {
        visible.indexOfFirst { it.url == focusUrl }.takeIf { it >= 0 } ?: 0
    }
    val initialFocus = remember { FocusRequester() }
    val groupState = rememberLazyListState(
        (state.groups.indexOf(group) - 3).coerceAtLeast(0),
    )

    LaunchedEffect(Unit) {
        if (visible.isNotEmpty()) {
            val onScreen = listState.layoutInfo.visibleItemsInfo.any { it.index == initialFocusIndex }
            if (!onScreen) listState.scrollToItem((initialFocusIndex - 3).coerceAtLeast(0))
        }
        delay(50) // let the row compose before focusing it
        runCatching { (if (visible.isEmpty()) contentFocus else initialFocus).requestFocus() }
    }

    Row(Modifier.fillMaxSize().onBackKey { runCatching { menuFocus.requestFocus() } }) {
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
                            scope.launch { listState.scrollToItem(0) }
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

        Column(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(start = 6.dp, end = 24.dp, top = 24.dp)
                .onKeyPress(Key.DirectionLeft) {
                    focusManager.moveTo(contentFocus, FocusDirection.Left)
                }
                .keepsVerticalFocus(),
        ) {
            Row(
                Modifier.padding(start = 11.dp, end = 11.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    group,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Clock(epg)
            }
            if (visible.isEmpty()) {
                Text(
                    emptyGroupMessage(group),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 11.dp),
                )
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                itemsIndexed(visible, key = { _, ch -> ch.index }) { position, channel ->
                    CompactChannelRow(
                        channel = channel,
                        number = position + 1,
                        isFavorite = channel.url in favorites,
                        epg = epg,
                        onClick = { onPlay(visible, position) },
                        onLongClick = { onToggleFavorite(channel) },
                        modifier = if (position == initialFocusIndex) {
                            Modifier.focusRequester(initialFocus)
                        } else Modifier,
                    )
                }
            }
        }
    }
}

/** On its own so that a tick redraws just this. */
@Composable
private fun Clock(epg: EpgSource) {
    Text(
        formatClock(epg.clock.value),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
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
internal fun ChannelLogo(channel: Channel, width: Dp = 72.dp, height: Dp = 40.dp) {
    Box(
        modifier = Modifier
            .size(width, height)
            .clip(RoundedCornerShape(6.dp))
            .background(LogoTile),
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
