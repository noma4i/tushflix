package pub.tushflix.ui

import androidx.annotation.StringRes
import pub.tushflix.R
import pub.tushflix.model.Item

/**
 * The sections of a search, spec 07 W4.6a, in their fixed order: the `field` asked from the server, the
 * prefix of the stored list key and the header over the films (none for titles).
 */
enum class SearchField(val field: String, val prefix: String, @StringRes val header: Int?) {
    TITLE("title", "search:", null),
    DIRECTOR("director", "search-director:", R.string.info_director_label),
    CAST("cast", "search-cast:", R.string.search_cast_header),
}

/**
 * One section of a search: its stored [rows]; [synced] once its sync ended and the rows it stored were
 * read; [failed] when that sync failed; [allHidden] when it has stored rows and the switches hide each.
 */
data class SearchSection(
    val rows: List<Item> = emptyList(),
    val synced: Boolean = false,
    val failed: Boolean = false,
    val allHidden: Boolean = false,
) {
    val answered: Boolean get() = rows.isNotEmpty() || synced
}

/** One shown row of the search; [key] stays with the row while sections fill. */
sealed interface SearchRow {
    val key: String

    data class Header(val section: SearchField) : SearchRow {
        override val key = section.name
    }

    data class Film(val section: SearchField, val item: Item) : SearchRow {
        override val key = "${section.name}:${item.id}"
    }
}

/**
 * The rows for [sections], given in the order of [SearchField]. A section shows only when every section
 * before it is answered, so new ones appear below; one without films has no header; a film stands only
 * in its first section.
 */
fun searchRows(sections: List<SearchSection>): List<SearchRow> {
    val seen = HashSet<Int?>()
    return buildList {
        for ((field, section) in SearchField.entries.zip(sections)) {
            if (!section.answered) break
            val films = section.rows.filter { seen.add(it.id) }
            if (films.isEmpty()) continue
            if (field.header != null) add(SearchRow.Header(field))
            films.forEach { add(SearchRow.Film(field, it)) }
        }
    }
}

enum class SearchMessage { NONE, EMPTY, ALL_HIDDEN, SERVER_ERROR }

/** The message over the results: only when every sync ended and no section shows a film. */
fun searchMessage(sections: List<SearchSection>): SearchMessage = when {
    sections.any { !it.synced || it.rows.isNotEmpty() } -> SearchMessage.NONE
    // Films were found: never a server error, also when another section failed (L7.7).
    sections.any { it.allHidden } -> SearchMessage.ALL_HIDDEN
    sections.any { it.failed } -> SearchMessage.SERVER_ERROR
    else -> SearchMessage.EMPTY
}
