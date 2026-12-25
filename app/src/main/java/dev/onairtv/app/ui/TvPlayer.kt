package dev.onairtv.app.ui

import android.content.Context
import android.os.Handler
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import dev.onairtv.app.R
import dev.onairtv.app.data.Channel
import dev.onairtv.app.data.DEFAULT_USER_AGENT

/** [Paused] is only for when another app has taken over the sound: live TV has no pause button. */
internal enum class PlayerStatus { Loading, Playing, Paused, Failed }

/** Playing for this long means a reconnect worked, so the next drop gets a full set of retries. */
private const val STEADY_AFTER_MS = 30_000L

/**
 * The one ExoPlayer, and what it's doing. The preview in the guide and the full screen share it, so
 * going from one to the other carries on with the same stream instead of connecting again.
 */
@OptIn(UnstableApi::class)
@Stable
class TvPlayer internal constructor(context: Context) {

    internal val player = ExoPlayer.Builder(context)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(),
            /* handleAudioFocus = */ true,
        )
        .build()
        .apply { playWhenReady = true }

    /** The channel tuned to, or null when there's none or another is about to replace it. */
    internal var channel by mutableStateOf<Channel?>(null)
        private set
    internal var status by mutableStateOf(PlayerStatus.Loading)
        private set
    internal var errorText by mutableStateOf<String?>(null)
        private set
    internal var tracks by mutableStateOf(Tracks.EMPTY)
        private set
    internal var trackParameters by mutableStateOf(player.trackSelectionParameters)
        private set
    internal var videoFormat by mutableStateOf<Format?>(null)
        private set

    private var triedAsHls = false
    private var hasPlayed = false
    private var retries = 0
    /** When the current connection started playing, or 0 if it hasn't. */
    private var playingSince = 0L
    private var inBackground = false
    private val handler = Handler(player.applicationLooper)
    private val reconnect = Runnable { connectAgain() }

    init {
        player.addListener(object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) {
                this@TvPlayer.tracks = tracks
            }

            override fun onTrackSelectionParametersChanged(parameters: TrackSelectionParameters) {
                trackParameters = parameters
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (channel == null) return // still the previous channel's stream
                if (state == Player.STATE_READY) {
                    hasPlayed = true
                    if (playingSince == 0L) playingSince = SystemClock.elapsedRealtime()
                }
                if (status == PlayerStatus.Paused) return
                when (state) {
                    Player.STATE_BUFFERING -> if (status != PlayerStatus.Failed) status = PlayerStatus.Loading
                    Player.STATE_READY -> status = PlayerStatus.Playing
                    else -> Unit
                }
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (channel == null || playWhenReady) return
                if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS) {
                    handler.removeCallbacks(reconnect)
                    status = PlayerStatus.Paused
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val ch = channel ?: return
                // Nobody is watching, so don't keep the network busy: resume() connects again.
                if (inBackground || status == PlayerStatus.Paused) return
                if (playingSince != 0L && SystemClock.elapsedRealtime() - playingSince >= STEADY_AFTER_MS) {
                    retries = 0
                }
                playingSince = 0L
                val recovery = recoveryFrom(
                    errorCode = error.errorCode,
                    httpStatus = (error.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode,
                    hasPlayed = hasPlayed,
                    retries = retries,
                    canTryHls = !triedAsHls && !isHlsUrl(ch.url),
                )
                when (recovery) {
                    is Recovery.Reconnect -> {
                        retries++
                        status = PlayerStatus.Loading
                        handler.postDelayed(reconnect, recovery.delayMs)
                    }
                    Recovery.TryAsHls -> {
                        triedAsHls = true
                        retries = 0
                        player.playChannel(ch, forceHls = true)
                    }
                    Recovery.GiveUp -> {
                        status = PlayerStatus.Failed
                        errorText = error.errorCodeName
                    }
                }
            }
        })
        // Unlike the track list, this also reports each switch between qualities on Auto.
        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onVideoInputFormatChanged(
                eventTime: AnalyticsListener.EventTime,
                format: Format,
                decoderReuseEvaluation: DecoderReuseEvaluation?,
            ) {
                if (channel != null) videoFormat = format
            }
        })
    }

    /** Whether [channel] is what's on, so there's no need to [tune] to it. */
    internal fun isOn(channel: Channel): Boolean =
        this.channel?.url == channel.url && status != PlayerStatus.Failed

    /** Forgets the current channel ahead of a [tune]; its stream plays on until then. */
    internal fun clear() {
        handler.removeCallbacks(reconnect)
        channel = null
        status = PlayerStatus.Loading
        errorText = null
        videoFormat = null
    }

    internal fun tune(channel: Channel) {
        clear()
        // A quality or language picked for the last channel means nothing on this one.
        player.trackSelectionParameters =
            player.trackSelectionParameters.buildUpon().clearOverrides().build()
        this.channel = channel
        reload()
    }

    /** Connects to the current channel again, keeping the tracks picked for it. */
    internal fun reload() {
        val ch = channel ?: return
        handler.removeCallbacks(reconnect)
        status = PlayerStatus.Loading
        errorText = null
        triedAsHls = false
        hasPlayed = false
        retries = 0
        playingSince = 0L
        player.playChannel(ch, forceHls = false)
    }

    /** Picks a failed stream up again, as the same format. Live TV rejoins at what's on now. */
    private fun connectAgain() {
        if (player.isCurrentMediaItemLive || !player.isCurrentMediaItemSeekable) {
            player.seekToDefaultPosition()
        }
        player.prepare()
    }

    /** Stops the picture and sound while the app is out of sight. */
    internal fun pauseInBackground() {
        inBackground = true
        handler.removeCallbacks(reconnect)
        player.pause()
    }

    /** Carries on after [pauseInBackground] or [PlayerStatus.Paused], from what's on now if it's live. */
    internal fun resume() {
        inBackground = false
        if (channel != null) {
            if (player.playerError != null) {
                status = PlayerStatus.Loading
                errorText = null
                retries = 0
                playingSince = 0L
                connectAgain()
            } else {
                if (status == PlayerStatus.Paused) {
                    status = if (player.playbackState == Player.STATE_READY) PlayerStatus.Playing
                    else PlayerStatus.Loading
                }
                if (player.isCurrentMediaItemLive) player.seekToDefaultPosition()
            }
        }
        player.play()
    }

    internal fun release() {
        handler.removeCallbacks(reconnect)
        player.release()
    }

    internal fun selectTrack(choice: TrackChoice) {
        player.trackSelectionParameters =
            player.trackSelectionParameters.buildUpon().apply(choice.apply).build()
    }

    /** Lets go of the stream, for when no screen is showing it. */
    internal fun stop() {
        clear()
        player.stop()
        player.clearMediaItems()
    }
}

