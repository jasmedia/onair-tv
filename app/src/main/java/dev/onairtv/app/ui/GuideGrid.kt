package dev.onairtv.app.ui

import dev.onairtv.app.data.Programme
import java.util.TimeZone

private const val MINUTE = 60_000L
internal const val HALF_HOUR = 30 * MINUTE

/** Guides often leave a moment between programmes. Anything shorter than this isn't shown as a gap. */
private const val MIN_GAP = 5 * MINUTE

/** A stretch of one channel's row in the guide; [programme] is null where nothing is listed. */
internal data class GuideCell(val start: Long, val stop: Long, val programme: Programme?)

/** What fills a channel's row between [from] and [to]: its programmes, cut to fit, and the gaps. */
internal fun guideCells(programmes: List<Programme>, from: Long, to: Long): List<GuideCell> {
    val cells = ArrayList<GuideCell>()
    var at = from
    for (programme in programmes) {
        if (programme.start >= to || at >= to) break
        if (programme.stop <= at) continue // over, or inside the one before
        if (programme.start - at >= MIN_GAP) {
            cells += GuideCell(at, programme.start, null)
            at = programme.start
        }
        val stop = minOf(programme.stop, to)
        cells += GuideCell(at, stop, programme)
        at = stop
    }
    if (to - at >= MIN_GAP || cells.isEmpty()) cells += GuideCell(at, to, null)
    return cells
}

/** The cells the focus can visit: from [now] to the end of what's listed, and at least past [time]. */
private fun reachableCells(programmes: List<Programme>, time: Long, now: Long): List<GuideCell> =
    guideCells(programmes, now, maxOf(programmes.lastOrNull()?.stop ?: 0L, time + HALF_HOUR))

private fun List<GuideCell>.indexAt(time: Long): Int =
    indexOfFirst { time < it.stop }.let { if (it >= 0) it else lastIndex }

/** The cell at [time], where the focus is. */
internal fun guideCellAt(programmes: List<Programme>, time: Long, now: Long): GuideCell =
    reachableCells(programmes, time, now).let { it[it.indexAt(time)] }

/** Where ▶ or ◀ takes the focus from [time]: the start of that cell, or null if there's none. */
internal fun guideStep(programmes: List<Programme>, time: Long, now: Long, forward: Boolean): Long? {
    val cells = reachableCells(programmes, time, now)
    return cells.getOrNull(cells.indexAt(time) + if (forward) 1 else -1)?.start
}

/** The half hour [time] is in, by the clock on the wall: not every time zone is a whole hour off. */
internal fun halfHourOf(time: Long, zone: TimeZone = TimeZone.getDefault()): Long {
    val offset = zone.getOffset(time)
    return (time + offset).floorDiv(HALF_HOUR) * HALF_HOUR - offset
}

/**
 * Where the grid should start to have [time] in view: where it is ([current]) if it can stay. It
 * never starts before the half hour that [now] is in.
 */
internal fun guideWindowStart(
    current: Long?,
    time: Long,
    now: Long,
    span: Long,
    zone: TimeZone = TimeZone.getDefault(),
): Long {
    val earliest = halfHourOf(now, zone)
    val start = maxOf(current ?: earliest, earliest)
    // A cell starting in the last half hour would barely show.
    val fits = time >= start && time <= start + span - HALF_HOUR
    return if (fits) start else maxOf(halfHourOf(time, zone), earliest)
}

/**
 * Where moving [lines] down (or up, if negative) goes from [index], with [columns] channels to a line.
 * It stays put at the ends, and a last line that's too short is entered at its last channel.
 */
internal fun moveByLines(index: Int, lines: Int, columns: Int, size: Int): Int {
    val line = index / columns + lines
    if (line < 0 || line > (size - 1) / columns) return index
    return minOf(line * columns + index % columns, size - 1)
}

/** The first row to show so that [row] is on screen, with a neighbour on each side where there is one. */
internal fun firstRowFor(row: Int, first: Int, fitting: Int, size: Int): Int {
    val start = when {
        fitting < 3 -> row
        row <= first -> row - 1
        row >= first + fitting - 1 -> row - fitting + 2
        else -> first
    }
    return start.coerceIn(0, maxOf(0, size - fitting))
}
