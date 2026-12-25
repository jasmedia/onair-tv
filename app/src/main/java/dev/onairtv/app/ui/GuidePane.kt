package dev.onairtv.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.onairtv.app.data.Channel
import dev.onairtv.app.data.Programme
import dev.onairtv.app.data.channelLabel
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val RowHeight = 40.dp
private val RowGap = 3.dp
private val ChannelWidth = 214.dp

/** How many channels are side by side in the grid view. */
internal const val GRID_COLUMNS = 5
private val TileHeight = 94.dp
private val TileGap = 8.dp

/**
 * How long holding ▲ or ▼ stays on a line of the grid. A key repeats every 50 ms, which is less than
 * a TV needs for a line of tiles. It's still more channels a second than the list.
 */
private const val LINE_HOLD_MILLIS = 120L

/** In dp, the narrowest cell with room for some of its title. */
private const val MIN_TITLE_WIDTH = 44f

/** How much time a dp of the grid's width stands for: half an hour is 147 dp. */
private const val MILLIS_PER_DP = HALF_HOUR / 147f

/** Where the guide's focus is. Kept apart from the pane so that Back can move it too. */
@Stable
internal class GuideFocus(row: Int) {
    /** The channel's position in the list, also in the grid view, where a line holds several. */
    var row by mutableIntStateOf(row)

    /** The time in focus, or null for now, which moves with the clock. */
    var time by mutableStateOf<Long?>(null)
        private set

    /** Where the grid was scrolled to, or null for the current half hour. */
    var windowStart by mutableStateOf<Long?>(null)
        private set

    fun moveTo(time: Long, now: Long, span: Long) {
        if (time <= now) return backToNow()
        windowStart = guideWindowStart(windowStart, time, now, span)
        this.time = time
    }

    fun backToNow() {
        time = null
        windowStart = null
    }
}

/**
 * The channels of a group, under a preview of the one that's on and the details of the one in focus.
 * With a guide they're rows of programmes along a timeline, otherwise a plain list; [gridView] makes
 * them tiles either way.
 *
 * It takes focus as a whole and moves the highlight itself: programmes of every length, cut off at
 * the edges and scrolled two ways, are more than Compose's focus search can follow.
 */
