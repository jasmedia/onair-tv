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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import dev.onairtv.app.R
import dev.onairtv.app.data.Channel
import dev.onairtv.app.data.DEFAULT_USER_AGENT
import dev.onairtv.app.data.NowNext
import kotlinx.coroutines.delay

/** How long to wait for another digit before switching to the typed channel number. */
private const val DIAL_TIMEOUT_MS = 2_000L

private enum class Status { Loading, Playing, Failed }

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    channels: List<Channel>,
    position: Int,
    onPositionChange: (Int) -> Unit,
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

    var status by remember { mutableStateOf(Status.Loading) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var triedAsHls by remember { mutableStateOf(false) }
    var overlayNonce by remember { mutableIntStateOf(0) }
    var showOverlay by remember { mutableStateOf(true) }
    var showList by remember { mutableStateOf(false) }
    // Set on an OK key-down that started here, so its key-up opens the list (unless it became a hold).
    var okPending by remember { mutableStateOf(false) }
    // Channel number being typed with the remote's number keys; empty when none is.
    var dialed by remember { mutableStateOf("") }

    val currentChannel by rememberUpdatedState(channel)
    val onStarted by rememberUpdatedState(onChannelStarted)

    // Player events: track state and retry extension-less URLs as HLS once.
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                when (state) {
                    Player.STATE_BUFFERING -> if (status != Status.Failed) status = Status.Loading
                    Player.STATE_READY -> status = Status.Playing
                    else -> Unit
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val ch = currentChannel
                if (!triedAsHls && !isHlsUrl(ch.url)) {
                    triedAsHls = true
                    player.playChannel(ch, forceHls = true)
                } else {
                    status = Status.Failed
                    errorText = error.errorCodeName
                    showOverlay = true
                }
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    // Start the channel after a short pause, so rapid zapping doesn't load every stream on the way.
    LaunchedEffect(channel) {
        status = Status.Loading
        errorText = null
        triedAsHls = false
        delay(300)
        player.playChannel(channel, forceHls = false)
        onStarted(channel)
    }

    // Show the channel banner on every switch (or OK press), hide it after 4 s unless failed.
    LaunchedEffect(channel, overlayNonce) {
        showOverlay = true
        delay(4000)
        if (status != Status.Failed) showOverlay = false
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
    // The list takes focus while open; give it back to the player when the list closes.
    LaunchedEffect(showList) {
        if (!showList) runCatching { keyFocus.requestFocus() }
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
                // Number keys work with the list open too: they close it and start dialing.
                val digit = digitForKeyCode(event.nativeKeyEvent.keyCode)
                if (digit != null) {
                    if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
                        showList = false
                        dialed = dialDigit(dialed, digit, channels.size)
                    }
                    return@onKeyEvent true
                }
                // While the list is open its rows own the D-pad (these events bubble up from them).
                if (showList) return@onKeyEvent false
                val isOk = event.key == Key.DirectionCenter || event.key == Key.Enter ||
                    event.key == Key.NumPadEnter
                // Press OK for the channel list; hold it (first key repeat) to toggle the favorite.
                // The list opens on key-up, so a hold never opens it.
                if (isOk && event.type == KeyEventType.KeyUp) {
                    if (okPending && channels.isNotEmpty()) showList = true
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
            modifier = Modifier.fillMaxSize(),
        )

        AnimatedVisibility(
            visible = (showOverlay || status == Status.Failed) && !showList,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            ChannelBanner(
                channel = channel,
                number = position + 1,
                total = channels.size,
                isFavorite = channel.url in favorites,
                status = status,
                errorText = errorText,
                epg = epg,
            )
        }

        AnimatedVisibility(
            visible = showList,
            enter = fadeIn() + slideInHorizontally { -it / 4 },
            exit = fadeOut() + slideOutHorizontally { -it / 4 },
            modifier = Modifier.align(Alignment.CenterStart),
        ) {
            ChannelListOverlay(
                channels = channels,
                position = position,
                favorites = favorites,
                epg = epg,
                onSelect = { index ->
                    showList = false
                    if (index != position) onPositionChange(index)
                },
                onToggleFavorite = onToggleFavorite,
                onDismiss = { showList = false },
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

/**
 * The mini channel list shown over the video (OK in the player), like TiviMate's. It lists the
 * same channels the player zaps through, opens focused on the one playing, and closes on OK
 * (switching channel), Back, ◀, or after 10 s without a key press.
 */
@Composable
private fun ChannelListOverlay(
    channels: List<Channel>,
    position: Int,
    favorites: Set<String>,
    epg: EpgSource,
    onSelect: (Int) -> Unit,
    onToggleFavorite: (Channel) -> Unit,
    onDismiss: () -> Unit,
) {
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = (position - 3).coerceAtLeast(0),
    )
    val currentFocus = remember { FocusRequester() }
    var keyNonce by remember { mutableIntStateOf(0) }
    val dismiss by rememberUpdatedState(onDismiss)

    LaunchedEffect(Unit) {
        delay(50) // let the row compose before focusing it
        runCatching { currentFocus.requestFocus() }
    }
    LaunchedEffect(keyNonce) {
        delay(10_000)
        dismiss()
    }

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(480.dp)
            .padding(24.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f))
            .padding(12.dp)
            .onPreviewKeyEvent { event ->
                keyNonce++
                when (event.key) {
                    // Handled here, not with a BackHandler: Compose spends Back on moving focus out of
                    // the focused row, so the back dispatcher would never see it.
                    Key.Back, Key.DirectionLeft -> {
                        if (event.type == KeyEventType.KeyUp) dismiss()
                        true
                    }
                    else -> false
                }
            },
    ) {
        Text(
            "Channels · ${channels.size}",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(start = 12.dp, top = 4.dp, bottom = 8.dp),
        )
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            itemsIndexed(channels, key = { _, ch -> ch.index }) { index, ch ->
                ChannelRow(
                    channel = ch,
                    number = index + 1,
                    isFavorite = ch.url in favorites,
                    epg = epg,
                    onClick = { onSelect(index) },
                    onLongClick = { onToggleFavorite(ch) },
                    modifier = if (index == position) {
                        Modifier.focusRequester(currentFocus)
                    } else Modifier,
                )
            }
        }
    }
}

@Composable
private fun ChannelBanner(
    channel: Channel,
    number: Int,
    total: Int,
    isFavorite: Boolean,
    status: Status,
    errorText: String?,
    epg: EpgSource,
) {
    // Looked up here rather than in PlayerScreen: the clock ticks every 30 s, and reading it any
    // higher would recompose the whole player, AndroidView and all.
    val nowNext = rememberNowNext(epg, channel)
    val at = epg.clock.value
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(32.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f))
            .padding(20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        if (channel.logo != null) {
            AsyncImage(
                model = channel.logo,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(width = 96.dp, height = 56.dp),
            )
        }
        Column(Modifier.weight(1f)) {
            Text(
                "$number  ${channel.name}" + if (isFavorite) "  ★" else "",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            when (status) {
                Status.Playing -> BannerNowNext(nowNext, at, channel.groups.joinToString(" · "))
                else -> Text(
                    if (status == Status.Loading) "Connecting…"
                    else "Channel unavailable" + (errorText?.let { " ($it)" } ?: ""),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (status == Status.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Text(
            "$number / $total   ▲▼ switch · OK list · Hold OK ★ · Back exit",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** What's on now and next under the channel name, falling back to the groups without a guide. */
@Composable
private fun BannerNowNext(nowNext: NowNext?, at: Long, fallback: String) {
    val now = nowNext?.now
    val next = nowNext?.next
    if (now == null && next == null) {
        Text(fallback, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }

    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                now?.title ?: "Nothing scheduled",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (now != null) {
                Text(
                    "  ${formatClock(now.start)} – ${formatClock(now.stop)} · ${remainingLabel(at, now.stop)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
        if (now != null) {
            ProgressBar(
                fraction = progressFraction(at, now.start, now.stop),
                modifier = Modifier.padding(top = 6.dp, bottom = 4.dp),
                track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f),
            )
        }
        if (next != null) {
            Text(
                "Next: ${next.title}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
