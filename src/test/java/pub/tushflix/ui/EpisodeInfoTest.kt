package pub.tushflix.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pub.tushflix.model.AudioTrack
import pub.tushflix.model.AudioType
import pub.tushflix.model.Episode
import pub.tushflix.model.FileQuality
import pub.tushflix.model.WatchMark

class EpisodeInfoTest {

    @Test
    fun watchedEpisodeHasNoProgress() {
        val info = episodeInfo(2, Episode(number = 3, title = "T", duration = 1442L, watched = 1, watching = WatchMark(status = 1, time = 600)))
        assertTrue(info.watched)
        assertEquals(0, info.percent)
        assertNull(info.timeText)
        assertEquals(2, info.season)
        assertEquals(3, info.number)
    }

    @Test
    fun inProgressEpisodeHasPercentAndTimeParts() {
        val info = episodeInfo(1, Episode(number = 1, duration = 1442L, watching = WatchMark(status = 0, time = 600)))
        assertFalse(info.watched)
        assertEquals(41, info.percent)
        assertEquals("10:00", info.timeText)
        assertEquals("24:02", info.totalText)
    }

    @Test
    fun emptyListsGiveNullFields() {
        val info = episodeInfo(1, Episode(number = 1, duration = 0L, audios = emptyList(), subtitles = emptyList(), files = emptyList()))
        assertNull(info.duration)
        assertNull(info.subtitles)
        assertNull(info.quality)
        assertTrue(info.audioLines.isEmpty())
        assertEquals(0, info.audioMore)
    }

    @Test
    fun sixAudioTracksShowFourLinesAndMore() {
        val audios = (1..6).map { AudioTrack(channels = 2, codec = "ac3", lang = "rus", type = AudioType(title = "Dub $it")) }
        val info = episodeInfo(1, Episode(number = 1, audios = audios))
        assertEquals(4, info.audioLines.size)
        assertEquals(2, info.audioMore)
    }

    @Test
    fun qualityIsTheHighestFile() {
        val files = listOf(
            FileQuality(height = 720, quality = "720p"),
            FileQuality(height = 1080, quality = "1080p"),
        )
        assertEquals("1080p", episodeInfo(1, Episode(number = 1, files = files)).quality)
    }
}
