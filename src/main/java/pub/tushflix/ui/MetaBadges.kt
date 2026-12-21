package pub.tushflix.ui

import androidx.annotation.ColorRes
import androidx.annotation.StringRes
import pub.tushflix.R
import pub.tushflix.model.Item

/** Text of the small colored tile in front of a badge value. */
data class BadgeTile(
    @StringRes val label: Int,
    @ColorRes val background: Int,
    @ColorRes val text: Int,
)

/** Mark of one corner badge (spec 07 R3.2a). A mark without a [tile] shows the calendar icon. */
enum class BadgeMark(@StringRes val description: Int, val tile: BadgeTile?) {
    YEAR(R.string.badge_year_description, null),
    KINOPOISK(
        R.string.badge_kp_description,
        BadgeTile(R.string.badge_kp, R.color.meta_badge_kp, R.color.meta_badge_kp_text),
    ),
    IMDB(
        R.string.badge_imdb_description,
        BadgeTile(R.string.badge_imdb, R.color.meta_badge_imdb, R.color.meta_badge_imdb_text),
    ),
}

data class MetaBadge(val mark: BadgeMark, val value: String)

/** Badges of the item screen in screen order: year, Kinopoisk, IMDb; null = no value. */
fun metaBadges(item: Item): List<MetaBadge?> = listOf(
    item.year?.takeIf { it > 0 }?.let { MetaBadge(BadgeMark.YEAR, it.toString()) },
    ratingBadge(BadgeMark.KINOPOISK, item.kinopoiskRating),
    ratingBadge(BadgeMark.IMDB, item.imdbRating),
)

private fun ratingBadge(mark: BadgeMark, rating: Double?): MetaBadge? =
    rating?.takeIf { it > 0.0 }?.let { MetaBadge(mark, oneDecimal(it)) }
