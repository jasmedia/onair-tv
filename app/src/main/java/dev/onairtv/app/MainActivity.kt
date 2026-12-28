package dev.onairtv.app

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.Surface
import dev.onairtv.app.data.Channel
import dev.onairtv.app.data.SavedPlaylist
import dev.onairtv.app.ui.AppTheme
import dev.onairtv.app.ui.ChannelsScreen
import dev.onairtv.app.ui.EpgSource
import dev.onairtv.app.ui.ErrorScreen
import dev.onairtv.app.ui.LinePrefetch
import dev.onairtv.app.ui.LoadingScreen
import dev.onairtv.app.ui.OnAirTheme
import dev.onairtv.app.ui.PlayerScreen
import dev.onairtv.app.ui.PlayerTheme
import dev.onairtv.app.ui.PlaylistsScreen
import dev.onairtv.app.ui.SearchScreen
import dev.onairtv.app.ui.Section
import dev.onairtv.app.ui.SetupScreen
import dev.onairtv.app.ui.SideMenuScaffold
import dev.onairtv.app.ui.ThemePicker
import dev.onairtv.app.ui.recentChannels
import dev.onairtv.app.ui.rememberEpgClock
import dev.onairtv.app.ui.rememberTvPlayer
import dev.onairtv.app.ui.visibleChannels

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The launch screen has done its job; don't keep drawing its logo behind the app.
        window.setBackgroundDrawableResource(R.color.logo_background)
        setContent {
            val vm: MainViewModel = viewModel()
            val theme by vm.theme.collectAsStateWithLifecycle()
            // The theme focused in the picker, shown until one is kept or the picker is closed.
            var preview by remember { mutableStateOf<AppTheme?>(null) }
            OnAirTheme(preview ?: theme) {
                Surface(modifier = Modifier.fillMaxSize(), shape = RectangleShape) {
                    OnAirTvApp(vm, onPreviewTheme = { preview = it })
                }
            }
        }
    }
}

/** The list being zapped through and the position within it. */
private data class Playback(
    val channels: List<Channel>,
    val position: Int,
    /** The group [channels] came from, or null for search results. */
    val group: String?,
)

@OptIn(ExperimentalFoundationApi::class)
private fun channelGridState() = LazyGridState(prefetchStrategy = LinePrefetch())

