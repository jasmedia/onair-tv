package dev.onairtv.app.ui

import androidx.media3.common.PlaybackException
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackRecoveryTest {

    private val network = PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
    private val http = PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS
    private val behindLive = PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW
    private val badFormat = PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED

    private fun recovery(
        code: Int,
        httpStatus: Int? = null,
        hasPlayed: Boolean = true,
        retries: Int = 0,
        canTryHls: Boolean = false,
    ) = recoveryFrom(code, httpStatus, hasPlayed, retries, canTryHls)

    @Test
    fun retriesADroppedStreamWithGrowingDelaysThenGivesUp() {
        val delays = (0..4).map { (recovery(network, retries = it) as Recovery.Reconnect).delayMs }
        assertEquals(listOf(1_000L, 2_000L, 4_000L, 8_000L, 15_000L), delays)
        assertEquals(Recovery.GiveUp, recovery(network, retries = 5))
    }

    @Test
    fun givesUpSoonOnAChannelThatNeverPlayed() {
        assertEquals(Recovery.Reconnect(1_000), recovery(network, hasPlayed = false))
        assertEquals(Recovery.GiveUp, recovery(network, hasPlayed = false, retries = 1))
    }

    @Test
    fun rejoinsLiveAtOnceButNotInATightLoop() {
        assertEquals(Recovery.Reconnect(0), recovery(behindLive))
        assertEquals(Recovery.Reconnect(2_000), recovery(behindLive, retries = 1))
    }

    @Test
    fun retriesHttpErrorsThatMayPass() {
        for (status in listOf(408, 429, 500, 503)) {
            assertEquals(Recovery.Reconnect(1_000), recovery(http, status, hasPlayed = false))
        }
        for (status in listOf(403, 404)) {
            assertEquals(Recovery.GiveUp, recovery(http, status, hasPlayed = false))
            assertEquals(Recovery.Reconnect(1_000), recovery(http, status, hasPlayed = true))
        }
    }

    @Test
    fun triesHlsWhenTheFormatIsNotRecognised() {
        assertEquals(Recovery.TryAsHls, recovery(badFormat, hasPlayed = false, canTryHls = true))
        assertEquals(Recovery.GiveUp, recovery(badFormat, hasPlayed = false))
    }

    @Test
    fun neverSwitchesFormatOnAStreamThatPlayed() {
        assertEquals(Recovery.GiveUp, recovery(badFormat, canTryHls = true))
        assertEquals(Recovery.GiveUp, recovery(network, retries = 5, canTryHls = true))
    }
}
