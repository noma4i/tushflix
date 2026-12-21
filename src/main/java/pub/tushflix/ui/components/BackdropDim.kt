package pub.tushflix.ui.components

/** Dim of the item backdrop when the first section is at the top (spec 07 R3.1a). */
const val MAX_BACKDROP_DIM = 0.88f

/**
 * Alpha of the dim layer for the scroll position [scroll]: 0 on page 1, [MAX_BACKDROP_DIM] from
 * [distance] on, linear between. [distance] is the scroll offset of the first section, 0 with no
 * sections.
 */
fun backdropDim(scroll: Int, distance: Int): Float =
    if (distance <= 0) 0f else MAX_BACKDROP_DIM * scroll.coerceIn(0, distance) / distance
