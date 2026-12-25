package dev.onairtv.app.ui

import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.onairtv.app.ALL_CHANNELS
import dev.onairtv.app.R
import dev.onairtv.app.data.Channel
import dev.onairtv.app.data.DEFAULT_USER_AGENT
import kotlinx.coroutines.delay

/** How long to wait for another digit before switching to the typed channel number. */
private const val DIAL_TIMEOUT_MS = 2_000L

/** How long a panel over the video stays open without a key press. */
internal const val PANEL_TIMEOUT_MS = 10_000L

/** How long a channel has to play before it counts as watched, rather than zapped past. */
private const val WATCHED_AFTER_MS = 5_000L

internal enum class PlayerStatus { Loading, Playing, Failed }

/** What's open over the video. While it isn't [None], the panel owns the D-pad. */
private enum class Panel { None, Bar, Channels, Options }

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    channels: List<Channel>,
    position: Int,
    group: String?,
    groups: List<String>,
    channelsIn: (group: String) -> List<Channel>,
    recents: List<Channel>,
    onPlay: (channels: List<Channel>, position: Int, group: String?) -> Unit,
    onPositionChange: (Int) -> Unit,
    onChannelWatched: (Channel) -> Unit,
    onChannelStarted: (Channel) -> Unit,
    favorites: Set<String>,
    onToggleFavorite: (Channel) -> Unit,
    epg: EpgSource,
    onExit: () -> Unit,
) {
    val context = LocalContext.current
    val channel = channels[position.coerceIn(channels.indices)]

    val player = remember {
        ExoPlayer.Builder(context).build().apply { playWhenReady = true }
    }
    DisposableEffect(player) { onDispose { player.release() } }

    var status by remember { mutableStateOf(PlayerStatus.Loading) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var triedAsHls by remember { mutableStateOf(false) }
    var overlayNonce by remember { mutableIntStateOf(0) }
    var showOverlay by remember { mutableStateOf(true) }
    var panel by remember { mutableStateOf(Panel.None) }
    var pictureSize by remember { mutableStateOf(PictureSize.Fit) }
    var tracks by remember { mutableStateOf(Tracks.EMPTY) }
    var trackParameters by remember { mutableStateOf(player.trackSelectionParameters) }
    var videoFormat by remember { mutableStateOf<Format?>(null) }
    // Set on an OK key-down that started here, so its key-up opens the bar (unless it became a hold).
    var okPending by remember { mutableStateOf(false) }
    // Channel number being typed with the remote's number keys; empty when none is.
    var dialed by remember { mutableStateOf("") }

    val currentChannel by rememberUpdatedState(channel)
    val onStarted by rememberUpdatedState(onChannelStarted)
    val onWatched by rememberUpdatedState(onChannelWatched)

    // Player events: track state and retry extension-less URLs as HLS once.
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onTracksChanged(newTracks: Tracks) {
                tracks = newTracks
            }

            override fun onTrackSelectionParametersChanged(parameters: TrackSelectionParameters) {
                trackParameters = parameters
            }

            override fun onPlaybackStateChanged(state: Int) {
                when (state) {
                    Player.STATE_BUFFERING -> if (status != PlayerStatus.Failed) status = PlayerStatus.Loading
                    Player.STATE_READY -> status = PlayerStatus.Playing
                    else -> Unit
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val ch = currentChannel
                if (!triedAsHls && !isHlsUrl(ch.url)) {
                    triedAsHls = true
                    player.playChannel(ch, forceHls = true)
                } else {
                    status = PlayerStatus.Failed
                    errorText = error.errorCodeName
                    showOverlay = true
                }
            }
        }
        // Unlike the track list, this also reports each switch between qualities on Auto.
        val formats = object : AnalyticsListener {
            override fun onVideoInputFormatChanged(
                eventTime: AnalyticsListener.EventTime,
                format: Format,
                decoderReuseEvaluation: DecoderReuseEvaluation?,
            ) {
                videoFormat = format
            }
        }
        player.addListener(listener)
        player.addAnalyticsListener(formats)
        onDispose {
            player.removeListener(listener)
            player.removeAnalyticsListener(formats)
        }
    }

    fun selectTrack(choice: TrackChoice) {
        player.trackSelectionParameters =
            player.trackSelectionParameters.buildUpon().apply(choice.apply).build()
    }

    // Start the channel after a short pause, so rapid zapping doesn't load every stream on the way.
    LaunchedEffect(channel) {
        status = PlayerStatus.Loading
        errorText = null
        triedAsHls = false
        videoFormat = null
        delay(300)
        // A quality or language picked for the last channel means nothing on this one.
        player.trackSelectionParameters =
            player.trackSelectionParameters.buildUpon().clearOverrides().build()
        player.playChannel(channel, forceHls = false)
        onStarted(channel)
    }

    val playing = status == PlayerStatus.Playing
    LaunchedEffect(channel, playing) {
        if (!playing) return@LaunchedEffect
        delay(WATCHED_AFTER_MS)
        onWatched(channel)
    }

    // Show the bar on every switch (or Info press), hide it after 4 s unless failed.
    LaunchedEffect(channel, overlayNonce) {
        showOverlay = true
        delay(4000)
        if (status != PlayerStatus.Failed) showOverlay = false
    }

    // Pause when the app goes to the background (Home button), resume when it returns.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, player) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> player.pause()
                Lifecycle.Event.ON_START -> player.play()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    BackHandler(onBack = onExit)
    // Declared after the exit handler, so it wins: Back drops a half-typed number first.
    BackHandler(enabled = dialed.isNotEmpty()) { dialed = "" }

    val keyFocus = remember { FocusRequester() }
    // A panel takes focus while open; give it back to the player when it closes.
    LaunchedEffect(panel) {
        if (panel == Panel.None) runCatching { keyFocus.requestFocus() }
    }

    fun zap(delta: Int) {
        if (channels.isEmpty()) return
        onPositionChange(zapPosition(position, delta, channels.size))
    }

    /** Ends number entry, switching to the typed channel if there is one. */
    fun commitDial() {
        val target = dialedPosition(dialed, channels.size)
        dialed = ""
        if (target == null) return
        if (target != position) onPositionChange(target) else overlayNonce++
    }

    // Switch at once when no more digits fit, else after a pause. A full-length number that isn't
    // in the list stays up for that pause too, so its "No channel" message can be read.
    LaunchedEffect(dialed) {
        if (dialed.isEmpty()) return@LaunchedEffect
        val complete = isDialComplete(dialed, channels.size)
        if (!complete || dialedPosition(dialed, channels.size) == null) delay(DIAL_TIMEOUT_MS)
        commitDial()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(keyFocus)
            .focusable()
            .onKeyEvent { event ->
                // Number keys work with a panel open too: they close it and start dialing.
                val digit = digitForKeyCode(event.nativeKeyEvent.keyCode)
                if (digit != null) {
                    if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
                        panel = Panel.None
                        dialed = dialDigit(dialed, digit, channels.size)
                    }
                    return@onKeyEvent true
                }
                // An open panel owns the D-pad (these events bubble up from it).
                if (panel != Panel.None) return@onKeyEvent false
                val isOk = event.key == Key.DirectionCenter || event.key == Key.Enter ||
                    event.key == Key.NumPadEnter
                // Press OK for the bar; hold it (first key repeat) to toggle the favorite.
                // The bar opens on key-up, so a hold never opens it.
                if (isOk && event.type == KeyEventType.KeyUp) {
                    if (okPending) panel = Panel.Bar
                    okPending = false
                    return@onKeyEvent true
                }
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                val repeat = event.nativeKeyEvent.repeatCount
                when (event.key) {
                    Key.DirectionUp, Key.ChannelDown -> { dialed = ""; zap(-1); true }
                    Key.DirectionDown, Key.ChannelUp -> { dialed = ""; zap(+1); true }
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                        // While a number is being typed, OK confirms it and does nothing else.
                        if (repeat == 0) {
                            okPending = dialed.isEmpty()
                            if (!okPending) commitDial()
                        }
                        if (repeat == 1 && okPending) {
                            okPending = false
                            onToggleFavorite(channel)
                            overlayNonce++
                        }
                        true
                    }
                    // Not on repeats, so a press that closed a panel can't open the next one.
                    Key.DirectionLeft -> {
                        if (repeat == 0) { dialed = ""; panel = Panel.Channels }
                        true
                    }
                    Key.DirectionRight, Key.Menu -> {
                        if (repeat == 0) { dialed = ""; panel = Panel.Options }
                        true
                    }
                    Key.Info -> {
                        overlayNonce++
                        true
                    }
                    else -> false
                }
            },
    ) {
        AndroidView(
            factory = { ctx ->
                (LayoutInflater.from(ctx).inflate(R.layout.player_view, null) as PlayerView).apply {
                    this.player = player
                    useController = false
                    keepScreenOn = true
                    isFocusable = false
                    descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                    setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
                }
            },
            update = { it.resizeMode = pictureSize.resizeMode },
            modifier = Modifier.fillMaxSize(),
        )

        val informing = showOverlay || status == PlayerStatus.Failed
        AnimatedVisibility(
            visible = panel == Panel.Bar || (panel == Panel.None && informing),
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            PlayerBar(
                channel = channel,
                number = position + 1,
                isFavorite = channel.url in favorites,
                status = status,
                errorText = errorText,
                badges = listOfNotNull(
                    videoFormat?.height?.takeIf { it > 0 }?.let { "${it}p" },
                    tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
                        ?.let { channelLabel(it.getTrackFormat(0).channelCount) },
                ),
                epg = epg,
                actions = if (panel != Panel.Bar) null else {
                    {
                        PlayerBarActions(
                            recents = recents.filter { it.url != channel.url }.take(BAR_RECENTS),
                            epg = epg,
                            onChannels = { panel = Panel.Channels },
                            onOptions = { panel = Panel.Options },
                            onRecent = { recent ->
                                panel = Panel.None
                                // Stay in the list being zapped through when the channel is in it.
                                val here = channels.indexOfFirst { it.url == recent.url }
                                if (here >= 0) {
                                    onPositionChange(here)
                                } else {
                                    val all = channelsIn(ALL_CHANNELS)
                                    val index = all.indexOfFirst { it.url == recent.url }
                                    if (index >= 0) onPlay(all, index, ALL_CHANNELS)
                                }
                            },
                            onZap = { delta -> panel = Panel.None; zap(delta) },
                            onDismiss = { panel = Panel.None; showOverlay = false },
                        )
                    }
                },
            )
        }

        AnimatedVisibility(
            visible = panel == Panel.Channels,
            enter = fadeIn() + slideInHorizontally { -it / 4 },
            exit = fadeOut() + slideOutHorizontally { -it / 4 },
            modifier = Modifier.align(Alignment.CenterStart),
        ) {
            PlayerChannelList(
                channels = channels,
                position = position,
                group = group,
                groups = groups,
                channelsIn = channelsIn,
                favorites = favorites,
                epg = epg,
                onSelect = { list, index, from ->
                    panel = Panel.None
                    onPlay(list, index, from)
                },
                onToggleFavorite = onToggleFavorite,
                onDismiss = { panel = Panel.None },
            )
        }

        AnimatedVisibility(
            visible = panel == Panel.Options,
            enter = fadeIn() + slideInHorizontally { it / 4 },
            exit = fadeOut() + slideOutHorizontally { it / 4 },
            modifier = Modifier.align(Alignment.CenterEnd),
        ) {
            fun trackOption(label: String, choices: List<TrackChoice>) =
                if (choices.isEmpty()) null
                else PlayerOption(
                    label,
                    choices.map { OptionChoice(it.label, it.selected) { selectTrack(it) } },
                )
            PlayerOptions(
                channel = channel,
                options = listOfNotNull(
                    trackOption("Audio", audioChoices(tracks)),
                    trackOption("Subtitles", subtitleChoices(tracks)),
                    trackOption(
                        "Video quality",
                        qualityChoices(tracks, trackParameters, videoFormat?.height?.takeIf { it > 0 }),
                    ),
                    PlayerOption(
                        "Picture size",
                        PictureSize.entries.map { size ->
                            OptionChoice(size.label, size == pictureSize) { pictureSize = size }
                        },
                    ),
                    PlayerOption(
                        if (channel.url in favorites) "Remove from favorites" else "Add to favorites",
                        onClick = { onToggleFavorite(channel) },
                    ),
                    PlayerOption(
                        "Reload channel",
                        onClick = {
                            panel = Panel.None
                            status = PlayerStatus.Loading
                            errorText = null
                            triedAsHls = false
                            overlayNonce++
                            player.playChannel(channel, forceHls = false)
                        },
                    ),
                ),
                details = videoFormat?.let(::streamDetails).orEmpty(),
                epg = epg,
                onDismiss = { panel = Panel.None },
            )
        }

        if (dialed.isNotEmpty()) {
            DialOverlay(
                dialed = dialed,
                channels = channels,
                modifier = Modifier.align(Alignment.TopEnd),
            )
        }
    }
}

