package pub.tushflix.ui

import pub.tushflix.model.Item
import pub.tushflix.ui.components.CardWidth
import pub.tushflix.ui.components.ComponentPresenter
import pub.tushflix.ui.components.ImageSizes
import pub.tushflix.ui.components.PosterCard
import pub.tushflix.ui.components.PosterCardModel

/** The poster of a card; null when all sizes are blank. */
internal fun posterUrlOf(item: Item): String? = ImageSizes.cardPoster(item.posters)

/** The card model of a home row item. */
internal fun Item.toPosterCardModel(): PosterCardModel =
    PosterCardModel(key = id ?: 0, posterUrl = posterUrlOf(this), title = title.orEmpty())

/**
 * Poster-only card presenter for the main screen rows. A placeholder card (not an [Item]) shows
 * the empty card and takes no focus.
 */
fun PosterCardPresenter(): ComponentPresenter<PosterCardModel> =
    ComponentPresenter(PosterCard(CardWidth.FIXED)) { (it as? Item)?.toPosterCardModel() }
