package pub.tushflix.ui

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pub.tushflix.model.ChannelLogos
import pub.tushflix.model.Episode
import pub.tushflix.model.Item
import pub.tushflix.model.Posters
import pub.tushflix.model.TVChannel
import pub.tushflix.model.WatchMark
import pub.tushflix.ui.components.PillStyle

class ScreenTilesTest {

    @Test
    fun seasonChipsMarkOnlyTheSelectedOne() {
        val chips = seasonChips(listOf("S1", "S2", "S3"), selected = 1)
        assertEquals(listOf(false, true, false), chips.map { it.selected })
        assertEquals(listOf<Any>(0, 1, 2), chips.map { it.key })
        assertTrue(chips.all { it.style == PillStyle.SECONDARY })
    }

    @Test
    fun episodeTileShowsProgressOfAnUnwatchedEpisode() {
        val tile = episodeTile(Episode(id = 5, title = "T", thumbnail = "u", duration = 1000L, watching = WatchMark(status = 0, time = 250)), "E1")
        assertEquals(25, tile.progress)
        assertFalse(tile.watched)
        assertEquals("E1", tile.kicker)
        assertEquals("u", tile.imageUrl)
        assertEquals(5, tile.key)
    }

    @Test
    fun episodeTileOfAWatchedEpisodeIsWatched() {
        val tile = episodeTile(Episode(id = 5, duration = 1000L, watched = 1, watching = WatchMark(status = 1, time = 250)), "E1")
        assertTrue(tile.watched)
    }

    @Test
    fun episodeTileWithoutDurationHasNoProgress() {
        assertNull(episodeTile(Episode(id = 1, watching = WatchMark(status = 0, time = 250)), "E1").progress)
    }

    @Test
    fun channelTileWithLogoHasNoTitle() {
        val tile = channelTile(TVChannel(id = 3, name = "News", logos = ChannelLogos(small = "s", medium = "m")))
        assertEquals("m", tile.imageUrl)
        assertEquals("", tile.title)
        assertTrue(tile.logoMode)
    }

    @Test
    fun channelTileWithoutLogoShowsTheNameThenTheTitle() {
        assertEquals("News", channelTile(TVChannel(id = 3, name = "News", title = "T")).title)
        assertEquals("T", channelTile(TVChannel(id = 3, name = " ", title = "T")).title)
        assertNull(channelTile(TVChannel(id = 3, name = "News")).imageUrl)
    }

    @Test
    fun channelTileTakesTheSmallLogoWhenTheMediumOneIsBlank() {
        assertEquals("s", channelTile(TVChannel(id = 3, logos = ChannelLogos(small = "s", medium = ""))).imageUrl)
    }

    @Test
    fun bookmarkCardTakesMediumPosterThenSmallAndTheYear() {
        val medium = bookmarkCard(Item(id = 9, title = "A", year = 1999, posters = Posters(small = "s", medium = "m")))
        assertEquals("m", medium.posterUrl)
        assertEquals("1999", medium.meta)
        assertEquals("s", bookmarkCard(Item(id = 9, posters = Posters(small = "s", medium = ""))).posterUrl)
    }

    @Test
    fun bookmarkCardWithoutYearHasNoMeta() {
        assertNull(bookmarkCard(Item(id = 9, title = "A", year = 0)).meta)
    }

    @Test
    fun leftKeyInTheFirstColumnIsAnEdge() {
        assertTrue(isLeftEdgeKey(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.ACTION_DOWN, position = 3, columns = 3))
        assertFalse(isLeftEdgeKey(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.ACTION_DOWN, position = 4, columns = 3))
        assertFalse(isLeftEdgeKey(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.ACTION_UP, position = 3, columns = 3))
        assertFalse(isLeftEdgeKey(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.ACTION_DOWN, position = 3, columns = 3))
        assertFalse(isLeftEdgeKey(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.ACTION_DOWN, position = -1, columns = 3))
    }

    @Test
    fun folderRowShowsTheCountAsValueAndTheOwnerAsSelected() {
        val row = folderRow(id = 7, title = "Films", countText = "3", selected = true)
        assertEquals("Films", row.title)
        assertEquals("3", row.value)
        assertTrue(row.selected)
        assertEquals(7, row.key)
    }
}
