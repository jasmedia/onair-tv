package dev.onairtv.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import dev.onairtv.app.data.Channel
import dev.onairtv.app.data.channelLabel
import kotlinx.coroutines.delay

/** How many recently watched channels fit next to the bar's shortcuts. */
internal const val BAR_RECENTS = 4

/**
 * What's playing, over the bottom of the video. Shown briefly on every channel switch; [actions]
 * adds the row of shortcuts, and is null when the bar is only informing.
 */
@Composable
internal fun PlayerBar(
    channel: Channel,
    number: Int,
    isFavorite: Boolean,
    status: PlayerStatus,
    errorText: String?,
    badges: List<String>,
    epg: EpgSource,
    actions: (@Composable () -> Unit)?,
) {
    // Looked up here rather than in PlayerScreen: the clock ticks every 30 s, and reading it any
    // higher would recompose the whole player, AndroidView and all.
    val nowNext = rememberNowNext(epg, channel)
    val at = epg.clock.value
    val now = nowNext?.now
    val next = nowNext?.next
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val shade = MaterialTheme.colorScheme.surface

    Box(Modifier.fillMaxSize()) {
        Text(
            formatClock(at),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(24.dp)
                .background(shade.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                .padding(horizontal = 12.dp, vertical = 4.dp),
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        0f to shade.copy(alpha = 0f),
                        0.28f to shade.copy(alpha = 0.88f),
                        1f to shade.copy(alpha = 0.97f),
                    ),
                )
                .padding(start = 36.dp, end = 36.dp, top = 72.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                ChannelLogo(channel, width = 104.dp, height = 60.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    val name = "$number  ${channelLabel(channel.name).title}" + if (isFavorite) "  ★" else ""
                    if (now != null) OneLine(name, MaterialTheme.typography.bodyMedium, muted)
                    OneLine(now?.title ?: name, MaterialTheme.typography.headlineSmall)
                    when (status) {
                        PlayerStatus.Loading ->
                            OneLine("Connecting…", MaterialTheme.typography.bodyMedium, muted)
                        PlayerStatus.Paused -> OneLine(
                            "Paused while another app plays sound. Press OK to resume.",
                            MaterialTheme.typography.bodyMedium,
                            muted,
                        )
                        PlayerStatus.Failed -> OneLine(
                            "Channel unavailable" + (errorText?.let { " ($it)" } ?: ""),
                            MaterialTheme.typography.bodyMedium,
                            MaterialTheme.colorScheme.error,
                        )
                        PlayerStatus.Playing -> Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OneLine(
                                if (now != null) {
                                    "${formatClock(now.start)} – ${formatClock(now.stop)}   " +
                                        remainingLabel(at, now.stop)
                                } else channel.groups.joinToString(" · "),
                                MaterialTheme.typography.bodyMedium,
                                muted,
                            )
                            badges.forEach { Badge(it) }
                        }
                    }
                }
                if (next != null) {
                    Column(Modifier.widthIn(max = 200.dp), horizontalAlignment = Alignment.End) {
                        OneLine(
                            "Next at ${formatClock(next.start)}",
                            MaterialTheme.typography.bodyMedium,
                            muted,
                        )
                        OneLine(next.title, MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            if (now != null) {
                ProgressBar(
                    fraction = progressFraction(at, now.start, now.stop),
                    track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f),
                )
            }
            if (actions != null) {
                actions()
            } else {
                Text(
                    "OK menu  ·  ◀ channels  ·  ▶ options  ·  ▲▼ switch",
                    style = MaterialTheme.typography.labelMedium,
                    color = muted,
                )
            }
        }
    }
}

/** The bar's shortcuts: the two panels, then the channels watched last. */
@Composable
internal fun PlayerBarActions(
    recents: List<Channel>,
    epg: EpgSource,
    onChannels: () -> Unit,
    onOptions: () -> Unit,
    onRecent: (Channel) -> Unit,
    onZap: (delta: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    var keyNonce by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    LaunchedEffect(keyNonce) {
        delay(PANEL_TIMEOUT_MS)
        onDismiss()
    }

    Row(
        modifier = Modifier.onPreviewKeyEvent { event ->
            keyNonce++
            val down = event.type == KeyEventType.KeyDown
            when (event.key) {
                Key.Back -> { if (!down) onDismiss(); true }
                // There's nothing above or below the row, so these keep switching channels.
                Key.DirectionUp, Key.ChannelDown -> { if (down) onZap(-1); true }
                Key.DirectionDown, Key.ChannelUp -> { if (down) onZap(+1); true }
                else -> false
            }
        },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BarCard(onChannels, width = 98, modifier = Modifier.focusRequester(focus)) {
            CardLabel("Channels")
        }
        BarCard(onOptions, width = 98) { CardLabel("Options") }
        recents.forEach { channel ->
            BarCard({ onRecent(channel) }, width = 162) {
                val now = rememberNowNext(epg, channel)?.now
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ChannelLogo(channel, width = 50.dp, height = 28.dp)
                    Text(
                        channelLabel(channel.name).title,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (now != null) {
                    OneLine(now.title, MaterialTheme.typography.bodySmall)
                    ProgressBar(
                        fraction = progressFraction(epg.clock.value, now.start, now.stop),
                        track = LocalContentColor.current.copy(alpha = 0.25f),
                        fill = LocalContentColor.current,
                    )
                } else {
                    OneLine(channel.groups.joinToString(" · "), MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun BarCard(
    onClick: () -> Unit,
    width: Int,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = modifier.width(width.dp).height(84.dp),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = colors.surfaceVariant,
            contentColor = colors.onSurface,
            focusedContainerColor = colors.inverseSurface,
            focusedContentColor = colors.inverseOnSurface,
        ),
    ) {
        Column(
            Modifier.fillMaxSize().padding(10.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            content = content,
        )
    }
}

@Composable
private fun ColumnScope.CardLabel(text: String) {
    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
    }
}

@Composable
private fun OneLine(
    text: String,
    style: androidx.compose.ui.text.TextStyle,
    color: androidx.compose.ui.graphics.Color = LocalContentColor.current,
) = Text(text, style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
