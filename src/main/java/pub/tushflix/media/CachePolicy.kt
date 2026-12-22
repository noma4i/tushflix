package pub.tushflix.media

import android.content.Context

/**
 * Disk cache limits (spec 10 M3). Every limit is derived from free space with a reserve
 * the cache never takes: R = max(500 MB, 10 % of total storage), usable U = max(0, free - R).
 */
internal const val MB = 1024L * 1024L
internal const val GB = 1024L * MB

/** Step of a manual slider. */
internal const val STEP_MB = 50L

private const val RESERVE_MIN = 500 * MB
private const val RESERVE_PERCENT = 10L
private const val VIDEO_MIN = 50 * MB
private const val VIDEO_MAX = 1 * GB
private const val IMAGES_MIN = 30 * MB
private const val IMAGES_MAX = 200 * MB
private const val NO_DISK_VIDEO_BELOW = 80 * MB
private const val MIN_BUDGET_CAP = 64 * MB

/** Byte limits of the two cache kinds. */
data class CacheLimits(val videoBytes: Long, val imagesBytes: Long) {
    /** Shared MediaLayer ceiling: video + images (M3.5). */
    val budgetBytes: Long get() = videoBytes + imagesBytes
}

enum class CacheMode { AUTO, MANUAL }

/** Free space F for the policy: what the device reports plus the cache we hold ourselves, so a filling cache does not lower its own limit. */
fun policyFreeBytes(availableBytes: Long, ownCacheBytes: Long): Long = availableBytes + ownCacheBytes

/** Reserve the cache never takes. */
internal fun reserveBytes(totalBytes: Long): Long = maxOf(RESERVE_MIN, totalBytes * RESERVE_PERCENT / 100)

/** Free space above the reserve. */
internal fun usableBytes(freeBytes: Long, totalBytes: Long): Long =
    maxOf(0L, freeBytes - reserveBytes(totalBytes))

private fun floorMb(bytes: Long): Long = bytes / MB * MB

/** M3.2: video U * 0.25 in 50 MB..1 GB, images U * 0.05 in 30..200 MB; U below 80 MB = no video disk cache. */
fun autoLimits(freeBytes: Long, totalBytes: Long): CacheLimits {
    val usable = usableBytes(freeBytes, totalBytes)
    if (usable < NO_DISK_VIDEO_BELOW) return CacheLimits(0L, IMAGES_MIN)
    return CacheLimits(
        videoBytes = floorMb((usable / 4).coerceIn(VIDEO_MIN, VIDEO_MAX)),
        imagesBytes = floorMb((usable / 20).coerceIn(IMAGES_MIN, IMAGES_MAX)),
    )
}

/** M3.3: the manual slider range ends at video U * 0.5 and images U * 0.1. */
fun ceilings(freeBytes: Long, totalBytes: Long): CacheLimits {
    val usable = usableBytes(freeBytes, totalBytes)
    return CacheLimits(floorMb(usable / 2), floorMb(usable / 10))
}

/** Auto limits, or the manual values lowered to the ceilings. */
fun effectiveLimits(
    mode: CacheMode,
    manualVideoMb: Long,
    manualImagesMb: Long,
    freeBytes: Long,
    totalBytes: Long,
): CacheLimits {
    if (mode == CacheMode.AUTO) return autoLimits(freeBytes, totalBytes)
    val top = ceilings(freeBytes, totalBytes)
    return CacheLimits(
        videoBytes = (manualVideoMb.coerceAtLeast(0L) * MB).coerceAtMost(top.videoBytes),
        imagesBytes = (manualImagesMb.coerceAtLeast(0L) * MB).coerceAtMost(top.imagesBytes),
    )
}

/** Byte budgets handed to MediaLayer: shared ceiling, its floor (64 MB at most) and one budget per kind. */
internal data class KindBudgets(val budget: Long, val minBudget: Long, val imageBudget: Long, val videoBudget: Long)

/**
 * Budgets for [limits]. The core refuses any zero budget, shared or per kind, so the smallest
 * value is 1 byte: no entry fits it, the proxy still streams.
 */
internal fun kindBudgets(limits: CacheLimits): KindBudgets {
    val budget = maxOf(limits.budgetBytes, 1L)
    return KindBudgets(
        budget = budget,
        minBudget = minOf(budget, MIN_BUDGET_CAP),
        imageBudget = maxOf(limits.imagesBytes, 1L),
        videoBudget = maxOf(limits.videoBytes, 1L),
    )
}

/**
 * One D-pad step on a slider: +1 or -1 by 50 MB, kept inside 0..ceiling.
 * A ceiling off the 50 MB grid stays reachable going up and leaves it going down.
 */
internal fun stepMb(currentMb: Long, direction: Int, ceilingBytes: Long): Long {
    val top = ceilingBytes / MB
    val from = currentMb.coerceIn(0L, top)
    return if (direction > 0) {
        minOf(from + STEP_MB, top)
    } else {
        maxOf(0L, (from - 1) / STEP_MB * STEP_MB)
    }
}

/** Slider fill 0..1 of [valueBytes] against [ceilingBytes]. */
internal fun fillFraction(valueBytes: Long, ceilingBytes: Long): Float =
    if (ceilingBytes <= 0L) 0f else (valueBytes.toFloat() / ceilingBytes).coerceIn(0f, 1f)

/** Whole megabytes below 1 GB, one decimal gigabyte with a comma from 1 GB. Units come from resources. */
fun formatSize(bytes: Long, mbUnit: String, gbUnit: String): String {
    if (bytes < GB) return "${bytes / MB} $mbUnit"
    val tenths = bytes * 10 / GB
    return "${tenths / 10},${tenths % 10} $gbUnit"
}

/** Saved choice: mode and manual values in MB. */
class CacheSettings(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    var mode: CacheMode
        get() = if (prefs.getString(KEY_MODE, AUTO) == MANUAL) CacheMode.MANUAL else CacheMode.AUTO
        set(value) = prefs.edit().putString(KEY_MODE, if (value == CacheMode.MANUAL) MANUAL else AUTO).apply()

    var videoMb: Long
        get() = prefs.getLong(KEY_VIDEO, 0L)
        set(value) = prefs.edit().putLong(KEY_VIDEO, value).apply()

    var imagesMb: Long
        get() = prefs.getLong(KEY_IMAGES, 0L)
        set(value) = prefs.edit().putLong(KEY_IMAGES, value).apply()

    private companion object {
        const val PREFS = "cache_settings"
        const val KEY_MODE = "mode"
        const val KEY_VIDEO = "video_mb"
        const val KEY_IMAGES = "images_mb"
        const val AUTO = "auto"
        const val MANUAL = "manual"
    }
}
