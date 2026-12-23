package pub.tushflix.data

import com.noma4i.dblayer.ListEdit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pub.tushflix.model.Genre
import pub.tushflix.model.IdTitle
import pub.tushflix.model.Item
import pub.tushflix.ui.CatalogSource
import pub.tushflix.ui.ListNotifier
import pub.tushflix.ui.ProjectionApplier
import pub.tushflix.ui.deliverFilms
import pub.tushflix.ui.hiddenValueText

class HiddenContentTest {

    private fun countries(vararg ids: Int) = Item(countries = ids.map { IdTitle(id = it) })

    private fun genres(vararg ids: Int) = Item(genres = ids.map { Genre(id = it) })

    private fun type(type: String) = Item(type = type)

    private fun rated(kp: Double?, imdb: Double?) = Item(kinopoiskRating = kp, imdbRating = imdb)

    private fun made(year: Int?) = Item(year = year)

    /** Items that a choice hides, and near misses that it keeps. */
    private class Choice(val content: HiddenContent, val hidden: List<Item>, val kept: List<Item>)

    private val choices = listOf(
        Choice(
            HiddenContent(belowRating = 6),
            listOf(rated(5.9, null), rated(null, 5.9), rated(5.9, 0.0), rated(5.0, 5.9)),
            listOf(
                rated(6.0, null), rated(5.0, 6.1), rated(0.0, 0.0), rated(null, null), rated(-1.0, null), Item(),
            ),
        ),
        Choice(HiddenContent(beforeYear = 2000), listOf(made(1999)), listOf(made(2000), made(0), made(null))),
        Choice(HiddenContent(), emptyList(), listOf(rated(1.0, 1.0), made(1900))),
    )

    /** Items that a switch hides, and near misses that it keeps. */
    private class Rule(val switch: HiddenSwitch, val hidden: List<Item>, val kept: List<Item>)

    private val noCountry = listOf(Item(countries = null), Item(countries = emptyList()))
    private val noGenre = listOf(Item(genres = null), Item(genres = emptyList()))
    private val noType = listOf(Item(type = null))

    private fun country(switch: HiddenSwitch, vararg ids: Int) = Rule(
        switch,
        ids.map { countries(it, 1) },
        ids.map { countries(1, it) } + noCountry,
    )

    private fun genre(switch: HiddenSwitch, id: Int) =
        Rule(switch, listOf(genres(1, id)), listOf(genres(1)) + noGenre)

    private val rules = listOf(
        country(HiddenSwitch.INDIA, 38),
        country(HiddenSwitch.CHINA, 6, 17, 68),
        country(HiddenSwitch.KOREA, 34),
        country(HiddenSwitch.TURKEY, 30),
        country(HiddenSwitch.JAPAN, 7),
        country(HiddenSwitch.THAILAND, 36),
        country(HiddenSwitch.RUSSIA, 2),
        country(HiddenSwitch.USSR, 3),
        genre(HiddenSwitch.ANIME, 25),
        Rule(HiddenSwitch.CARTOONS, listOf(genres(23)), listOf(genres(23, 25), genres(25)) + noGenre),
        genre(HiddenSwitch.HORROR, 12),
        genre(HiddenSwitch.EROTIC, 21),
        Rule(
            HiddenSwitch.DOCUMENTARY,
            listOf(type("documovie"), type("docuserial"), genres(24)),
            listOf(type("movie")) + noType + noGenre,
        ),
        Rule(HiddenSwitch.TV_SHOWS, listOf(type("tvshow")), listOf(type("serial")) + noType),
        Rule(HiddenSwitch.CONCERTS, listOf(type("concert")), listOf(type("movie")) + noType),
        genre(HiddenSwitch.SHORTS, 26),
    )

    @Test
    fun eachRuleHidesItsItemAndKeepsANearMiss() {
        assertEquals(HiddenSwitch.entries, rules.map { it.switch })
        rules.forEach { rule ->
            val content = HiddenContent(setOf(rule.switch))
            rule.hidden.forEach { assertTrue("${rule.switch} hides $it", content.hides(it)) }
            rule.kept.forEach { assertFalse("${rule.switch} keeps $it", content.hides(it)) }
        }
        assertFalse(HiddenContent().hides(genres(25)))
        choices.forEach { choice ->
            choice.hidden.forEach { assertTrue("${choice.content} hides $it", choice.content.hides(it)) }
            choice.kept.forEach { assertFalse("${choice.content} keeps $it", choice.content.hides(it)) }
        }
    }

