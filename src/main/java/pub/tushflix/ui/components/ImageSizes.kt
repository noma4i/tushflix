package pub.tushflix.ui.components

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import pub.tushflix.model.Posters

/** Picks the image size that fits each place; the only reader of the poster sizes in the ui package. */
object ImageSizes {

    /** Card in a row or grid (165x250 on the CDN): small, else medium, else big; null when all are blank. */
    fun cardPoster(posters: Posters?): String? = first(posters?.small, posters?.medium, posters?.big)

    /** Poster on the item screen (500x750): big, else medium; null when both are blank. */
    fun detailPoster(posters: Posters?): String? = first(posters?.big, posters?.medium)

    /** Backdrop (2560x1440): wide, else big; null when both are blank. */
    fun backdrop(posters: Posters?): String? = first(posters?.wide, posters?.big)

    /** Collection tile (480 px wide): medium, else big, else small; null when all are blank. */
    fun collectionTile(posters: Posters?): String? = first(posters?.medium, posters?.big, posters?.small)

    private fun first(vararg urls: String?): String? = urls.firstOrNull { !it.isNullOrBlank() }
}

/**
 * Runs [load] for a value only after it stays the latest for [delayMs]. A newer [focus] cancels the
 * pending load and calls [onCancel] so a running request for the old value can stop.
 */
class FocusDelay<T>(
    private val scope: CoroutineScope,
    private val delayMs: Long,
    private val onCancel: () -> Unit,
    private val load: (T) -> Unit,
) {
    private var job: Job? = null

    fun focus(value: T) {
        cancel()
        job = scope.launch {
            delay(delayMs)
            load(value)
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
        onCancel()
    }
}
