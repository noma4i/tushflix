package pub.tushflix.ui.components

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import coil.size.Size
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

    /** Decode size of a backdrop on this device (spec 10 M4.4). Main thread only. */
    fun backdropSize(context: Context): Size = if (isWeakDevice(context)) Size(1280, 720) else Size(1920, 1080)

    /** Collection tile (480 px wide): medium, else big, else small; null when all are blank. */
    fun collectionTile(posters: Posters?): String? = first(posters?.medium, posters?.big, posters?.small)

    private fun first(vararg urls: String?): String? = urls.firstOrNull { !it.isNullOrBlank() }
}

/** Android 9 or older, a low-RAM device or less than 1536 MB of memory (spec 10 M4.4). */
fun weakDevice(sdk: Int, lowRam: Boolean, totalMb: Long): Boolean = sdk <= 28 || lowRam || totalMb < 1536

private var thisDeviceIsWeak: Boolean? = null

/** [weakDevice] of the device the app runs on, read once per process. Main thread only. */
internal fun isWeakDevice(context: Context): Boolean =
    thisDeviceIsWeak ?: readWeakDevice(context).also { thisDeviceIsWeak = it }

private fun readWeakDevice(context: Context): Boolean {
    val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
    return weakDevice(Build.VERSION.SDK_INT, manager.isLowRamDevice, memory.totalMem / (1024 * 1024))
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
