package dev.onairtv.app.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.lazy.grid.LazyGridLayoutInfo
import androidx.compose.foundation.lazy.grid.LazyGridPrefetchScope
import androidx.compose.foundation.lazy.grid.LazyGridPrefetchStrategy
import androidx.compose.foundation.lazy.layout.LazyLayoutPrefetchState
import androidx.compose.foundation.lazy.layout.NestedPrefetchScope

/** How many lines are made ready ahead of the way the grid is moving. */
private const val LINES_AHEAD = 2

/** The lines to have ready next, nearest first, when [first] to [last] of [size] are on screen. */
internal fun linesAhead(first: Int, last: Int, forward: Boolean, size: Int): List<Int> =
    (1..LINES_AHEAD).map { if (forward) last + it else first - it }.filter { it in 0 until size }

/**
 * Gets the grid's next lines ready while the app is idle. Compose's own prefetch only follows
 * scrolling by touch, but the D-pad jumps from line to line, so a whole line of tiles would be
 * composed and measured in the frame that shows it.
 */
@OptIn(ExperimentalFoundationApi::class)
internal class LinePrefetch : LazyGridPrefetchStrategy {
    private val handles = HashMap<Int, List<LazyLayoutPrefetchState.PrefetchHandle>>()
    private var first = 0
    private var forward = true

    override fun LazyGridPrefetchScope.onVisibleItemsUpdated(layoutInfo: LazyGridLayoutInfo) {
        val visible = layoutInfo.visibleItemsInfo
        val newFirst = visible.firstOrNull()?.row ?: 0
        if (newFirst != first) forward = newFirst > first
        first = newFirst

        val columns = layoutInfo.maxSpan
        val wanted = if (visible.isEmpty()) emptyList()
        else linesAhead(first, visible.last().row, forward, (layoutInfo.totalItemsCount + columns - 1) / columns)
        handles.entries.removeAll { (line, tiles) ->
            (line !in wanted).also { gone -> if (gone) tiles.forEach { it.cancel() } }
        }
        wanted.forEach { line -> handles.getOrPut(line) { scheduleLinePrefetch(line) } }
    }

    override fun LazyGridPrefetchScope.onScroll(delta: Float, layoutInfo: LazyGridLayoutInfo) = Unit

    override fun NestedPrefetchScope.onNestedPrefetch(firstVisibleItemIndex: Int) = Unit
}