@Composable
internal fun GuidePane(
    channels: List<Channel>,
    group: String,
    focus: GuideFocus,
    gridView: Boolean,
    listState: LazyListState,
    gridState: LazyGridState,
    favorites: Set<String>,
    onToggleFavorite: (Channel) -> Unit,
    epg: EpgSource,
    tv: TvPlayer,
    /** The channel to preview: the one watched last, if it's in this playlist. */
    playing: Channel?,
    onPlay: (position: Int) -> Unit,
    onLeave: () -> Unit,
    gridModifier: Modifier,
    modifier: Modifier = Modifier,
) {
    val row = focus.row.coerceIn(0, maxOf(0, channels.lastIndex))
    val channel = channels.getOrNull(row)
    val columns = if (gridView) GRID_COLUMNS else 1
    val timeline = remember(channels, epg.guide, gridView) {
        !gridView && !epg.guide.isEmpty && channels.any { epg.guide.programmes(it).isNotEmpty() }
    }

    Column(modifier.padding(top = 24.dp)) {
        Row(Modifier.height(171.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            Preview(tv, playing)
            if (channel != null) {
                Details(channel, focus, epg, Modifier.weight(1f).padding(top = 3.dp, end = 28.dp))
            }
        }
        if (channel == null) {
            Text(
                emptyGroupMessage(group),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 11.dp, top = 24.dp),
            )
            return@Column
        }

        BoxWithConstraints(Modifier.fillMaxSize()) {
            val timelineWidth = maxWidth - ChannelWidth
            val span = (timelineWidth.value * MILLIS_PER_DP).toLong()
            var focused by remember { mutableStateOf(false) }
            // An OK press that began here: its key-up plays, unless it became a hold.
            var okPending by remember { mutableStateOf(false) }

            fun moveBy(lines: Int) {
                val target = moveByLines(row, lines, columns, channels.size)
                focus.row = target
                val top = if (gridView) gridState.firstVisibleItemIndex / columns else listState.firstVisibleItemIndex
                // Whole lines only; the last one on screen is usually cut off.
                val fitting = if (gridView) with(gridState.layoutInfo) {
                    viewportSize.height / (visibleItemsInfo.firstOrNull()?.size?.height?.plus(mainAxisItemSpacing) ?: 1)
                } else with(listState.layoutInfo) {
                    viewportSize.height / (visibleItemsInfo.firstOrNull()?.size?.plus(mainAxisItemSpacing) ?: 1)
                }
                val first = firstRowFor(target / columns, top, fitting, size = (channels.size + columns - 1) / columns)
                if (first == top) return
                if (gridView) gridState.requestScrollToItem(first * columns) else listState.requestScrollToItem(first)
            }

            var movedAt by remember { mutableLongStateOf(0L) }

            /** [moveBy] for a key press at [time], skipping repeats that come too fast for the grid. */
            fun moveOnKey(lines: Int, repeat: Int, time: Long) {
                if (gridView && repeat > 0 && time - movedAt < LINE_HOLD_MILLIS) return
                movedAt = time
                moveBy(lines)
            }

            /** Moves to the next or previous programme, or tile; false when there's none that way. */
            fun step(forward: Boolean): Boolean {
                if (gridView) {
                    val target = row + if (forward) 1 else -1
                    if (target !in channels.indices || target / columns != row / columns) return false
                    focus.row = target
                    return true
                }
                if (!timeline) return false
                val now = System.currentTimeMillis()
                val time = maxOf(focus.time ?: now, now)
                val target = guideStep(epg.guide.programmes(channel), time, now, forward) ?: return false
                focus.moveTo(target, now, span)
                return true
            }

            Column(
                gridModifier
                    .fillMaxSize()
                    .semantics { contentDescription = channelLabel(channel.name).title }
                    .onFocusChanged {
                        focused = it.isFocused
                        okPending = false
                    }
                    .onKeyEvent { event ->
                        val down = event.type == KeyEventType.KeyDown
                        val repeat = event.nativeKeyEvent.repeatCount
                        when (event.key) {
                            Key.DirectionUp -> if (down) moveOnKey(-1, repeat, event.nativeKeyEvent.eventTime)
                            Key.DirectionDown -> if (down) moveOnKey(+1, repeat, event.nativeKeyEvent.eventTime)
                            Key.DirectionRight -> if (down) step(forward = true)
                            // Holding ◀ stops at now (or the first tile), rather than running on into the groups.
                            Key.DirectionLeft -> if (down && !step(forward = false) && repeat == 0) onLeave()
                            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> when {
                                !down -> {
                                    if (okPending) onPlay(row)
                                    okPending = false
                                }
                                repeat == 0 -> okPending = true
                                okPending -> {
                                    okPending = false
                                    onToggleFavorite(channel)
                                }
                            }
                            else -> return@onKeyEvent false
                        }
                        true
                    }
                    .focusable(),
            ) {
                val now = epg.clock.value
                val time = maxOf(focus.time ?: now, now)
                val start = guideWindowStart(focus.windowStart, time, now, span)
                if (timeline) TimeHeader(now, start, span, timelineWidth)
                else ListHeader(group, channels.size, now)

                if (gridView) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(columns),
                        state = gridState,
                        userScrollEnabled = false,
                        contentPadding = PaddingValues(top = 5.dp, end = 28.dp, bottom = 5.dp),
                        verticalArrangement = Arrangement.spacedBy(TileGap),
                        horizontalArrangement = Arrangement.spacedBy(TileGap),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        itemsIndexed(channels, key = { _, ch -> ch.index }) { index, item ->
                            ChannelTile(
                                channel = item,
                                number = index + 1,
                                isFavorite = item.url in favorites,
                                isPlaying = item.url == playing?.url,
                                epg = epg,
                                focused = focused && index == row,
                            )
                        }
                    }
                    return@Column
                }

                val accent = MaterialTheme.colorScheme.primary
                LazyColumn(
                    state = listState,
                    userScrollEnabled = false,
                    contentPadding = PaddingValues(top = 5.dp, bottom = 5.dp),
                    verticalArrangement = Arrangement.spacedBy(RowGap),
                    modifier = Modifier.fillMaxSize().drawWithContent {
                        drawContent()
                        if (timeline && now - start in 0 until span) {
                            val x = (ChannelWidth + ((now - start) / MILLIS_PER_DP).dp).toPx()
                            drawRect(accent.copy(alpha = 0.6f), Offset(x, 0f), Size(1.dp.toPx(), size.height))
                        }
                    },
                ) {
                    itemsIndexed(channels, key = { _, ch -> ch.index }) { index, item ->
                        val isFocused = focused && index == row
                        if (timeline) {
                            GuideRow(
                                channel = item,
                                number = index + 1,
                                isFavorite = item.url in favorites,
                                isPlaying = item.url == playing?.url,
                                programmes = remember(epg.guide, item) { epg.guide.programmes(item) },
                                now = now,
                                start = start,
                                end = start + span,
                                focusTime = time.takeIf { isFocused },
                            )
                        } else {
                            ListRow(item, index + 1, item.url in favorites, epg, isFocused)
                        }
                    }
                }
            }
        }
    }
}

