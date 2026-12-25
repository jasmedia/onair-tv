package dev.onairtv.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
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

/** A focusable row without [androidx.tv.material3.ListItem]'s minimum height or focus scaling. */
@Composable
internal fun CompactRow(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(6.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) colors.secondaryContainer else Color.Transparent,
            contentColor = colors.onSurface,
            focusedContainerColor = colors.inverseSurface,
            focusedContentColor = colors.inverseOnSurface,
            pressedContainerColor = colors.inverseSurface,
            pressedContentColor = colors.inverseOnSurface,
        ),
    ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp),
            content = content,
        )
    }
}

/** A channel on one line: what it is on the left, what's on (or its groups) on the right. */
@Composable
internal fun CompactChannelRow(
    channel: Channel,
    number: Int,
    isFavorite: Boolean,
    epg: EpgSource,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    CompactRow(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier.fillMaxWidth().height(42.dp),
    ) {
        ChannelRowContent(channel, number, isFavorite, epg)
    }
}

/** What's in a [CompactChannelRow], for a list that draws its own rows. */
@Composable
internal fun RowScope.ChannelRowContent(
    channel: Channel,
    number: Int,
    isFavorite: Boolean,
    epg: EpgSource,
) {
    val faded = LocalContentColor.current.copy(alpha = 0.72f)
    Text(
        "$number",
        style = MaterialTheme.typography.bodyMedium,
        color = faded,
        textAlign = TextAlign.End,
        maxLines = 1,
        modifier = Modifier.width(34.dp),
    )
    ChannelLogo(channel, width = 58.dp, height = 34.dp)
    ChannelTitle(channel, isFavorite, MaterialTheme.typography.titleSmall, Modifier.weight(1f))

    val now = rememberNowNext(epg, channel)?.now
    Row(
        Modifier.weight(1.3f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            now?.title ?: channel.groups.joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium,
            color = if (now != null) LocalContentColor.current else faded,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (now != null) {
            val at = epg.clock.value
            ProgressBar(
                fraction = progressFraction(at, now.start, now.stop),
                modifier = Modifier.width(48.dp),
                track = LocalContentColor.current.copy(alpha = 0.25f),
                fill = progressFill(),
            )
            Text(
                remainingLabel(at, now.stop),
                style = MaterialTheme.typography.labelMedium,
                color = faded,
                maxLines = 1,
                textAlign = TextAlign.End,
                softWrap = false,
                modifier = Modifier.width(80.dp),
            )
        }
    }
}

/** The channel's name with the notes in it, like `1080p` or `Geo-blocked`, set apart as badges. */
@Composable
internal fun ChannelTitle(
    channel: Channel,
    isFavorite: Boolean,
    style: TextStyle,
    modifier: Modifier = Modifier,
    prefix: String = "",
) {
    val label = remember(channel.name) { channelLabel(channel.name) }
    Row(
        modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            prefix + label.title,
            style = style,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (isFavorite) Text("★", style = MaterialTheme.typography.bodyMedium)
        label.tags.forEach { Badge(it) }
    }
}

/** Tinted from the text around it, so it stays visible when a focused row inverts. */
@Composable
internal fun Badge(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        maxLines = 1,
        modifier = Modifier
            .background(LocalContentColor.current.copy(alpha = 0.14f), RoundedCornerShape(4.dp))
            .padding(horizontal = 5.dp, vertical = 2.dp),
    )
}
