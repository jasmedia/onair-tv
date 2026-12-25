package dev.onairtv.app.ui

import dev.onairtv.app.data.Programme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.TimeZone

class GuideGridTest {

    private val utc = TimeZone.getTimeZone("UTC")

    /** 2026-09-20T12:00:00Z, and minutes from it. */
    private val noon = 1_789_905_600_000L
    private fun at(minutes: Int) = noon + minutes * 60_000L
    private fun minutes(time: Long?) = time?.let { ((it - noon) / 60_000L).toInt() }

    private fun programme(start: Int, stop: Int, title: String) = Programme(at(start), at(stop), title)

    private val listed = listOf(
        programme(-20, 40, "News"),
        programme(41, 60, "Weather"), // a minute after the news
        programme(90, 200, "Film"), // after half an hour of nothing
    )

    private fun cells(programmes: List<Programme>, from: Int, to: Int) =
        guideCells(programmes, at(from), at(to))
            .map { Triple(minutes(it.start), minutes(it.stop), it.programme?.title) }

    @Test
    fun cellsAreCutToTheWindowAndGapsFilled() {
        assertEquals(
            listOf(
                Triple(0, 40, "News"),
                Triple(40, 60, "Weather"), // closes the one-minute gap
                Triple(60, 90, null),
                Triple(90, 100, "Film"),
            ),
            cells(listed, 0, 100),
        )
    }

    @Test
    fun aWindowWithNothingListedIsOneGap() {
        assertEquals(listOf(Triple(0, 100, null)), cells(emptyList(), 0, 100))
        assertEquals(listOf(Triple(300, 400, null)), cells(listed, 300, 400))
    }

    @Test
    fun overlappingProgrammesDontOverlapOnScreen() {
        val overlapping = listOf(programme(0, 60, "Long"), programme(10, 20, "Inside"), programme(50, 90, "Late"))
        assertEquals(listOf(Triple(0, 60, "Long"), Triple(60, 90, "Late")), cells(overlapping, 0, 90))
    }

    @Test
    fun steppingVisitsEveryCellAndComesBack() {
        fun step(time: Int, forward: Boolean) = minutes(guideStep(listed, at(time), at(10), forward))

        assertEquals(40, step(10, true))
        assertEquals(60, step(40, true))
        assertEquals(90, step(60, true))
        assertNull(step(90, true)) // the last one listed
        assertEquals(60, step(90, false))
        assertEquals(40, step(60, false))
        assertEquals(10, step(40, false)) // what's on: back to now, not to when it began
        assertNull(step(10, false)) // on to the groups
    }

    @Test
    fun steppingInARowWithoutAGuideGoesNowhere() {
        assertNull(guideStep(emptyList(), at(10), at(10), forward = true))
        assertNull(guideStep(emptyList(), at(10), at(10), forward = false))
    }

    @Test
    fun findsTheCellInFocus() {
        fun title(time: Int) = guideCellAt(listed, at(time), at(10)).programme?.title

        assertEquals("News", title(10))
        assertEquals("Film", title(120))
        assertNull(title(70))
        assertNull(title(500)) // past what's listed
    }

    @Test
    fun theWindowOnlyMovesWhenItHasTo() {
        fun start(current: Int?, time: Int, now: Int) =
            minutes(guideWindowStart(current?.let(::at), at(time), at(now), span = at(100) - noon, utc))

        assertEquals(0, start(null, 10, 10))
        assertEquals(0, start(null, 70, 10)) // still leaves half an hour of it showing
        assertEquals(60, start(null, 85, 10))
        assertEquals(60, start(60, 70, 10))
        assertEquals(30, start(60, 40, 10))
        assertEquals(30, start(0, 40, 35)) // the clock has passed the window's start
    }

    @Test
    fun halfHoursFollowTheWallClock() {
        assertEquals(30, minutes(halfHourOf(at(44), utc)))
        // Nepal is 5:45 ahead, so its half hours fall on our quarters.
        assertEquals(15, minutes(halfHourOf(at(44), TimeZone.getTimeZone("Asia/Kathmandu"))))
    }

    @Test
    fun movingByLinesKeepsTheColumn() {
        fun move(index: Int, lines: Int) = moveByLines(index, lines, columns = 5, size = 12)

        assertEquals(7, move(2, 1))
        assertEquals(2, move(7, -1))
        assertEquals(2, move(2, -1)) // already on the first line
        assertEquals(11, move(9, 1)) // the last line has only two
        assertEquals(11, move(11, 1))
    }

    @Test
    fun movingByLinesInAListIsOneChannelAtATime() {
        assertEquals(1, moveByLines(0, 1, columns = 1, size = 3))
        assertEquals(0, moveByLines(0, -1, columns = 1, size = 3))
        assertEquals(2, moveByLines(2, 1, columns = 1, size = 3))
    }

    @Test
    fun theNextLinesAreTheOnesInTheWayItMoves() {
        assertEquals(listOf(8, 9), linesAhead(first = 5, last = 7, forward = true, size = 20))
        assertEquals(listOf(4, 3), linesAhead(first = 5, last = 7, forward = false, size = 20))
        assertEquals(listOf(8), linesAhead(first = 5, last = 7, forward = true, size = 9))
        assertEquals(emptyList<Int>(), linesAhead(first = 0, last = 2, forward = false, size = 9))
    }

    @Test
    fun rowsScrollToKeepANeighbourInView() {
        assertEquals(0, firstRowFor(row = 3, first = 0, fitting = 7, size = 20))
        assertEquals(1, firstRowFor(row = 6, first = 0, fitting = 7, size = 20))
        assertEquals(4, firstRowFor(row = 5, first = 5, fitting = 7, size = 20))
        assertEquals(0, firstRowFor(row = 0, first = 0, fitting = 7, size = 20))
        assertEquals(13, firstRowFor(row = 19, first = 12, fitting = 7, size = 20))
        assertEquals(0, firstRowFor(row = 2, first = 0, fitting = 7, size = 3))
    }
}