/** The channel that's on, live. It carries on from the full screen, or starts by itself. */
@Composable
private fun Preview(tv: TvPlayer, playing: Channel?) {
    LaunchedEffect(playing?.url) {
        when {
            playing == null -> tv.stop()
            tv.channel?.url != playing.url -> {
                delay(300) // let the screen settle first
                tv.tune(playing)
            }
        }
    }
    Box(
        Modifier.size(304.dp, 171.dp).clip(RoundedCornerShape(6.dp)).background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        val failed = tv.status == PlayerStatus.Failed
        if (playing != null && !failed) TvVideo(tv, PictureSize.Fit, Modifier.fillMaxSize())
        if (playing == null || failed) {
            Text(
                if (playing == null) "Press OK on a channel to watch it"
                else "${channelLabel(playing.name).title} isn't available right now",
                style = MaterialTheme.typography.bodyMedium,
                color = OnLogoTile,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(24.dp),
            )
        }
    }
}

/** About the programme in focus, or just the channel when the guide has nothing for it. */
@Composable
private fun Details(channel: Channel, focus: GuideFocus, epg: EpgSource, modifier: Modifier) {
    val now = epg.clock.value
    val programmes = remember(epg.guide, channel) { epg.guide.programmes(channel) }
    val programme = guideCellAt(programmes, maxOf(focus.time ?: now, now), now).programme
    val label = remember(channel.name) { channelLabel(channel.name) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant

    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            programme?.title ?: label.title,
            style = MaterialTheme.typography.titleLarge,
            maxLines = if (programme?.description == null) 2 else 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (programme != null) Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            val onNow = programme.start <= now
            val times = "${formatClock(programme.start)} – ${formatClock(programme.stop)}"
            Text(
                if (onNow) times else programmeTime(programme.start, now) + " – " + formatClock(programme.stop),
                style = MaterialTheme.typography.bodyMedium,
                color = muted,
                maxLines = 1,
            )
            if (onNow) {
                ProgressBar(
                    fraction = progressFraction(now, programme.start, programme.stop),
                    modifier = Modifier.width(60.dp),
                )
                Text(
                    remainingLabel(now, programme.stop),
                    style = MaterialTheme.typography.bodyMedium,
                    color = muted,
                    maxLines = 1,
                )
            }
        }
        val about = when {
            programme != null -> programme.description
            epg.guide.isEmpty -> "No TV guide yet. You can add one from Playlists."
            else -> "Nothing in the guide for this channel."
        }
        if (about != null) Text(
            about,
            style = MaterialTheme.typography.bodyMedium,
            color = muted,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (programme != null) Badge(label.title)
            label.tags.forEach { Badge(it) }
            channel.groups.firstOrNull()?.let { Badge(it) }
        }
    }
}

/** The clock (or the day, once scrolled ahead) and the half hours along the top of the grid. */
@Composable
private fun TimeHeader(now: Long, start: Long, span: Long, width: Dp) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().height(36.dp).clipToBounds()) {
        val ahead = start > now
        val day = SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(Date(if (ahead) start else now))
        Text(
            if (ahead) day else "$day, ${formatClock(now)}",
            style = MaterialTheme.typography.titleSmall,
            color = colors.primary,
            maxLines = 1,
            modifier = Modifier.align(Alignment.CenterStart),
        )
        Box(Modifier.align(Alignment.CenterStart).offset(x = ChannelWidth).width(width)) {
            for (time in start until start + span step HALF_HOUR) {
                Text(
                    formatClock(time),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.offset(x = ((time - start) / MILLIS_PER_DP).dp),
                )
            }
        }
        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(1.dp).background(colors.secondaryContainer))
    }
}

@Composable
private fun ListHeader(group: String, count: Int, now: Long) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().height(36.dp).padding(end = 28.dp)) {
        Text(
            "$group · $count",
            style = MaterialTheme.typography.titleSmall,
            color = colors.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier.align(Alignment.CenterStart),
        )
        Text(
            formatClock(now),
            style = MaterialTheme.typography.titleSmall,
            color = colors.primary,
            modifier = Modifier.align(Alignment.CenterEnd),
        )
        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(1.dp).background(colors.secondaryContainer))
    }
}

