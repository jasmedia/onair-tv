package dev.onairtv.app.ui

import android.view.KeyEvent
import dev.onairtv.app.ALL_CHANNELS
import dev.onairtv.app.FAVORITES
import dev.onairtv.app.PlaylistState
import dev.onairtv.app.RECENT
import dev.onairtv.app.data.Channel
import dev.onairtv.app.data.Programme
import dev.onairtv.app.data.ProgrammeHit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelListsTest {

    private fun channel(index: Int, name: String, vararg groups: String) = Channel(
        index = index,
        name = name,
        url = "http://example.com/$index.m3u8",
        logo = null,
        tvgId = null,
        groups = groups.toList(),
        userAgent = null,
        referrer = null,
    )

    private val bbc = channel(0, "BBC World News", "News")
    private val espn = channel(1, "ESPN", "Sports")
    private val sky = channel(2, "Sky Sports News", "News", "Sports")
    private val state = PlaylistState.Ready(
        channels = listOf(bbc, espn, sky),
        groups = listOf(ALL_CHANNELS, FAVORITES, RECENT, "News", "Sports"),
    )

    private fun visible(group: String, favorites: Set<String> = emptySet(), query: String = "") =
        visibleChannels(state, group, favorites, query)

    @Test
    fun searchReturnsToTheResultPlayed() {
        // ESPN is second in the playlist but first here.
        val results = SearchResults("s", listOf(espn, sky), listOf(ProgrammeHit(bbc, Programme(0, 1, "Sport"))))
        assertEquals(0, results.positionOf(espn.url))
        assertEquals(1, results.positionOf(sky.url))
        assertEquals(2, results.positionOf(bbc.url))
        assertEquals(0, results.positionOf("http://example.com/gone"))
        assertEquals(0, results.positionOf(null))
    }

    @Test
    fun allChannels() {
        assertEquals(listOf(bbc, espn, sky), visible(ALL_CHANNELS))
    }

    @Test
    fun favoritesKeepPlaylistOrder() {
        assertEquals(listOf(bbc, sky), visible(FAVORITES, favorites = setOf(sky.url, bbc.url)))
        assertEquals(emptyList<Channel>(), visible(FAVORITES))
        assertEquals(emptyList<Channel>(), visible(FAVORITES, favorites = setOf("http://gone/")))
    }

    @Test
    fun recentKeepsWatchedOrderAndSkipsOtherPlaylists() {
        val recents = listOf(sky.url, "http://other-playlist/", bbc.url)
        assertEquals(listOf(sky, bbc), visibleChannels(state, RECENT, emptySet(), "", recents))
        assertEquals(emptyList<Channel>(), visible(RECENT))
    }

    @Test
    fun countsMatchWhatEachGroupShows() {
        val favorites = setOf(sky.url, "http://gone/")
        val recents = listOf(espn.url, "http://other-playlist/")
        val counts = groupCounts(state, favorites, recents)
        state.groups.forEach { group ->
            assertEquals(group, visibleChannels(state, group, favorites, "", recents).size, counts[group])
        }
        assertEquals(2, counts["News"])
    }

    @Test
    fun namedGroupIncludesMultiGroupChannels() {
        assertEquals(listOf(bbc, sky), visible("News"))
        assertEquals(listOf(espn, sky), visible("Sports"))
    }

    @Test
    fun searchOverridesSelectedGroup() {
        assertEquals(listOf(bbc), visible("Sports", query = "bbc"))
        assertEquals(listOf(bbc, sky), visible(FAVORITES, query = "news"))
    }

    @Test
    fun blankQueryIsNotASearch() {
        assertEquals(listOf(espn, sky), visible("Sports", query = "   "))
    }

    @Test
    fun unknownGroupFallsBackToAllChannels() {
        assertEquals(listOf(bbc, espn, sky), visible("Removed Group"))
        assertEquals(listOf(bbc, espn, sky), visible(""))
    }

    @Test
    fun zapMovesAndWraps() {
        assertEquals(3, zapPosition(2, 1, 5))
        assertEquals(1, zapPosition(2, -1, 5))
        assertEquals(0, zapPosition(4, 1, 5))
        assertEquals(4, zapPosition(0, -1, 5))
    }

    @Test
    fun zapOnSingleChannelStaysPut() {
        assertEquals(0, zapPosition(0, 1, 1))
        assertEquals(0, zapPosition(0, -1, 1))
    }

    @Test
    fun numberKeysMapToDigits() {
        assertEquals(0, digitForKeyCode(KeyEvent.KEYCODE_0))
        assertEquals(9, digitForKeyCode(KeyEvent.KEYCODE_9))
        assertEquals(0, digitForKeyCode(KeyEvent.KEYCODE_NUMPAD_0))
        assertEquals(9, digitForKeyCode(KeyEvent.KEYCODE_NUMPAD_9))
        assertNull(digitForKeyCode(KeyEvent.KEYCODE_DPAD_UP))
        assertNull(digitForKeyCode(KeyEvent.KEYCODE_STAR))
    }

    @Test
    fun dialingAppendsUntilComplete() {
        assertEquals("1", dialDigit("", 1, 250))
        assertEquals("12", dialDigit("1", 2, 250))
        assertFalse(isDialComplete("12", 250))
        assertTrue(isDialComplete("125", 250))
        assertEquals("7", dialDigit("999", 7, 250))
        assertTrue(isDialComplete("5", 9))
    }

    @Test
    fun dialedNumberIsOneBased() {
        assertEquals(0, dialedPosition("1", 250))
        assertEquals(249, dialedPosition("250", 250))
        assertEquals(4, dialedPosition("005", 250))
        assertNull(dialedPosition("0", 250))
        assertNull(dialedPosition("251", 250))
        assertNull(dialedPosition("", 250))
    }

    @Test
    fun hlsDetection() {
        assertTrue(isHlsUrl("http://example.com/live/index.m3u8"))
        assertTrue(isHlsUrl("http://example.com/LIVE.M3U8"))
        assertTrue(isHlsUrl("http://example.com/live.m3u8?token=abc"))
        assertFalse(isHlsUrl("http://example.com/live.ts"))
        assertFalse(isHlsUrl("http://example.com/live"))
    }
}