    @Test
    fun aSwitchHidesItsWholeSource() {
        val anime = CatalogSource(type = "", genre = "25")
        val cases = listOf(
            HiddenSwitch.ANIME to listOf(anime),
            HiddenSwitch.CONCERTS to listOf(CatalogSource(type = "concert")),
            HiddenSwitch.DOCUMENTARY to listOf(CatalogSource(type = "documovie"), CatalogSource(type = "docuserial")),
            HiddenSwitch.TV_SHOWS to listOf(CatalogSource(type = "tvshow")),
        )
        val all = cases.flatMap { it.second } +
            listOf(CatalogSource(type = "movie"), CatalogSource(type = "serial"), CatalogSource(type = "", genre = "23"))
        // Each switch alone: its own sources and no other one.
        HiddenSwitch.entries.forEach { switch ->
            val content = HiddenContent(setOf(switch), belowRating = 9, beforeYear = 2020)
            val expected = cases.firstOrNull { it.first == switch }?.second.orEmpty()
            assertEquals(switch.name, expected, all.filter(content::hidesSource))
        }
        assertEquals(
            emptyList<CatalogSource>(),
            all.filter(HiddenContent(belowRating = 9, beforeYear = 2020)::hidesSource),
        )
    }

    private var stored: Set<String>? = null
    private var hideAnime = false
    private val numbers = mutableMapOf<String, Int>()

    private fun store() = HiddenContentStore(
        { stored },
        { hideAnime },
        { stored = it },
        { numbers[it] ?: 0 },
        { key, value -> numbers[key] = value },
    )

    @Test
    fun storeDefaultsToNothingAndKeepsAChange() {
        assertEquals(HiddenContent(), store().shown.value)
        val first = store()
        first.set(HiddenSwitch.INDIA, true)
        first.set(HiddenSwitch.HORROR, true)
        first.setBelowRating(6)
        first.setBeforeYear(2000)
        assertEquals(setOf("india", "horror"), stored)
        assertEquals(mapOf("hidden_below_rating" to 6, "hidden_before_year" to 2000), numbers)
        assertEquals(HiddenContent(setOf(HiddenSwitch.INDIA, HiddenSwitch.HORROR), 6, 2000), store().shown.value)
        first.set(HiddenSwitch.INDIA, false)
        assertEquals(HiddenContent(setOf(HiddenSwitch.HORROR), 6, 2000), first.shown.value)
        assertEquals(setOf("horror"), stored)
        numbers["hidden_below_rating"] = 10
        numbers["hidden_before_year"] = 1999
        assertEquals(HiddenContent(setOf(HiddenSwitch.HORROR)), store().shown.value)
    }

    @Test
    fun settingsValueNamesTheActiveParts() {
        val cases = listOf(
            HiddenContent() to "none",
            HiddenContent(belowRating = 6) to "r6",
            HiddenContent(beforeYear = 2000) to "y2000",
            HiddenContent(setOf(HiddenSwitch.ANIME, HiddenSwitch.INDIA), 6, 2000) to "r6, y2000, india, anime",
        )
        cases.forEach { (content, expected) ->
            assertEquals(expected, hiddenValueText(content, { "r$it" }, { "y$it" }, { it.id }, "none"))
        }
    }

    @Test
    fun storeTakesTheHideAnimeSwitchOverOnce() {
        hideAnime = true
        assertEquals(setOf(HiddenSwitch.ANIME), store().shown.value.on)
        assertEquals(setOf("anime"), stored)
        store().set(HiddenSwitch.ANIME, false)
        assertEquals(HiddenContent(), store().shown.value)
    }

    /** A list of rows "id:genre" or "id:genre:rating:year" behind a real applier, as a screen holds it. */
    private class Screen {
        val decoded = mutableListOf<String>()
        private val rows = HiddenRows<String>({ it }) { row ->
            decoded += row
            val parts = row.split(':')
            Item(
                title = row,
                genres = listOf(Genre(id = parts[1].toInt())),
                kinopoiskRating = parts.getOrNull(2)?.toDouble(),
                year = parts.getOrNull(3)?.toInt(),
            )
        }
        private val applier = ProjectionApplier<String, Item>(
            object : ListNotifier {
                override fun inserted(index: Int) = Unit
                override fun changed(index: Int) = Unit
                override fun removed(index: Int, count: Int) = Unit
                override fun moved(from: Int, to: Int) = Unit
            },
            { error("use deliverFilms") },
            { it },
        )

        /** The films on screen, by the row each one was decoded from. */
        val shown: List<String?> get() = applier.items.map { it.title }

