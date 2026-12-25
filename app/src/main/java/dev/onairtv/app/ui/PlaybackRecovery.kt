package dev.onairtv.app.ui

import androidx.annotation.OptIn
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi

/** What to do about a playback error. */
internal sealed interface Recovery {
    data class Reconnect(val delayMs: Long) : Recovery
    data object TryAsHls : Recovery
    data object GiveUp : Recovery
}

private val RETRY_DELAYS_MS = longArrayOf(1_000, 2_000, 4_000, 8_000, 15_000)

/** A channel that has never played is probably dead, so it's reported soon rather than retried for long. */
private const val RETRIES_BEFORE_PLAYING = 1

/**
 * @param httpStatus the server's answer, when [errorCode] is about one.
 * @param hasPlayed whether the channel has played since it was tuned to.
 * @param retries how many reconnects in a row have failed so far.
 * @param canTryHls whether the URL might be an HLS stream that wasn't opened as one.
 */
@OptIn(UnstableApi::class)
internal fun recoveryFrom(
    errorCode: Int,
    httpStatus: Int?,
    hasPlayed: Boolean,
    retries: Int,
    canTryHls: Boolean,
): Recovery {
    val temporary = when (errorCode) {
        PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
        -> true
        // Once a channel has played, even a 404 may only mean that a piece of it has expired.
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ->
            hasPlayed || httpStatus == 408 || httpStatus == 429 || (httpStatus ?: 0) >= 500
        else -> false
    }
    val limit = if (hasPlayed) RETRY_DELAYS_MS.size else RETRIES_BEFORE_PLAYING
    return when {
        temporary && retries < limit -> Recovery.Reconnect(
            // Nothing is wrong with the connection here: playback only has to move up to live.
            if (errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW && retries == 0) 0
            else RETRY_DELAYS_MS[retries],
        )
        canTryHls && !hasPlayed -> Recovery.TryAsHls
        else -> Recovery.GiveUp
    }
}
