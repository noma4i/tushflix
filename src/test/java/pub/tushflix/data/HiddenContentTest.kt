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

class HiddenContentTest {

    private fun countries(vararg ids: Int) = Item(countries = ids.map { IdTitle(id = it) })

    private fun genres(vararg ids: Int) = Item(genres = ids.map { Genre(id = it) })

    private fun type(type: String) = Item(type = type)

    private fun rated(kp: Double?, imdb: Double?) = Item(kinopoiskRating = kp, imdbRating = imdb)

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
        Rule(
            HiddenSwitch.LOW_RATING,
            listOf(rated(4.9, null), rated(null, 4.9), rated(4.9, 0.0), rated(3.0, 4.9)),
            listOf(rated(0.0, 6.1), rated(4.0, 5.0), rated(0.0, 0.0), rated(null, null), rated(-1.0, null)),
        ),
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
            val content = HiddenContent(setOf(switch))
            val expected = cases.firstOrNull { it.first == switch }?.second.orEmpty()
            assertEquals(switch.name, expected, all.filter(content::hidesSource))
        }
        assertEquals(emptyList<CatalogSource>(), all.filter(HiddenContent()::hidesSource))
    }

    private var stored: Set<String>? = null
    private var hideAnime = false

    private fun store() = HiddenContentStore({ stored }, { hideAnime }, { stored = it })

    @Test
    fun storeDefaultsToNothingAndKeepsAChange() {
        assertEquals(HiddenContent(), store().shown.value)
        val first = store()
        first.set(HiddenSwitch.INDIA, true)
        first.set(HiddenSwitch.LOW_RATING, true)
        assertEquals(setOf("india", "low_rating"), stored)
        assertEquals(setOf(HiddenSwitch.INDIA, HiddenSwitch.LOW_RATING), store().shown.value.on)
        first.set(HiddenSwitch.INDIA, false)
        assertEquals(setOf(HiddenSwitch.LOW_RATING), first.shown.value.on)
        assertEquals(setOf("low_rating"), stored)
    }

    @Test
    fun storeTakesTheHideAnimeSwitchOverOnce() {
        hideAnime = true
        assertEquals(setOf(HiddenSwitch.ANIME), store().shown.value.on)
        assertEquals(setOf("anime"), stored)
        store().set(HiddenSwitch.ANIME, false)
        assertEquals(HiddenContent(), store().shown.value)
    }

    /** A list of rows "id:genre" behind a real applier, as a screen holds it. */
    private class Screen {
        val decoded = mutableListOf<String>()
        private val rows = HiddenRows<String>({ it }) { row ->
            decoded += row
            HiddenContent.matches(Item(genres = listOf(Genre(id = row.substringAfter(':').toInt()))))
        }
        val applier = ProjectionApplier<String, String>(
            object : ListNotifier {
                override fun inserted(index: Int) = Unit
                override fun changed(index: Int) = Unit
                override fun removed(index: Int, count: Int) = Unit
                override fun moved(from: Int, to: Int) = Unit
            },
            { it },
            { it },
        )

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
        assertEquals(first, screen.applier.items)
        assertTrue(screen.decoded.isEmpty())
    }

    @Test
    fun switchOnThenOffThenAnEditGivesTheStoredList() {
        val screen = Screen()
        screen.deliver(off, 1, null, inserts, first)
        screen.deliver(noAnime, 1, null, inserts, first)
        assertEquals(listOf("a:1", "c:1"), screen.applier.items)
        // The switch goes off: the same stream delivery comes again, its edits must not run.
        val back = screen.deliver(off, 1, null, inserts, first)
        assertTrue(back.edits.isEmpty())
        assertEquals(first, screen.applier.items)
        val insert = listOf(ListEdit.Insert(0, "d:1"))
        val next = screen.deliver(off, 2, 1, insert, listOf("d:1") + first)
        assertEquals(insert, next.edits)
        assertEquals(listOf("d:1") + first, screen.applier.items)
    }

    @Test
    fun anUnchangedRowIsDecodedOnce() {
        val screen = Screen()
        screen.deliver(noAnime, 1, null, inserts, first)
        assertEquals(first, screen.decoded)
        screen.decoded.clear()
        screen.deliver(HiddenContent(setOf(HiddenSwitch.HORROR)), 1, null, inserts, first)
        screen.deliver(noAnime, 2, 1, emptyList(), first + "d:25")
        assertEquals(listOf("d:25"), screen.decoded)
        assertEquals(listOf("a:1", "c:1"), screen.applier.items)
    }

    @Test
    fun allRowsHiddenStillCountsTheStoredRows() {
        val screen = Screen()
        val films = screen.deliver(noAnime, 1, null, emptyList(), listOf("a:25", "b:25"))
        assertTrue(screen.applier.items.isEmpty())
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