@Composable
private fun GuideRow(
    channel: Channel,
    number: Int,
    isFavorite: Boolean,
    isPlaying: Boolean,
    programmes: List<Programme>,
    now: Long,
    start: Long,
    end: Long,
    /** The time in focus when this is the focused row, else null. */
    focusTime: Long?,
) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().height(RowHeight), verticalAlignment = Alignment.CenterVertically) {
        CompositionLocalProvider(
            LocalContentColor provides if (isPlaying) colors.primary else colors.onSurface,
        ) {
            Row(
                Modifier.width(ChannelWidth).padding(end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "$number",
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.width(30.dp),
                )
                ChannelLogo(channel, width = 58.dp, height = 34.dp)
                Text(
                    remember(channel.name) { channelLabel(channel.name).title },
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (isFavorite) Text("★", style = MaterialTheme.typography.bodyMedium)
            }
        }
        Box(Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
            val cells = remember(programmes, start, end) { guideCells(programmes, start, end) }
            // Found by time in what's drawn, not taken from there: a cell can start before the window.
            val focusedIndex = if (focusTime == null) -1 else cells.indexOfFirst { focusTime < it.stop }
            cells.forEachIndexed { index, cell ->
                val focused = index == focusedIndex
                val onNow = cell.programme != null && now >= cell.start && now < cell.stop
                val width = (cell.stop - cell.start) / MILLIS_PER_DP - 3
                Text(
                    when {
                        width < MIN_TITLE_WIDTH -> "" // rather than a lone ellipsis
                        cell.programme != null -> cell.programme.title
                        programmes.isEmpty() -> channel.groups.joinToString(" · ")
                        else -> "Nothing listed"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = when {
                        focused -> colors.inverseOnSurface
                        onNow -> colors.onSurface
                        else -> colors.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .offset(x = ((cell.start - start) / MILLIS_PER_DP).dp)
                        .width(width.coerceAtLeast(2f).dp)
                        .fillMaxHeight()
                        .background(
                            when {
                                focused -> colors.inverseSurface
                                onNow -> colors.secondaryContainer
                                cell.programme != null -> colors.surfaceVariant.copy(alpha = 0.6f)
                                else -> colors.surfaceVariant.copy(alpha = 0.25f)
                            },
                            RoundedCornerShape(4.dp),
                        )
                        .padding(horizontal = 10.dp)
                        .wrapContentHeight(Alignment.CenterVertically),
                )
            }
        }
    }
}

@Composable
private fun ListRow(channel: Channel, number: Int, isFavorite: Boolean, epg: EpgSource, focused: Boolean) {
    val colors = MaterialTheme.colorScheme
    CompositionLocalProvider(
        LocalContentColor provides if (focused) colors.inverseOnSurface else colors.onSurface,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(end = 28.dp)
                .height(RowHeight)
                .background(
                    if (focused) colors.inverseSurface else Color.Transparent,
                    RoundedCornerShape(6.dp),
                )
                .padding(horizontal = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp),
        ) { ChannelRowContent(channel, number, isFavorite, epg) }
    }
}

/** A channel in the grid view: its logo, then its name, number and what's on. */
@Composable
private fun ChannelTile(
    channel: Channel,
    number: Int,
    isFavorite: Boolean,
    isPlaying: Boolean,
    epg: EpgSource,
    focused: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(6.dp)
    CompositionLocalProvider(
        LocalContentColor provides if (focused) colors.inverseOnSurface else colors.onSurface,
    ) {
        val content = LocalContentColor.current
        Column(
            modifier
                // A layer each, so moving a line on doesn't draw every tile again.
                .graphicsLayer()
                .height(TileHeight)
                .background(if (focused) colors.inverseSurface else colors.surfaceVariant.copy(alpha = 0.6f), shape)
                .padding(6.dp),
        ) {
            ChannelLogo(channel, Modifier.fillMaxWidth().weight(1f))
            Row(
                Modifier.padding(top = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    remember(channel.name) { channelLabel(channel.name).title },
                    style = MaterialTheme.typography.labelLarge,
                    // Not on the highlight, which can be the accent colour itself.
                    color = if (isPlaying && !focused) colors.primary else content,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (isFavorite) Text("★", style = MaterialTheme.typography.labelMedium)
            }
            val about = rememberNowNext(epg, channel)?.now?.title ?: channel.groups.joinToString(" · ")
            Text(
                if (about.isEmpty()) "$number" else "$number  $about",
                style = MaterialTheme.typography.labelSmall,
                color = content.copy(alpha = 0.72f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