/** The app's [TvPlayer], paused while the app is in the background (Home button). */
@Composable
internal fun rememberTvPlayer(): TvPlayer {
    val context = LocalContext.current
    val tv = remember { TvPlayer(context) }
    DisposableEffect(tv) { onDispose { tv.release() } }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, tv) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> tv.pauseInBackground()
                Lifecycle.Event.ON_START -> tv.resume()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    return tv
}

/** The picture, with the logo over it while it loads. The last one shown takes over the video from any other. */
@OptIn(UnstableApi::class)
@Composable
internal fun TvVideo(tv: TvPlayer, size: PictureSize, modifier: Modifier = Modifier) {
    val awake = tv.status == PlayerStatus.Loading || tv.status == PlayerStatus.Playing
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        AndroidView(
            factory = { ctx ->
                (LayoutInflater.from(ctx).inflate(R.layout.player_view, null) as PlayerView).apply {
                    player = tv.player
                    useController = false
                    isFocusable = false
                    descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                }
            },
            update = {
                it.resizeMode = size.resizeMode
                it.keepScreenOn = awake
            },
            // The view listens to the player, which outlives it.
            onRelease = { it.player = null },
            modifier = Modifier.fillMaxSize(),
        )
        // With no channel, the last one is still playing until the next is tuned to.
        if (tv.channel != null && tv.status == PlayerStatus.Loading) {
            val logo = (maxHeight * 0.2f).coerceIn(40.dp, 88.dp)
            PlayerTheme {
                // The dark plate keeps the logo visible over a bright picture that has stalled.
                LoadingLogo(
                    size = logo,
                    modifier = Modifier
                        .background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(logo / 4))
                        .padding(logo / 4),
                )
            }
        }
    }
}

/** Builds a media source with the channel's own User-Agent / Referer and starts playback. */
@OptIn(UnstableApi::class)
private fun ExoPlayer.playChannel(channel: Channel, forceHls: Boolean) {
    val headers = buildMap {
        channel.referrer?.let { put("Referer", it) }
    }
    val dataSourceFactory = DefaultHttpDataSource.Factory()
        .setUserAgent(channel.userAgent ?: DEFAULT_USER_AGENT)
        .setAllowCrossProtocolRedirects(true)
        .setConnectTimeoutMs(10_000)
        .setReadTimeoutMs(15_000)
        .setDefaultRequestProperties(headers)

    val item = MediaItem.Builder()
        .setUri(channel.url)
        .apply {
            if (forceHls || isHlsUrl(channel.url)) {
                setMimeType(MimeTypes.APPLICATION_M3U8)
            }
        }
        .build()

    val source = DefaultMediaSourceFactory(dataSourceFactory).createMediaSource(item)
    setMediaSource(source)
    prepare()
    play()
}

internal fun isHlsUrl(url: String): Boolean = url.contains(".m3u8", ignoreCase = true)