@Composable
private fun OnAirTvApp(vm: MainViewModel, onPreviewTheme: (AppTheme?) -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val recents by vm.recents.collectAsStateWithLifecycle()

    // No `by` and no read of clock.value here: a tick must recompose the rows showing a programme,
    // not this whole tree.
    val guide by vm.guide.collectAsStateWithLifecycle()
    val clock = rememberEpgClock()
    val epg = remember(guide, clock) { EpgSource(guide, clock) }

    val playlists by vm.playlists.collectAsStateWithLifecycle()
    val activeUrl by vm.activeUrl.collectAsStateWithLifecycle()

    val update by vm.update.collectAsStateWithLifecycle()
    LifecycleStartEffect(vm) {
        vm.onAppShown()
        onStopOrDispose { }
    }
    val context = LocalContext.current
    val updateError = (update?.step as? UpdateStep.Failed)?.message
    LaunchedEffect(updateError) {
        if (updateError != null) {
            Toast.makeText(context, "Couldn't update: $updateError", Toast.LENGTH_LONG).show()
        }
    }

    var section by rememberSaveable { mutableStateOf(Section.Tv) }
    val theme by vm.theme.collectAsStateWithLifecycle()
    var showThemes by remember { mutableStateOf(false) }
    val menuFocus = remember { FocusRequester() }
    val themeFocus = remember { FocusRequester() }
    val contentFocus = remember { FocusRequester() }
    var showSetup by rememberSaveable { mutableStateOf(false) }
    // Non-null when the setup screen is editing an existing playlist rather than adding one.
    var editPlaylist by remember { mutableStateOf<SavedPlaylist?>(null) }
    var selectedGroup by rememberSaveable { mutableStateOf(ALL_CHANNELS) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var playback by remember { mutableStateOf<Playback?>(null) }
    var focusUrl by remember { mutableStateOf(vm.lastChannelUrl) }
    val gridView by vm.gridView.collectAsStateWithLifecycle()
    // Replaced on playlist switch, so the new list doesn't open at the old scroll position.
    var channelListState by remember { mutableStateOf(LazyListState()) }
    var channelGridState by remember { mutableStateOf(channelGridState()) }

    // Called when a different playlist becomes current: browsing starts over.
    val resetBrowsing = {
        selectedGroup = ALL_CHANNELS
        searchQuery = ""
        channelListState = LazyListState()
        channelGridState = channelGridState()
    }
    val onPlaylistOpened = {
        showSetup = false
        editPlaylist = null
        section = Section.Tv
        resetBrowsing()
    }

    val showSection = { next: Section ->
        searchQuery = ""
        section = next
    }

    val s = state
    val ready = s as? PlaylistState.Ready
    val current = playback

    // One player for the preview and the full screen. The other screens let go of the stream, so a
    // channel is never heard without being seen.
    val tv = rememberTvPlayer()
    val showsVideo = ready != null && !showSetup && (current != null || section == Section.Tv)
    LaunchedEffect(showsVideo) { if (!showsVideo) tv.stop() }

    when {
        s is PlaylistState.NotConfigured || showSetup -> SetupScreen(
            onSubmit = { url, name, epgUrl ->
                vm.addPlaylist(url, name, epgUrl)
                onPlaylistOpened()
            },
            onCancel = if (s is PlaylistState.NotConfigured) null else {
                { showSetup = false; editPlaylist = null }
            },
            initial = editPlaylist,
        )

        ready != null && current != null -> PlayerTheme {
            PlayerScreen(
                tv = tv,
                channels = current.channels,
                position = current.position,
                group = current.group,
                groups = ready.groups,
                channelsIn = { visibleChannels(ready, it, favorites, "", recents) },
                recents = remember(ready, recents) { recentChannels(ready.channels, recents) },
                onPlay = { list, position, group -> playback = Playback(list, position, group) },
                onChannelWatched = vm::markWatched,
                onPositionChange = { playback = current.copy(position = it) },
                onChannelStarted = { channel ->
                    vm.rememberChannel(channel)
                    focusUrl = channel.url
                },
                favorites = favorites,
                onToggleFavorite = vm::toggleFavorite,
                epg = epg,
                onExit = { playback = null },
            )
        }

        // Playlists stay reachable while one is loading, or has failed to.
        ready != null || section == Section.Playlists -> Box(Modifier.fillMaxSize()) {
            SideMenuScaffold(
                section = section,
                onSection = showSection,
                onTheme = { showThemes = true },
                gridView = gridView.takeIf { section == Section.Tv },
                onGridView = vm::setGridView,
                update = update,
                onUpdate = vm::installUpdate,
                contentFocus = contentFocus,
                themeFocus = themeFocus,
                menuFocus = menuFocus,
            ) {
                when {
                    ready == null || section == Section.Playlists -> PlaylistsScreen(
                        playlists = playlists,
                        activeUrl = activeUrl,
                        onSelect = { playlist ->
                            if (playlist.url != activeUrl) vm.selectPlaylist(playlist)
                            onPlaylistOpened()
                        },
                        onEditEpg = { playlist ->
                            editPlaylist = playlist
                            showSetup = true
                        },
                        onRemove = { playlist ->
                            if (playlist.url == activeUrl) resetBrowsing()
                            vm.removePlaylist(playlist)
                        },
                        onAdd = { editPlaylist = null; showSetup = true },
                        contentFocus = contentFocus,
                        onBack = { showSection(Section.Tv) },
                    )

                    section == Section.Search -> SearchScreen(
                        channels = ready.channels,
                        query = searchQuery,
                        onQueryChange = { searchQuery = it },
                        favorites = favorites,
                        onToggleFavorite = vm::toggleFavorite,
                        epg = epg,
                        focusUrl = focusUrl,
                        contentFocus = contentFocus,
                        menuFocus = menuFocus,
                        onPlay = { list, position -> playback = Playback(list, position, null) },
                        onPlayProgramme = { channel ->
                            val position = ready.channels.indexOf(channel)
                            if (position >= 0) {
                                playback = Playback(ready.channels, position, ALL_CHANNELS)
                            }
                        },
                        onBack = { showSection(Section.Tv) },
                    )

                    else -> ChannelsScreen(
                        state = ready,
                        selectedGroup = selectedGroup,
                        onGroupSelected = { selectedGroup = it },
                        favorites = favorites,
                        onToggleFavorite = vm::toggleFavorite,
                        recents = recents,
                        playlists = playlists,
                        activeUrl = activeUrl,
                        onPlaylistSelected = { playlist ->
                            vm.selectPlaylist(playlist)
                            onPlaylistOpened()
                        },
                        epg = epg,
                        tv = tv,
                        gridView = gridView,
                        listState = channelListState,
                        gridState = channelGridState,
                        focusUrl = focusUrl,
                        contentFocus = contentFocus,
                        menuFocus = menuFocus,
                        onPlay = { list, position ->
                            val group = selectedGroup.takeIf { it in ready.groups } ?: ALL_CHANNELS
                            playback = Playback(list, position, group)
                        },
                    )
                }
            }
            if (showThemes) {
                val close = {
                    // Before the panel goes: a removed row would drop focus anywhere.
                    runCatching { themeFocus.requestFocus() }
                    showThemes = false
                    onPreviewTheme(null)
                }
                ThemePicker(
                    current = theme,
                    onPreview = onPreviewTheme,
                    onSelect = { vm.setTheme(it); close() },
                    onDismiss = { close() },
                    modifier = Modifier.align(Alignment.CenterEnd),
                )
            }
        }

        s is PlaylistState.Failed -> ErrorScreen(
            message = s.message,
            onRetry = vm::retry,
            onChangePlaylist = { section = Section.Playlists },
        )

        else -> LoadingScreen()
    }
}
