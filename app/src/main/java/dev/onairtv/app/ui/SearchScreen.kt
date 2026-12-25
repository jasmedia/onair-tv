package dev.onairtv.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onInterceptKeyBeforeSoftKeyboard
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.onairtv.app.data.Channel
import dev.onairtv.app.data.ChannelSearch
import dev.onairtv.app.data.ProgrammeHit
import dev.onairtv.app.data.channelLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** How long typing has to pause before searching. */
private const val SEARCH_DELAY_MS = 150L

internal class SearchResults(
    val query: String,
    val channels: List<Channel>,
    val programmes: List<ProgrammeHit>,
) {
    /**
     * The position of the first result that plays [url], or 0 if none does. A programme's position
     * follows on from the channels'.
     */
    fun positionOf(url: String?): Int {
        val channel = channels.indexOfFirst { it.url == url }
        if (channel >= 0) return channel
        val programme = programmes.indexOfFirst { it.channel.url == url }
        return if (programme >= 0) channels.size + programme else 0
    }
}

/**
 * Finds channels by name, and programmes by title when there's a guide. It opens on the text field,
 * or on the results when coming back to them from the player.
 */
@Composable
internal fun SearchScreen(
    channels: List<Channel>,
    query: String,
    onQueryChange: (String) -> Unit,
    favorites: Set<String>,
    onToggleFavorite: (Channel) -> Unit,
    epg: EpgSource,
    focusUrl: String?,
    contentFocus: FocusRequester,
    menuFocus: FocusRequester,
    onPlay: (channels: List<Channel>, position: Int) -> Unit,
    onPlayProgramme: (Channel) -> Unit,
    onBack: () -> Unit,
) {
    // Off the main thread: a day's guide for a big playlist is tens of thousands of titles.
    val results by produceState<SearchResults?>(null, channels, epg.guide, query) {
        if (query.isBlank()) {
            value = null
            return@produceState
        }
        if (value != null) delay(SEARCH_DELAY_MS)
        val at = epg.clock.value
        value = withContext(Dispatchers.Default) {
            SearchResults(
                query,
                ChannelSearch.filter(channels, query),
                ChannelSearch.programmes(channels, epg.guide, query, at),
            )
        }
    }

    val listState = rememberLazyListState()
    val resultFocus = remember { FocusRequester() }
    // Set to move into the results as soon as those for the text now in the field are there.
    var enterResults by remember { mutableStateOf(query.isNotBlank()) }
    // Back from the player, until the results have been entered once.
    var returning by remember { mutableStateOf(query.isNotBlank()) }

    LaunchedEffect(Unit) { if (!enterResults) runCatching { contentFocus.requestFocus() } }

    val found = results
    // The result to land on: the one just watched when coming back from it, else the first.
    val focusIndex = remember(found, focusUrl, returning) {
        if (returning && found != null) found.positionOf(focusUrl) else 0
    }
    LaunchedEffect(enterResults, found) {
        if (!enterResults || found?.query != query) return@LaunchedEffect
        if (found.channels.isEmpty() && found.programmes.isEmpty()) {
            runCatching { contentFocus.requestFocus() }
        } else {
            listState.scrollToItem((focusIndex - 2).coerceAtLeast(0))
            delay(50) // let the row compose before focusing it
            runCatching { resultFocus.requestFocus() }
        }
        returning = false
        enterResults = false // last: it's a key of this effect, so changing it cancels the rest
    }

    Column(
        Modifier.fillMaxSize().onBackKey(onBack).padding(start = 28.dp, end = 32.dp, top = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SearchField(
            query = query,
            onQueryChange = onQueryChange,
            onDone = { if (query.isNotBlank()) enterResults = true },
            onMenu = { runCatching { menuFocus.requestFocus() } },
            modifier = Modifier.focusRequester(contentFocus),
        )

        when {
            found == null -> Hint(
                if (epg.guide.isEmpty) "Type part of a channel's name."
                else "Type part of a channel's name or a programme's title.",
            )
            found.channels.isEmpty() && found.programmes.isEmpty() ->
                Hint("Nothing matches \"${found.query.trim()}\".")
            else -> LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                if (found.channels.isNotEmpty()) {
                    item(key = "channels") { Heading("Channels", found.channels.size) }
                    itemsIndexed(found.channels, key = { _, ch -> ch.index }) { i, channel ->
                        CompactChannelRow(
                            channel = channel,
                            number = i + 1,
                            isFavorite = channel.url in favorites,
                            epg = epg,
                            onClick = { onPlay(found.channels, i) },
                            onLongClick = { onToggleFavorite(channel) },
                            modifier = if (i == focusIndex) {
                                Modifier.focusRequester(resultFocus)
                            } else Modifier,
                        )
                    }
                }
                if (found.programmes.isNotEmpty()) {
                    item(key = "programmes") { Heading("Programmes", found.programmes.size) }
                    itemsIndexed(found.programmes, key = { i, _ -> "programme $i" }) { i, hit ->
                        ProgrammeRow(
                            hit = hit,
                            at = epg.clock.value,
                            onClick = { onPlayProgramme(hit.channel) },
                            modifier = if (found.channels.size + i == focusIndex) {
                                Modifier.focusRequester(resultFocus)
                            } else Modifier,
                        )
                    }
                }
            }
        }
    }
}