        fun deliver(
            hidden: HiddenContent,
            revision: Long?,
            base: Long?,
            edits: List<ListEdit<String>>,
            list: List<String>,
        ): FilmRows<String> = rows.next(hidden, revision, base, edits, list, false).also { applier.deliverFilms(it) }
    }

    private val off = HiddenContent()
    private val noAnime = HiddenContent(setOf(HiddenSwitch.ANIME))
    private val first = listOf("a:1", "b:25", "c:1")
    private val inserts = first.mapIndexed { index, row -> ListEdit.Insert(index, row) }

    @Test
    fun withNoSwitchTheDeliveryPassesUnchanged() {
        val screen = Screen()
        val films = screen.deliver(off, 1, null, inserts, first)
        assertEquals(1L, films.revision)
        assertEquals(null, films.base)
        assertEquals(inserts, films.edits)
        assertEquals(first, films.rows)
        assertEquals(3, films.stored)
        assertEquals(first, screen.shown)
        assertEquals(first, screen.decoded)
    }

    @Test
    fun switchOnThenOffThenAnEditGivesTheStoredList() {
        val screen = Screen()
        screen.deliver(off, 1, null, inserts, first)
        screen.deliver(noAnime, 1, null, inserts, first)
        assertEquals(listOf("a:1", "c:1"), screen.shown)
        // The switch goes off: the same stream delivery comes again, its edits must not run.
        val back = screen.deliver(off, 1, null, inserts, first)
        assertTrue(back.edits.isEmpty())
        assertEquals(first, screen.shown)
        val insert = listOf(ListEdit.Insert(0, "d:1"))
        val next = screen.deliver(off, 2, 1, insert, listOf("d:1") + first)
        assertEquals(insert, next.edits)
        assertEquals(listOf("d:1") + first, screen.shown)
    }

    @Test
    fun anUnchangedRowIsDecodedOnce() {
        val screen = Screen()
        screen.deliver(off, 1, null, inserts, first)
        assertEquals(first, screen.decoded)
        screen.decoded.clear()
        // A switch turned on later decodes nothing again.
        screen.deliver(noAnime, 1, null, inserts, first)
        screen.deliver(HiddenContent(setOf(HiddenSwitch.HORROR)), 1, null, inserts, first)
        assertTrue(screen.decoded.isEmpty())
        screen.deliver(noAnime, 2, 1, emptyList(), first + "d:25")
        assertEquals(listOf("d:25"), screen.decoded)
        assertEquals(listOf("a:1", "c:1"), screen.shown)

        // A row that is only in the edits is decoded and reaches the screen model.
        screen.deliver(off, 3, 2, emptyList(), first)
        screen.decoded.clear()
        screen.deliver(off, 4, 3, listOf(ListEdit.Insert(3, "z:1"), ListEdit.Remove(3, "z:1")), first)
        assertEquals(listOf("z:1"), screen.decoded)
        assertEquals(first, screen.shown)

        // A change of a choice reads no filtered row again.
        val rated = listOf("e:1:5.9:2020", "f:1:6.0:1999", "g:1:8.0:2000")
        screen.deliver(noAnime, 5, 4, emptyList(), rated)
        screen.decoded.clear()
        screen.deliver(HiddenContent(belowRating = 6), 5, 4, emptyList(), rated)
        assertEquals(listOf("f:1:6.0:1999", "g:1:8.0:2000"), screen.shown)
        screen.deliver(HiddenContent(beforeYear = 2000), 5, 4, emptyList(), rated)
        assertEquals(listOf("e:1:5.9:2020", "g:1:8.0:2000"), screen.shown)
        screen.deliver(HiddenContent(belowRating = 9, beforeYear = 2000), 5, 4, emptyList(), rated)
        assertTrue(screen.shown.isEmpty())
        assertTrue(screen.decoded.isEmpty())
    }

    @Test
    fun allRowsHiddenStillCountsTheStoredRows() {
        val screen = Screen()
        val films = screen.deliver(noAnime, 1, null, emptyList(), listOf("a:25", "b:25"))
        assertTrue(screen.shown.isEmpty())
        assertTrue(films.rows.isEmpty())
        assertEquals(2, films.stored)
    }

    @Test
    fun noRevisionYetStaysUndelivered() {
        val screen = Screen()
        assertEquals(null, screen.deliver(noAnime, null, null, emptyList(), emptyList()).revision)
        val films = screen.deliver(off, 1, null, inserts, first)
        assertEquals(inserts, films.edits)
    }
}
