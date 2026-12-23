package pub.tushflix.data

import android.content.Context
import androidx.annotation.StringRes
import com.noma4i.dblayer.ListEdit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import pub.tushflix.R
import pub.tushflix.model.Genre
import pub.tushflix.model.IdTitle
import pub.tushflix.model.Item
import pub.tushflix.ui.CatalogSource

/** The API genre of anime. */
const val ANIME_GENRE_ID = 25

private const val CARTOON_GENRE_ID = 23
private const val DOCUMENTARY_GENRE_ID = 24

/** The choices of the rating limit in stars and of the oldest year, 0 = off (spec 08-local-first L7.1a). */
val RATING_CHOICES: List<Int> = listOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9)
val YEAR_CHOICES: List<Int> = listOf(0, 2020, 2015, 2010, 2000, 1990, 1980)

/**
 * The switches of the hidden content (spec 08-local-first L7.1, L7.2) in the order of the dialog.
 * [id] is stored; [hides] is the rule of 1 item. A missing field never hides.
 */
enum class HiddenSwitch(val id: String, @StringRes val label: Int, val hides: (Item) -> Boolean) {
    INDIA("india", R.string.hidden_india, fromCountry(38)),
    CHINA("china", R.string.hidden_china, fromCountry(6, 17, 68)),
    KOREA("korea", R.string.hidden_korea, fromCountry(34)),
    TURKEY("turkey", R.string.hidden_turkey, fromCountry(30)),
    JAPAN("japan", R.string.hidden_japan, fromCountry(7)),
    THAILAND("thailand", R.string.hidden_thailand, fromCountry(36)),
    RUSSIA("russia", R.string.hidden_russia, fromCountry(2)),
    USSR("ussr", R.string.hidden_ussr, fromCountry(3)),
    ANIME("anime", R.string.hidden_anime, { it.hasGenre(ANIME_GENRE_ID) }),
    CARTOONS("cartoons", R.string.hidden_cartoons, { it.hasGenre(CARTOON_GENRE_ID) && !it.hasGenre(ANIME_GENRE_ID) }),
    HORROR("horror", R.string.hidden_horror, { it.hasGenre(12) }),
    EROTIC("erotic", R.string.hidden_erotic, { it.hasGenre(21) }),
    DOCUMENTARY(
        "documentary",
        R.string.hidden_documentary,
        { it.type == "documovie" || it.type == "docuserial" || it.hasGenre(DOCUMENTARY_GENRE_ID) },
    ),
    TV_SHOWS("tvshow", R.string.hidden_tvshows, { it.type == "tvshow" }),
    CONCERTS("concert", R.string.hidden_concerts, { it.type == "concert" }),
    SHORTS("short", R.string.hidden_shorts, { it.hasGenre(26) }),
}

/** Only the first country of an item decides. */
private fun fromCountry(vararg ids: Int): (Item) -> Boolean = { item ->
    val first = item.countries?.firstOrNull()?.id
    first != null && first in ids
}

private fun Item.hasGenre(id: Int): Boolean = genres.orEmpty().any { it.id == id }

/** The best of the known ratings; null or <= 0 is unknown. */
private fun Item.bestRating(): Double? = listOfNotNull(kinopoiskRating, imdbRating).filter { it > 0 }.maxOrNull()

/** The year of an item; null or 0 is unknown. */
private fun Item.knownYear(): Int? = year?.takeIf { it > 0 }

/**
 * What the rules read of 1 item: every switch whose rule fits it, on or not, its best known rating and
 * its year. It stays valid while the switches and the choices change.
 */
data class HiddenFacts(val switches: Set<HiddenSwitch>, val rating: Double?, val year: Int?)

/** The switches that are on, the rating limit in stars and the oldest year that is shown; 0 = off. */
data class HiddenContent(
    val on: Set<HiddenSwitch> = emptySet(),
    val belowRating: Int = 0,
    val beforeYear: Int = 0,
) {
    val any: Boolean get() = on.isNotEmpty() || belowRating > 0 || beforeYear > 0

    fun hides(item: Item): Boolean = hidesBySwitch(item) || hidesByChoice(item.bestRating(), item.knownYear())

    fun hides(facts: HiddenFacts): Boolean =
        facts.switches.any { it in on } || hidesByChoice(facts.rating, facts.year)

    internal fun hidesBySwitch(item: Item): Boolean = on.any { it.hides(item) }

    /** A known rating or year is above 0, so a limit of 0 hides nothing. */
    private fun hidesByChoice(rating: Double?, year: Int?): Boolean =
        (rating != null && rating < belowRating) || (year != null && year < beforeYear)

    companion object {
        fun facts(item: Item): HiddenFacts = HiddenFacts(
            HiddenSwitch.entries.filterTo(HashSet()) { it.hides(item) },
            item.bestRating(),
            item.knownYear(),
        )
    }
}

/**
 * True when 1 switch hides everything of this [type], [genreId] or first [countryId] (L7.8): the rule
 * of 1 item on an item that has nothing else. The cartoon genre is no whole one: anime stays in it.
 * The rating and year choices hide no whole source.
 */
fun HiddenContent.hidesWhole(type: String? = null, genreId: Int? = null, countryId: Int? = null): Boolean =
    hidesBySwitch(
        Item(
            type = type,
            genres = genreId?.takeIf { it != CARTOON_GENRE_ID }?.let { listOf(Genre(id = it)) },
            countries = countryId?.let { listOf(IdTitle(id = it)) },
        ),
    )

