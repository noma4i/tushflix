package pub.tushflix.tvhome

import android.content.Context
import androidx.core.content.edit

/** Small persisted state of the home screen: visibility flags, user removals, `new` counters. */
class HomeState(context: Context) {

    private val prefs = context.getSharedPreferences("tushflix_tvhome", Context.MODE_PRIVATE)

    fun seenVisible(channel: HomeChannel): Boolean = prefs.getBoolean("seen_${channel.key}", false)

    fun markSeenVisible(channel: HomeChannel) = prefs.edit { putBoolean("seen_${channel.key}", true) }

    fun asked(channel: HomeChannel): Boolean = prefs.getBoolean("asked_${channel.key}", false)

    fun markAsked(channel: HomeChannel) = prefs.edit { putBoolean("asked_${channel.key}", true) }

    /** The last start of the one-time detail job; null before the first one. */
    var detailsJobStartedAt: Long?
        get() = prefs.getLong(KEY_DETAILS_JOB_AT, 0L).takeIf { it > 0L }
        set(value) = prefs.edit { putLong(KEY_DETAILS_JOB_AT, value ?: 0L) }

    var removedNext: Map<Int, Long>
        get() = readRemoved(KEY_REMOVED_NEXT)
        set(value) = writeRemoved(KEY_REMOVED_NEXT, value)

    var removedPreview: Map<Int, Long>
        get() = readRemoved(KEY_REMOVED_PREVIEW)
        set(value) = writeRemoved(KEY_REMOVED_PREVIEW, value)

    var newCounts: Map<Int, NewCount>
        get() = records(KEY_NEW_COUNTS, 3).associate { it[0].toInt() to NewCount(it[1].toInt(), it[2]) }
        set(value) = prefs.edit {
            putString(KEY_NEW_COUNTS, value.entries.joinToString(",") { "${it.key}:${it.value.count}:${it.value.grownAtMs}" })
        }

    /** Sign-out: the removals and counters belong to the account. */
    fun clearAccount() = prefs.edit {
        remove(KEY_REMOVED_NEXT)
        remove(KEY_REMOVED_PREVIEW)
        remove(KEY_NEW_COUNTS)
    }

    private fun readRemoved(key: String): Map<Int, Long> = records(key, 2).associate { it[0].toInt() to it[1] }

    private fun writeRemoved(key: String, value: Map<Int, Long>) = prefs.edit {
        putString(key, value.entries.joinToString(",") { "${it.key}:${it.value}" })
    }

    /** Records "a:b,c:d" of [size] numbers each, in stored order. */
    private fun records(key: String, size: Int): List<List<Long>> =
        prefs.getString(key, "").orEmpty()
            .split(',')
            .map { record -> record.split(':').mapNotNull { it.toLongOrNull() } }
            .filter { it.size == size }

    private companion object {
        const val KEY_REMOVED_NEXT = "removed_next"
        const val KEY_REMOVED_PREVIEW = "removed_preview"
        const val KEY_NEW_COUNTS = "new_counts"
        const val KEY_DETAILS_JOB_AT = "details_job_at"
    }
}
