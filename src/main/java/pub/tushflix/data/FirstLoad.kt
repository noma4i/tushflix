package pub.tushflix.data

/**
 * True when the first load of a stored list is answered, so a screen may tell that it is empty
 * (spec 07 W0.5c): the sync ended, the stream was [read], and the rows the sync left [stored] have
 * [arrived] decoded. A [broken] stream brings no rows, so nothing is waited for.
 */
fun firstLoadSynced(syncEnded: Boolean, read: Boolean, broken: Boolean, stored: Boolean, arrived: Int): Boolean =
    syncEnded && read && (broken || !stored || arrived > 0)