/** True when a switch hides the whole [source] (L7.8). */
fun HiddenContent.hidesSource(source: CatalogSource): Boolean =
    hidesWhole(type = source.type, genreId = source.genre?.toIntOrNull())

/**
 * The stored switches and choices (L7.6): SharedPreferences "tushflix_view", key "hidden_content" = set
 * of ids, keys "hidden_below_rating" and "hidden_before_year" = int; a value outside the choices is off.
 * The first read without the set takes over the former "hide anime" switch. Setters: main thread only.
 */
class HiddenContentStore(
    read: () -> Set<String>?,
    readHideAnime: () -> Boolean,
    private val write: (Set<String>) -> Unit,
    readNumber: (String) -> Int,
    private val writeNumber: (String, Int) -> Unit,
) {
    constructor(context: Context) : this(
        { context.viewPreferences().getStringSet(KEY, null)?.toSet() },
        { context.viewPreferences().getBoolean(HIDE_ANIME_KEY, false) },
        { context.viewPreferences().edit().putStringSet(KEY, it).apply() },
        { context.viewPreferences().getInt(it, 0) },
        { key, value -> context.viewPreferences().edit().putInt(key, value).apply() },
    )

    private val state: MutableStateFlow<HiddenContent>

    init {
        val ids = read() ?: (if (readHideAnime()) setOf(HiddenSwitch.ANIME.id) else emptySet()).also(write)
        state = MutableStateFlow(
            HiddenContent(
                HiddenSwitch.entries.filterTo(HashSet()) { it.id in ids },
                readNumber(BELOW_RATING_KEY).takeIf { it in RATING_CHOICES } ?: 0,
                readNumber(BEFORE_YEAR_KEY).takeIf { it in YEAR_CHOICES } ?: 0,
            ),
        )
    }

    val shown: StateFlow<HiddenContent> = state.asStateFlow()

    fun set(switch: HiddenSwitch, on: Boolean) {
        val next = state.value.on.let { if (on) it + switch else it - switch }
        write(next.mapTo(HashSet()) { it.id })
        state.value = state.value.copy(on = next)
    }

    fun setBelowRating(stars: Int) {
        writeNumber(BELOW_RATING_KEY, stars)
        state.value = state.value.copy(belowRating = stars)
    }

    fun setBeforeYear(year: Int) {
        writeNumber(BEFORE_YEAR_KEY, year)
        state.value = state.value.copy(beforeYear = year)
    }

    private companion object {
        const val FILE = "tushflix_view"
        const val KEY = "hidden_content"
        const val BELOW_RATING_KEY = "hidden_below_rating"
        const val BEFORE_YEAR_KEY = "hidden_before_year"
        const val HIDE_ANIME_KEY = "new_episodes_hide_anime"

        fun Context.viewPreferences() = getSharedPreferences(FILE, Context.MODE_PRIVATE)
    }
}

/**
 * The value of each of [rows] by [key]. A value in [known] is taken over, [decide] runs only for the
 * other rows; keys that left [rows] are dropped.
 */
fun <R, V> rowValues(rows: List<R>, key: (R) -> Any, known: Map<Any, V>, decide: (R) -> V): Map<Any, V> {
    val values = LinkedHashMap<Any, V>()
    rows.forEach { row -> key(row).let { values.getOrPut(it) { known[it] ?: decide(row) } } }
    return values
}

/**
 * One delivery of a list of films: what a projection applier takes ([revision], [base], [edits],
 * [rows] without the hidden ones), [stored], the count of all stored rows, and [film], the decoded
 * film of a row of [rows] or of [edits].
 */
class FilmRows<R : Any>(
    val revision: Long?,
    val base: Long?,
    val edits: List<ListEdit<R>>,
    val rows: List<R>,
    val stored: Int,
    val broken: Boolean,
    val film: (R) -> Item,
)

/** A decoded row; its facts are read only while something is hidden. */
private class DecodedFilm(val item: Item) {
    val facts by lazy { HiddenContent.facts(item) }
}

/**
 * Decodes the rows of the deliveries of 1 list and drops the hidden ones, in their order (L7.3).
 * With nothing hidden a delivery passes unchanged. A filtered delivery has a revision of its own,
 * below 0, and no edits: the edits of the stream index all rows. For the same reason the first
 * delivery that passes again has none. [decode] reads a row once while its [key] is unchanged.
 */
class HiddenRows<R : Any>(
    private val key: (R) -> Any,
    private val decode: (R) -> Item,
) {
    private var known = emptyMap<Any, DecodedFilm>()
    private var filtered = false
    private var ownRevision = 0L

    fun next(
        hidden: HiddenContent,
        revision: Long?,
        base: Long?,
        edits: List<ListEdit<R>>,
        rows: List<R>,
        broken: Boolean,
    ): FilmRows<R> {
        val edited = edits.mapNotNull {
            when (it) {
                is ListEdit.Insert -> it.row
                is ListEdit.Rewrite -> it.row
                else -> null
            }
        }
        val values = rowValues(rows + edited, key, known) { DecodedFilm(decode(it)) }
        known = values
        val film = { row: R -> values.getValue(key(row)).item }
        if (!hidden.any) {
            val passed = if (filtered) emptyList() else edits
            if (revision != null) filtered = false
            return FilmRows(revision, base, passed, rows, rows.size, broken, film)
        }
        val kept = rows.filterNot { row -> hidden.hides(values.getValue(key(row)).facts) }
        if (revision != null) filtered = true
        val own = revision?.let { --ownRevision }
        return FilmRows(own, null, emptyList(), kept, rows.size, broken, film)
    }
}