/** The channel number being typed, with the name of the channel it would switch to. */
@Composable
private fun DialOverlay(dialed: String, channels: List<Channel>, modifier: Modifier = Modifier) {
    val match = dialedPosition(dialed, channels.size)?.let { channels[it] }
    Column(
        modifier = modifier
            .padding(32.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f))
            .padding(horizontal = 24.dp, vertical = 16.dp)
            .widthIn(max = 320.dp),
        horizontalAlignment = Alignment.End,
    ) {
        Text(dialed, style = MaterialTheme.typography.displayMedium, color = MaterialTheme.colorScheme.onSurface)
        val label = match?.name
            ?: if (isDialComplete(dialed, channels.size)) "No channel $dialed" else null
        if (label != null) {
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium,
                color = if (match != null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Builds a media source with the channel's own User-Agent / Referer and starts playback. */
@OptIn(UnstableApi::class)
private fun ExoPlayer.playChannel(channel: Channel, forceHls: Boolean) {
    val headers = buildMap {
        channel.referrer?.let { put("Referer", it) }
    }
    val dataSourceFactory = DefaultHttpDataSource.Factory()
        .setUserAgent(channel.userAgent ?: DEFAULT_USER_AGENT)
        .setAllowCrossProtocolRedirects(true)
        .setConnectTimeoutMs(10_000)
        .setReadTimeoutMs(15_000)
        .setDefaultRequestProperties(headers)

    val item = MediaItem.Builder()
        .setUri(channel.url)
        .apply {
            if (forceHls || isHlsUrl(channel.url)) {
                setMimeType(MimeTypes.APPLICATION_M3U8)
            }
        }
        .build()

    val source = DefaultMediaSourceFactory(dataSourceFactory).createMediaSource(item)
    setMediaSource(source)
    prepare()
    play()
}

/** The position [delta] channels away from [position], wrapping around both ends of the list. */
internal fun zapPosition(position: Int, delta: Int, size: Int): Int = (position + delta).mod(size)

/** The digit a number key (main row or numpad) types, or null for any other key. */
internal fun digitForKeyCode(keyCode: Int): Int? = when (keyCode) {
    in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> keyCode - KeyEvent.KEYCODE_0
    in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> keyCode - KeyEvent.KEYCODE_NUMPAD_0
    else -> null
}

/** True once [dialed] has as many digits as the highest channel number in a list of [size]. */
internal fun isDialComplete(dialed: String, size: Int): Boolean =
    dialed.length >= size.toString().length

/** [dialed] with [digit] typed after it, starting a new number if it was already complete. */
internal fun dialDigit(dialed: String, digit: Int, size: Int): String =
    if (isDialComplete(dialed, size)) "$digit" else "$dialed$digit"

/** The list position of the 1-based channel number [dialed], or null if the list has no such channel. */
internal fun dialedPosition(dialed: String, size: Int): Int? =
    dialed.toIntOrNull()?.takeIf { it in 1..size }?.minus(1)

internal fun isHlsUrl(url: String): Boolean = url.contains(".m3u8", ignoreCase = true)
