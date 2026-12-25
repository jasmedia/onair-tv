package dev.onairtv.app.ui

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import java.util.Locale

/** One entry of an options list, and what picking it changes in the player. */
internal class TrackChoice(
    val label: String,
    val selected: Boolean,
    val apply: TrackSelectionParameters.Builder.() -> Unit,
)

/** The audio tracks to choose between, or nothing when the channel has just one. */
internal fun audioChoices(tracks: Tracks): List<TrackChoice> {
    val groups = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO && it.isSupported }
    if (groups.size < 2) return emptyList()
    val labels = distinctLabels(groups.map { audioLabel(it.getTrackFormat(0)) })
    return groups.mapIndexed { i, group ->
        TrackChoice(labels[i], group.isSelected) {
            setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, group.supportedTracks()))
        }
    }
}

/** "Off" and the channel's subtitles, or nothing when it has none. */
@OptIn(UnstableApi::class)
internal fun subtitleChoices(tracks: Tracks): List<TrackChoice> {
    val groups = tracks.groups.filter {
        it.type == C.TRACK_TYPE_TEXT && it.isSupported && !isGuessedCaptions(it.getTrackFormat(0))
    }
    if (groups.isEmpty()) return emptyList()
    val labels = distinctLabels(groups.map { it.getTrackFormat(0).name() })
    val off = TrackChoice("Off", groups.none { it.isSelected }) {
        clearOverridesOfType(C.TRACK_TYPE_TEXT)
        setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
    }
    return listOf(off) + groups.mapIndexed { i, group ->
        TrackChoice(labels[i], group.isSelected) {
            setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, group.supportedTracks()))
        }
    }
}

/**
 * "Auto" and each resolution, best first, or nothing when there's only one. [currentHeight] is the
 * resolution playing now, which Auto shows.
 */
internal fun qualityChoices(
    tracks: Tracks,
    parameters: TrackSelectionParameters,
    currentHeight: Int?,
): List<TrackChoice> {
    // Every resolution of a stream is in one group; a second would be e.g. another camera angle.
    val video = tracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO && it.isSupported }
    val group = video.firstOrNull { it.isSelected } ?: video.firstOrNull() ?: return emptyList()
    val byHeight = group.supportedTracks()
        .groupBy { group.getTrackFormat(it).height }
        .filterKeys { it != Format.NO_VALUE }
        .toSortedMap(reverseOrder())
    if (byHeight.size < 2) return emptyList()

    val chosen = parameters.overrides[group.mediaTrackGroup]?.trackIndices?.toSet()
    val auto = TrackChoice(
        "Auto" + if (chosen == null && currentHeight != null) " (${currentHeight}p)" else "",
        chosen == null,
    ) { clearOverridesOfType(C.TRACK_TYPE_VIDEO) }
    return listOf(auto) + byHeight.map { (height, indices) ->
        TrackChoice("${height}p", chosen == indices.toSet()) {
            setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, indices))
        }
    }
}

private fun Tracks.Group.supportedTracks(): List<Int> = (0 until length).filter(::isTrackSupported)

/**
 * ExoPlayer adds a closed-caption track to any stream that doesn't declare its captions, in case
 * there are some. Offering it would put a dead "Subtitles" option on nearly every channel.
 */
@OptIn(UnstableApi::class)
private fun isGuessedCaptions(format: Format): Boolean {
    val captions = MimeTypes.APPLICATION_CEA608
    val isCaptions = format.sampleMimeType == captions || format.codecs == captions ||
        format.sampleMimeType == MimeTypes.APPLICATION_CEA708
    return isCaptions && format.language == null && format.label == null
}

private fun Format.name(): String? =
    label?.takeIf { it.isNotBlank() }
        ?: language?.takeIf { it != C.LANGUAGE_UNDETERMINED }
            ?.let { Locale.forLanguageTag(it).displayLanguage }?.takeIf { it.isNotBlank() }

private fun audioLabel(format: Format): String? {
    val channels = channelLabel(format.channelCount)
    return format.name()?.let { if (channels == null) it else "$it, ${channels.lowercase()}" }
}

/** "Stereo", "5.1"…, or null when the stream doesn't say. */
internal fun channelLabel(channelCount: Int): String? = when (channelCount) {
    1 -> "Mono"
    2 -> "Stereo"
    6 -> "5.1"
    8 -> "7.1"
    else -> null
}

/** Names the unnamed ("Track 2") and numbers repeats, so no two entries look the same. */
internal fun distinctLabels(names: List<String?>): List<String> {
    val filled = names.mapIndexed { i, name -> name ?: "Track ${i + 1}" }
    return filled.mapIndexed { i, name ->
        if (filled.count { it == name } == 1) name
        else "$name (${filled.take(i + 1).count { it == name }})"
    }
}

/** What's known about the picture, e.g. `"1920 × 1080, 50 fps, H.264, 4.8 Mbit/s"`. */
@OptIn(UnstableApi::class)
internal fun streamDetails(format: Format): String = listOfNotNull(
    if (format.width > 0 && format.height > 0) "${format.width} × ${format.height}" else null,
    if (format.frameRate > 0) "${Math.round(format.frameRate)} fps" else null,
    when (format.sampleMimeType) {
        MimeTypes.VIDEO_H264 -> "H.264"
        MimeTypes.VIDEO_H265 -> "HEVC"
        MimeTypes.VIDEO_MPEG2 -> "MPEG-2"
        MimeTypes.VIDEO_VP9 -> "VP9"
        MimeTypes.VIDEO_AV1 -> "AV1"
        MimeTypes.VIDEO_DOLBY_VISION -> "Dolby Vision"
        else -> null
    },
    if (format.bitrate > 0) "%.1f Mbit/s".format(Locale.ROOT, format.bitrate / 1_000_000f) else null,
).joinToString(", ")
