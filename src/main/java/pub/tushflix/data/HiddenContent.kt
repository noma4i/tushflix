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
private const val LOW_RATING_BELOW = 5.0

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
    LOW_RATING("low_rating", R.string.hidden_low_rating, ::ratedLow),
}

/** Only the first country of an item decides. */
private fun fromCountry(vararg ids: Int): (Item) -> Boolean = { item ->
    val first = item.countries?.firstOrNull()?.id
    first != null && first in ids
}

private fun Item.hasGenre(id: Int): Boolean = genres.orEmpty().any { it.id == id }

/** The best of the known ratings is below the limit; null or <= 0 is unknown. */
private fun ratedLow(item: Item): Boolean {
    val best = listOfNotNull(item.kinopoiskRating, item.imdbRating).filter { it > 0 }.maxOrNull()
    return best != null && best < LOW_RATING_BELOW
}

/** The switches that are on. */
data class HiddenContent(val on: Set<HiddenSwitch> = emptySet()) {
    val any: Boolean get() = on.isNotEmpty()

    fun hides(item: Item): Boolean = on.any { it.hides(item) }

    companion object {
        /** Every switch whose rule fits [item], on or not: it stays valid while the switches change. */
        fun matches(item: Item): Set<HiddenSwitch> = HiddenSwitch.entries.filterTo(HashSet()) { it.hides(item) }
    }
}

/**
 * True when 1 switch hides everything of this [type], [genreId] or first [countryId] (L7.8): the rule
 * of 1 item on an item that has nothing else. The cartoon genre is no whole one: anime stays in it.
 */
fun HiddenContent.hidesWhole(type: String? = null, genreId: Int? = null, countryId: Int? = null): Boolean =
    hides(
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
 * The stored switches (L7.6): SharedPreferences "tushflix_view", key "hidden_content" = set of ids.
 * The first read without this key takes over the former "hide anime" switch. [set]: main thread only.
 */
class HiddenContentStore(
    read: () -> Set<String>?,
    readHideAnime: () -> Boolean,
    private val write: (Set<String>) -> Unit,
) {
    constructor(context: Context) : this(
        { context.viewPreferences().getStringSet(KEY, null)?.toSet() },
        { context.viewPreferences().getBoolean(HIDE_ANIME_KEY, false) },
        { context.viewPreferences().edit().putStringSet(KEY, it).apply() },
    )

    private val state: MutableStateFlow<HiddenContent>

    init {
        val ids = read() ?: (if (readHideAnime()) setOf(HiddenSwitch.ANIME.id) else emptySet()).also(write)
        state = MutableStateFlow(HiddenContent(HiddenSwitch.entries.filterTo(HashSet()) { it.id in ids }))
    }

    val shown: StateFlow<HiddenContent> = state.asStateFlow()

    fun set(switch: HiddenSwitch, on: Boolean) {
        val next = state.value.on.let { if (on) it + switch else it - switch }
        write(next.mapTo(HashSet()) { it.id })
        state.value = HiddenContent(next)
    }

    private companion object {
        const val FILE = "tushflix_view"
        const val KEY = "hidden_content"
        const val HIDE_ANIME_KEY = "new_episodes_hide_anime"

        fun Context.viewPreferences() = getSharedPreferences(FILE, Context.MODE_PRIVATE)
    }
}

/**
 * The value of each of [rows] by [key]. A value in [known] is taken over, [decide] runs only for the
 * other rows; keys that left [rows] are dropped.
 */
fun <R, V> rowValues(rows: List<R>, key: (R) -> Any, known: Map<Any, V>, decide: (R) -> V): Map<Any, V> =
    rows.associate { row -> key(row).let { it to (known[it] ?: decide(row)) } }

/**
 * One delivery of a list of films: what a projection applier takes ([revision], [base], [edits],
 * [rows] without the hidden ones) and [stored], the count of all stored rows.
 */
class FilmRows<R : Any>(
    val revision: Long?,
    val base: Long?,
    val edits: List<ListEdit<R>>,
    val rows: List<R>,
    val stored: Int,
    val broken: Boolean,
)

/**
 * Drops the hidden rows of the deliveries of 1 list, in their order (L7.3). With no switch on a
 * delivery passes unchanged. A filtered delivery has a revision of its own, below 0, and no edits:
 * the edits of the stream index all rows. For the same reason the first delivery that passes again
 * has none. [matches] reads a row once while its [key] is unchanged.
 */
class HiddenRows<R : Any>(
    private val key: (R) -> Any,
    private val matches: (R) -> Set<HiddenSwitch>,
) {
    private var known = emptyMap<Any, Set<HiddenSwitch>>()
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
        if (!hidden.any) {
            val passed = if (filtered) emptyList() else edits
            if (revision != null) filtered = false
            return FilmRows(revision, base, passed, rows, rows.size, broken)
        }
        known = rowValues(rows, key, known, matches)
        val kept = rows.filterNot { row -> known.getValue(key(row)).any { it in hidden.on } }
        if (revision != null) filtered = true
        val own = revision?.let { --ownRevision }
        return FilmRows(own, null, emptyList(), kept, rows.size, broken)
    }
}
