package pub.tushflix.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pub.tushflix.model.Episode
import pub.tushflix.model.Item
import pub.tushflix.model.Season

class PlayerResumeTest {

    private val serial = Item(
        id = 129874,
        videos = emptyList(),
        seasons = listOf(
            Season(number = 1, episodes = listOf(Episode(id = 1181332, number = 1), Episode(id = 1181333, number = 2))),
            Season(number = 2, episodes = listOf(Episode(id = 1190001, number = 1), Episode(id = 1190002, number = 2))),
        ),
    )
    private val film = Item(id = 2807, videos = listOf(Episode(id = 7501, number = 1)))

    @Test
    fun episodeIdInSeasonTwoPicksThatEpisodeAndSeason() {
        val picked = pickMedia(serial, 1190002)
        assertEquals(1190002, picked.media?.id)
        assertEquals(2, picked.season?.number)
        assertEquals(2, picked.media?.number)
    }

    @Test
    fun filmVideoIdPicksTheVideoWithoutSeason() {
        val picked = pickMedia(film, 7501)
        assertEquals(7501, picked.media?.id)
        assertNull(picked.season)
    }

    @Test
    fun unknownIdFallsBackToFirstVideo() {
        assertEquals(7501, pickMedia(film, 999).media?.id)
    }

    @Test
    fun unknownIdFallsBackToFirstEpisodeOfFirstSeason() {
        val picked = pickMedia(serial, 999)
        assertEquals(1181332, picked.media?.id)
        assertEquals(1, picked.season?.number)
    }

    private fun serialWith(vararg watched: Int) = Item(
        id = 129874,
        videos = emptyList(),
        seasons = listOf(
            Season(
                number = 1,
                episodes = watched.mapIndexed { i, w -> Episode(id = 100 + i, number = i + 1, watched = w) },
            ),
        ),
    )

    @Test
    fun noIdOnSerialPicksFirstUnwatchedEpisode() {
        val picked = pickMedia(serialWith(1, 0), 0)
        assertEquals(101, picked.media?.id)
        assertEquals(1, picked.season?.number)
    }

    @Test
    fun noIdOnUnwatchedSerialPicksFirstEpisode() {
        val picked = pickMedia(serialWith(0, 0), 0)
        assertEquals(100, picked.media?.id)
        assertEquals(1, picked.season?.number)
    }

    @Test
    fun noIdOnFilmPicksFirstVideo() {
        val picked = pickMedia(film, 0)
        assertEquals(7501, picked.media?.id)
        assertNull(picked.season)
    }

    @Test
    fun matchingEpisodeIdBeatsStartRule() {
        assertEquals(100, pickMedia(serialWith(1, 0), 100).media?.id)
    }

    @Test
    fun rememberedPositionWins() {
        assertEquals(42_000L, resumePositionMs(42_000L, 6730, 6981L))
    }

    @Test
    fun serverMarkInsideWindowResumes() {
        assertEquals(6_730_000L, resumePositionMs(null, 6730, 6981L))
    }

    @Test
    fun markUnderTenSecondsStartsAtZero() {
        assertNull(resumePositionMs(null, 5, 6981L))
    }

    @Test
    fun markInLastTwoMinutesStartsAtZero() {
        assertNull(resumePositionMs(null, 6900, 6981L))
    }

    @Test
    fun noWatchingStartsAtZero() {
        assertNull(resumePositionMs(null, null, 6981L))
    }
}
