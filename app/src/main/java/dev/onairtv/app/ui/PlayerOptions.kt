package dev.onairtv.app.ui

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.onairtv.app.data.Channel
import dev.onairtv.app.data.channelLabel
import kotlinx.coroutines.delay

@OptIn(UnstableApi::class)
internal enum class PictureSize(val label: String, val resizeMode: Int) {
    Fit("Fit", AspectRatioFrameLayout.RESIZE_MODE_FIT),
    Stretch("Stretch", AspectRatioFrameLayout.RESIZE_MODE_FILL),
    Zoom("Zoom", AspectRatioFrameLayout.RESIZE_MODE_ZOOM),
}

/** A row of the options panel: one that opens a list of [choices], or one that acts at once. */
internal class PlayerOption(
    val label: String,
    val choices: List<OptionChoice> = emptyList(),
    val onClick: () -> Unit = {},
)

internal class OptionChoice(val label: String, val selected: Boolean, val onSelect: () -> Unit)

/**
 * The options panel over the video. [options] holds only what this channel supports, so it can
 * change while the panel is open, as a stream's tracks become known. OK on a row with choices lists
 * them; Back or ◀ goes back a level, then closes. Closes by itself after 10 s without a key press.
 */
@Composable
internal fun PlayerOptions(
    channel: Channel,
    options: List<PlayerOption>,
    details: String,
    epg: EpgSource,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Labels rather than positions: rows can appear above the one being looked at.
    var openLabel by remember { mutableStateOf<String?>(null) }
    var lastLabel by remember { mutableStateOf<String?>(null) }
    val open = options.firstOrNull { it.label == openLabel && it.choices.isNotEmpty() }
    val focus = remember { FocusRequester() }
    val title = remember(channel.name) { channelLabel(channel.name).title }
    var keyNonce by remember { mutableIntStateOf(0) }

    LaunchedEffect(open?.label) {
        delay(50) // let the rows compose before focusing one
        runCatching { focus.requestFocus() }
    }
    LaunchedEffect(keyNonce) {
        delay(PANEL_TIMEOUT_MS)
        onDismiss()
    }

    Column(
        modifier = modifier
            .fillMaxHeight()
            .width(340.dp)
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.94f))
            .padding(horizontal = 16.dp, vertical = 28.dp)
            .onPreviewKeyEvent { event ->
                keyNonce++
                when (event.key) {
                    Key.Back, Key.DirectionLeft -> {
                        if (event.type == KeyEventType.KeyUp) {
                            if (open != null) openLabel = null else onDismiss()
                        }
                        true
                    }
                    Key.DirectionRight -> true
                    else -> false
                }
            },
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ChannelLogo(channel)
            Column {
                Text(
                    open?.label ?: title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (open != null) title
                    else rememberNowNext(epg, channel)?.now?.title ?: channel.groups.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (open != null) {
            val selected = open.choices.indexOfFirst { it.selected }.coerceAtLeast(0)
            LazyColumn(
                state = rememberLazyListState((selected - 3).coerceAtLeast(0)),
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                itemsIndexed(open.choices) { i, choice ->
                    ListItem(
                        selected = false,
                        onClick = { choice.onSelect(); openLabel = null },
                        modifier = if (i == selected) Modifier.focusRequester(focus) else Modifier,
                        colors = themedListItemColors(),
                        headlineContent = { Text(choice.label) },
                        trailingContent = if (choice.selected) {
                            { Text("✓", style = MaterialTheme.typography.titleMedium) }
                        } else null,
                    )
                }
            }
        } else {
            val focused = options.indexOfFirst { it.label == lastLabel }.coerceAtLeast(0)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                options.forEachIndexed { i, option ->
                    ListItem(
                        selected = false,
                        onClick = {
                            lastLabel = option.label
                            if (option.choices.isNotEmpty()) openLabel = option.label else option.onClick()
                        },
                        modifier = if (i == focused) Modifier.focusRequester(focus) else Modifier,
                        colors = themedListItemColors(),
                        headlineContent = { Text(option.label, maxLines = 1) },
                        trailingContent = option.choices.firstOrNull { it.selected }?.let { current ->
                            {
                                Text(
                                    "${current.label}  ›",
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        },
                    )
                }
            }
        }
        if (details.isNotEmpty()) {
            Text(
                details,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            )
        }
    }
}
