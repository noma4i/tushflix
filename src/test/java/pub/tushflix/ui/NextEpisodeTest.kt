package pub.tushflix.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pub.tushflix.model.Episode
import pub.tushflix.model.FileQuality
import pub.tushflix.model.Item
import pub.tushflix.model.Season
import pub.tushflix.model.StreamUrls

class NextEpisodeTest {

    private fun episode(id: Int, stream: Boolean = true) = Episode(
        id = id,
        number = id % 10,
        files = if (stream) listOf(FileQuality(height = 1080, urls = StreamUrls(hls4 = "https://example.test/$id"))) else emptyList(),
    )

    private val serial = Item(
        id = 1,
        videos = emptyList(),
        seasons = listOf(
            Season(number = 1, episodes = listOf(episode(11), episode(12))),
            Season(number = 2, episodes = emptyList()),
            Season(number = 3, episodes = listOf(episode(31, stream = false), episode(32))),
        ),
    )

    @Test
    fun nextInTheSeason() {
        val next = nextMedia(serial, 11)
        assertEquals(12, next?.media?.id)
        assertEquals(1, next?.season?.number)
    }

    @Test
    fun seasonBorderSkipsAnEmptySeasonAndAnEpisodeWithoutUrl() {
        val next = nextMedia(serial, 12)
        assertEquals(32, next?.media?.id)
        assertEquals(3, next?.season?.number)
    }

    @Test
    fun nothingAfterTheLastEpisode() {
        assertNull(nextMedia(serial, 32))
    }

    @Test
    fun nothingForAFilm() {
        assertNull(nextMedia(Item(id = 2, videos = listOf(episode(7))), 7))
    }

    @Test
    fun nothingForAnUnknownId() {
        assertNull(nextMedia(serial, 999))
        assertNull(nextMedia(null, 11))
    }

    @Test
    fun twoEndedStartOneEpisode() {
        val gate = NextEpisodeGate()
        gate.started(11)
        assertEquals(12, gate.ended(serial, enabled = true, stopped = false)?.media?.id)
        assertNull(gate.ended(serial, enabled = true, stopped = false))
        gate.started(12)
        assertEquals(32, gate.ended(serial, enabled = true, stopped = false)?.media?.id)
    }

    @Test
    fun settingOffAndStoppedScreenStartNothing() {
        val gate = NextEpisodeGate()
        gate.started(11)
        assertNull(gate.ended(serial, enabled = false, stopped = false))
        assertNull(gate.ended(serial, enabled = true, stopped = true))
    }

    @Test
    fun aReleasedPlayerStartsNothing() {
        val gate = NextEpisodeGate()
        gate.started(11)
        gate.reset()
        assertNull(gate.ended(serial, enabled = true, stopped = false))
    }

    private val tracks = listOf(
        TrackTag("Original (ENG)", "eng", 6),
        TrackTag("Studio B (RUS)", "rus", 6),
        TrackTag("Dub (RUS)", "rus", 2),
    )

    @Test
    fun sameLabelWins() {
        assertEquals(2, matchTrack(TrackTag("Dub (RUS)", "rus", 6), tracks))
    }

    @Test
    fun sameLanguageAndChannelsWithAnotherStudio() {
        assertEquals(1, matchTrack(TrackTag("Studio A (RUS)", "rus", 6), tracks))
    }

    @Test
    fun noMatchIsNull() {
        assertNull(matchTrack(TrackTag("Dub (FRE)", "fre", 6), tracks))
        assertNull(matchTrack(TrackTag("Studio A (RUS)", "rus", 8), tracks))
    }

    @Test
    fun subtitlesMatchByLabelOnly() {
        val subtitles = listOf(TrackTag("Russian (forced)"), TrackTag("English"))
        assertEquals(1, matchTrack(TrackTag("English"), subtitles))
        assertNull(matchTrack(TrackTag("Russian"), subtitles))
    }

    @Test
    fun subtitlesAreOnOnlyByAPickWithAMatch() {
        val tracks = listOf(TrackTag("Russian (forced)"), TrackTag("English"))
        assertNull(textTrackIndex(null, tracks))
        assertNull(textTrackIndex(TextPick(null), tracks))
        assertEquals(1, textTrackIndex(TextPick("English"), tracks))
        assertNull(textTrackIndex(TextPick("French"), tracks))
    }

    @Test
    fun qualityClassIgnoresTheBitrateAndAMissingClassIsNull() {
        val classes = listOf("1080p \u00b7 4500 kbps", "720p").map { TrackTag(qualityClass(it)) }
        assertEquals(0, matchTrack(TrackTag(qualityClass("1080p")), classes))
        assertNull(matchTrack(TrackTag("2160p"), classes))
    }
}
