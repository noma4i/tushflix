package pub.tushflix.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pub.tushflix.model.AudioTrack
import pub.tushflix.model.AudioType
import pub.tushflix.model.Episode
import pub.tushflix.model.Subtitle
import pub.tushflix.model.WatchMark

class EpisodeInfoTest {

    private val dub = "\u041c\u043d\u043e\u0433\u043e\u0433\u043e\u043b\u043e\u0441\u044b\u0439"
    private val original = "\u041e\u0440\u0438\u0433\u0438\u043d\u0430\u043b"

    private fun track(title: String?, channels: Int?, codec: String = "", lang: String = "") =
        AudioTrack(channels = channels, codec = codec, lang = lang, type = AudioType(title = title))

    private fun info(vararg tracks: AudioTrack) = episodeInfo(1, Episode(number = 1, audios = tracks.toList()))

    @Test
    fun equalNamesMergeWithDistinctChannelTags() {
        val merged = info(track(dub, 6, "aac"), track(dub, 2), track(original, 6), track("$dub 5.1", 6, "ac3"))
        assertEquals(listOf(AudioLine(dub, listOf("5.1", "2.0")), AudioLine(original, listOf("5.1"))), merged.audioLines)
        assertEquals(0, merged.audioMore)
    }

    @Test
    fun channelNumbersAndCodecsLeaveTheName() {
        val cases = mapOf(
            "01. Dub 5.1 AC3 (LostFilm)" to "Dub (LostFilm)",
            "Dub, 5.1 aac" to "Dub",
            "Dub (AC3 5.1)" to "Dub",
            "Dub 2 ch E-AC-3" to "Dub",
            "Dub 7.1, DTS-HD (Studio)" to "Dub (Studio)",
        )
        cases.forEach { (title, name) -> assertEquals(title, name, info(track(title, 8)).audioLines.single().name) }
    }

    @Test
    fun channelLayoutTags() {
        val cases = mapOf(1 to listOf("1.0"), 2 to listOf("2.0"), 6 to listOf("5.1"), 8 to listOf("7.1"), 3 to emptyList(), 0 to emptyList())
        cases.forEach { (channels, tags) -> assertEquals("$channels", tags, info(track("Dub", channels)).audioLines.single().channels) }
    }

    @Test
    fun blankNameFallsBackToTheLanguage() {
        val merged = info(track("5.1 ac3", 6, lang = "en"), track(" ", 2, lang = "en"))
        assertEquals(listOf(AudioLine(trackLabel(TrackKind.AUDIO, null, null, "en", null, false),listOf("5.1", "2.0"))), merged.audioLines)
        assertTrue(info(track(null, 2, lang = "und")).audioLines.isEmpty())
    }

    @Test
    fun moreThanFourNamesAreCounted() {
        val many = info(*(1..6).map { track("Dub $it", 2) }.toTypedArray())
        assertEquals(listOf("Dub 1", "Dub 2", "Dub 3", "Dub 4"), many.audioLines.map { it.name })
        assertEquals(2, many.audioMore)
    }

    @Test
    fun lengthInHoursAndMinutes() {
        assertEquals(EpisodeLength(0, 21), episodeLength(21 * 60 + 41L))
        assertEquals(EpisodeLength(1, 5), episodeLength(65 * 60L))
        assertNull(episodeLength(0L))
        assertNull(episodeLength(59L))
    }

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
        val info = episodeInfo(1, Episode(number = 1, duration = 1301L, watching = WatchMark(status = 0, time = 750)))
        assertFalse(info.watched)
        assertEquals(57, info.percent)
        assertEquals("12:30", info.timeText)
        assertEquals("21:41", info.totalText)
    }

    @Test
    fun newEpisodeWithoutDataHasEmptyBlocks() {
        val info = episodeInfo(1, Episode(number = 1, duration = 0L, audios = emptyList(), subtitles = emptyList()))
        assertFalse(info.watched)
        assertEquals(0, info.percent)
        assertNull(info.timeText)
        assertNull(info.length)
        assertTrue(info.audioLines.isEmpty())
        assertTrue(info.subtitles.isEmpty())
    }

    @Test
    fun subtitleLanguagesAreDistinct() {
        val subtitles = listOf("rus", "eng", "RUS", "", "eng").map { Subtitle(lang = it) }
        assertEquals(listOf("RUS", "ENG"), episodeInfo(1, Episode(number = 1, subtitles = subtitles)).subtitles)
    }

    @Test
    fun subtitleTagsKeepRoomForTheMoreTag() {
        val widths = listOf(30, 30, 30, 30)
        assertEquals(4, fittingTags(widths, hidden = 0, moreWidth = 20, gap = 4, available = 132))
        assertEquals(3, fittingTags(widths, hidden = 0, moreWidth = 20, gap = 4, available = 131))
        assertEquals(2, fittingTags(widths, hidden = 3, moreWidth = 20, gap = 4, available = 100))
        assertEquals(0, fittingTags(widths, hidden = 0, moreWidth = 20, gap = 4, available = 40))
    }
}
