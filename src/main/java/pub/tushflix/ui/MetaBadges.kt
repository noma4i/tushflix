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
    UHD(R.string.badge_quality_description, qualityTile(R.string.badge_4k)),
    HD(R.string.badge_quality_description, qualityTile(R.string.badge_hd)),
    SD(R.string.badge_quality_description, qualityTile(R.string.badge_sd)),
}

private fun qualityTile(@StringRes label: Int) =
    BadgeTile(label, R.color.tushflix_brand_cream, R.color.tushflix_background)

data class MetaBadge(val mark: BadgeMark, val value: String)

private const val UHD_LINES = 2160
private const val HD_LINES = 720

/** Badges of the item screen in screen order: year, Kinopoisk, IMDb, quality; null = no value. */
fun metaBadges(item: Item): List<MetaBadge?> = listOf(
    item.year?.takeIf { it > 0 }?.let { MetaBadge(BadgeMark.YEAR, it.toString()) },
    ratingBadge(BadgeMark.KINOPOISK, item.kinopoiskRating),
    ratingBadge(BadgeMark.IMDB, item.imdbRating),
    qualityBadge(item.quality),
)

private fun ratingBadge(mark: BadgeMark, rating: Double?): MetaBadge? =
    rating?.takeIf { it > 0.0 }?.let { MetaBadge(mark, oneDecimal(it)) }

internal fun qualityBadge(quality: String?): MetaBadge? {
    val lines = quality?.toIntOrNull()?.takeIf { it > 0 } ?: return null
    val mark = when {
        lines >= UHD_LINES -> BadgeMark.UHD
        lines >= HD_LINES -> BadgeMark.HD
        else -> BadgeMark.SD
    }
    return MetaBadge(mark, "${lines}p")
}