/** A programme found in the guide. OK tunes to its channel, whether or not it has started. */
@Composable
private fun ProgrammeRow(hit: ProgrammeHit, at: Long, onClick: () -> Unit, modifier: Modifier) {
    CompactRow(onClick, modifier.fillMaxWidth().height(50.dp)) {
        ChannelLogo(hit.channel, width = 66.dp, height = 38.dp)
        Column {
            Text(
                hit.programme.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "${programmeTime(hit.programme.start, at)} on ${channelLabel(hit.channel.name).title}",
                style = MaterialTheme.typography.bodySmall,
                color = LocalContentColor.current.copy(alpha = 0.72f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun Heading(title: String, count: Int) {
    Text(
        "$title · $count",
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 11.dp, top = 10.dp, bottom = 5.dp),
    )
}

@Composable
private fun Hint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 11.dp, top = 10.dp),
    )
}

/**
 * The text field. Closing the keyboard (Done or Back) goes on to the results, as does ▼; ◀ in an
 * empty field goes to the menu.
 *
 * Keys are read before the keyboard gets them. Some TV keyboards keep taking the D-pad after Back
 * has closed them, so waiting for what they pass on would leave focus stuck here.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun SearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    onDone: () -> Unit,
    onMenu: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val keyboard = LocalSoftwareKeyboardController.current
    var focused by remember { mutableStateOf(false) }
    // Whether the keyboard is up, and so needs the D-pad. It opens whenever the field gets focus.
    var typing by remember { mutableStateOf(false) }
    // The rest of a Back press that closed the keyboard, which mustn't also leave the screen.
    var closing by remember { mutableStateOf(false) }

    /** Handles the keys that leave the field; false for the rest. */
    fun leaveOn(event: KeyEvent): Boolean {
        val leave = when {
            event.key == Key.DirectionDown -> onDone
            event.key == Key.DirectionLeft && query.isEmpty() -> onMenu
            else -> return false
        }
        if (event.type == KeyEventType.KeyDown) leave()
        return true
    }

    BasicTextField(
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        textStyle = MaterialTheme.typography.titleMedium.copy(color = colors.onSurface),
        cursorBrush = SolidColor(colors.primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onDone() }, onDone = { onDone() }),
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged {
                if (it.isFocused != focused) {
                    typing = it.isFocused
                    closing = false
                }
                focused = it.isFocused
            }
            .onInterceptKeyBeforeSoftKeyboard { event ->
                when {
                    event.key == Key.Back && (typing || closing) -> {
                        closing = event.type == KeyEventType.KeyDown
                        if (typing) {
                            typing = false
                            keyboard?.hide()
                            onDone()
                        }
                        true
                    }
                    typing -> false
                    // Bring the keyboard back. On key-up, or it would take the rest of the press.
                    event.key == Key.DirectionCenter || event.key == Key.Enter -> {
                        if (event.type == KeyEventType.KeyUp) {
                            typing = true
                            keyboard?.show()
                        }
                        true
                    }
                    else -> leaveOn(event)
                }
            }
            // The field would keep these for its cursor, leaving no way out but Back.
            .onPreviewKeyEvent(::leaveOn),
        decorationBox = { inner ->
            Row(
                Modifier
                    .background(colors.surfaceVariant, RoundedCornerShape(8.dp))
                    .border(
                        2.dp,
                        if (focused) colors.primary else Color.Transparent,
                        RoundedCornerShape(8.dp),
                    )
                    .padding(horizontal = 15.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(11.dp),
            ) {
                Icon(SearchIcon, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Text("Search", color = colors.onSurfaceVariant)
                    inner()
                }
            }
        },
    )
}
