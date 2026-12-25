package dev.onairtv.app.ui

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PlayerTracksTest {

    private val defaults =
        TrackSelectionParameters.Builder(ApplicationProvider.getApplicationContext()).build()

    private fun video(height: Int) = Format.Builder()
        .setSampleMimeType(MimeTypes.VIDEO_H264).setWidth(height * 16 / 9).setHeight(height).build()

    private fun audio(language: String?, channels: Int = 2) = Format.Builder()
        .setSampleMimeType(MimeTypes.AUDIO_AAC).setLanguage(language).setChannelCount(channels).build()

    private fun text(language: String?, mimeType: String = MimeTypes.TEXT_VTT) =
        Format.Builder().setSampleMimeType(mimeType).setLanguage(language).build()

    private fun group(vararg formats: Format, selected: Boolean = false, supported: Boolean = true) =
        Tracks.Group(
            TrackGroup(formats.first().toString(), *formats),
            false,
            IntArray(formats.size) { if (supported) C.FORMAT_HANDLED else C.FORMAT_UNSUPPORTED_TYPE },
            BooleanArray(formats.size) { selected },
        )

    private fun tracks(vararg groups: Tracks.Group) = Tracks(groups.toList())

    private fun TrackSelectionParameters.with(choice: TrackChoice) =
        buildUpon().apply(choice.apply).build()

    private fun List<TrackChoice>.labels() = map { it.label }

    @Test
    fun optionsAreHiddenWhenThereIsNothingToChoose() {
        val plain = tracks(group(video(720)), group(audio("en")))
        assertTrue(audioChoices(plain).isEmpty())
        assertTrue(subtitleChoices(plain).isEmpty())
        assertTrue(qualityChoices(plain, defaults, 720).isEmpty())
        assertTrue(qualityChoices(Tracks.EMPTY, defaults, null).isEmpty())
    }

    @Test
    fun audioListsLanguagesAndSkipsUnplayableOnes() {
        val choices = audioChoices(
            tracks(
                group(audio("en"), selected = true),
                group(audio("fr", channels = 6)),
                group(audio("de"), supported = false),
            ),
        )
        assertEquals(listOf("English, stereo", "French, 5.1"), choices.labels())
        assertEquals(listOf(true, false), choices.map { it.selected })
    }

    @Test
    fun subtitlesCanBeTurnedOnAndOff() {
        val choices = subtitleChoices(tracks(group(text("en"))))
        assertEquals(listOf("Off", "English"), choices.labels())
        assertTrue(choices[0].selected)

        val on = defaults.with(choices[1])
        assertFalse(C.TRACK_TYPE_TEXT in on.disabledTrackTypes)
        assertEquals(1, on.overrides.size)

        val off = on.with(choices[0])
        assertTrue(C.TRACK_TYPE_TEXT in off.disabledTrackTypes)
        assertTrue(off.overrides.isEmpty())
    }

    @Test
    fun captionsThePlayerOnlyGuessedAtAreNotOffered() {
        assertTrue(subtitleChoices(tracks(group(text(null, MimeTypes.APPLICATION_CEA608)))).isEmpty())
        assertEquals(
            listOf("Off", "English"),
            subtitleChoices(tracks(group(text("en", MimeTypes.APPLICATION_CEA608)))).labels(),
        )
    }

    @Test
    fun qualityIsBestFirstAndAutoShowsWhatIsPlaying() {
        val all = tracks(group(video(360), video(1080), video(720), selected = true))
        val choices = qualityChoices(all, defaults, 720)
        assertEquals(listOf("Auto (720p)", "1080p", "720p", "360p"), choices.labels())
        assertEquals(listOf(true, false, false, false), choices.map { it.selected })

        val fixed = defaults.with(choices[1])
        val after = qualityChoices(all, fixed, 1080)
        assertEquals(listOf("Auto", "1080p", "720p", "360p"), after.labels())
        assertEquals("1080p", after.single { it.selected }.label)
        assertTrue(fixed.with(after[0]).overrides.isEmpty())
    }

    @Test
    fun labelsAreNeverRepeated() {
        assertEquals(
            listOf("English (1)", "Track 2", "English (2)"),
            distinctLabels(listOf("English", null, "English")),
        )
    }

    @Test
    fun detailsShowOnlyWhatIsKnown() {
        assertEquals("1280 × 720, H.264", streamDetails(video(720)))
        assertEquals(
            "1280 × 720, 50 fps, H.264, 4.8 Mbit/s",
            streamDetails(video(720).buildUpon().setFrameRate(50f).setAverageBitrate(4_800_000).build()),
        )
        assertEquals("", streamDetails(Format.Builder().build()))
    }
}
