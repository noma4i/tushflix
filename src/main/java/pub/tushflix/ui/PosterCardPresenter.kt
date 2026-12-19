package pub.tushflix.ui

import pub.tushflix.model.Item
import pub.tushflix.ui.components.CardWidth
import pub.tushflix.ui.components.ComponentPresenter
import pub.tushflix.ui.components.PosterCard
import pub.tushflix.ui.components.PosterCardModel

/** The poster of a card: medium, else small; null when both are blank. */
internal fun posterUrlOf(item: Item): String? =
    item.posters?.medium?.takeIf { it.isNotBlank() } ?: item.posters?.small?.takeIf { it.isNotBlank() }

/** The card model of a home row item. */
internal fun Item.toPosterCardModel(): PosterCardModel =
    PosterCardModel(key = id ?: 0, posterUrl = posterUrlOf(this), title = title.orEmpty())

/**
 * Poster-only card presenter for the main screen rows. A placeholder card (not an [Item]) shows
 * the empty card and takes no focus.
 */
fun PosterCardPresenter(): ComponentPresenter<PosterCardModel> =
    ComponentPresenter(PosterCard(CardWidth.FIXED)) { (it as? Item)?.toPosterCardModel() }
