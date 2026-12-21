package pub.tushflix.ui

import java.util.Calendar
import java.util.TimeZone
import pub.tushflix.remote.RemotePhoneInfo

/** One row of the phone list: [title] is unique among the rows. */
data class RemotePhoneRow(val phone: RemotePhoneInfo, val title: String)

/**
 * The rows for [phones] given in pairing order, last used first. Equal names get " 2", " 3" in pairing
 * order, so a name stays with its phone while the rows move. A blank name shows as [unnamed].
 */
fun remotePhoneRows(phones: List<RemotePhoneInfo>, unnamed: String): List<RemotePhoneRow> {
    val taken = HashSet<String>()
    return phones.map { phone ->
        val name = phone.name.ifBlank { unnamed }
        var title = name
        var number = 1
        while (!taken.add(title)) title = "$name ${++number}"
        RemotePhoneRow(phone, title)
    }.sortedByDescending { it.phone.lastUsed }
}

/** The words of [remoteTimeText]: [today] and [yesterday] hold one `%1$s` for the time, [months] 12 names. */
data class RemoteTimeWords(val today: String, val yesterday: String, val months: List<String>)

/** When a phone was last used, as of [now] in [zone]: the time today and yesterday, else "day month". */
fun remoteTimeText(lastUsed: Long, now: Long, zone: TimeZone, words: RemoteTimeWords): String {
    fun at(time: Long) = Calendar.getInstance(zone).apply { timeInMillis = time }
    val used = at(lastUsed)
    fun sameDay(other: Calendar) = used.get(Calendar.YEAR) == other.get(Calendar.YEAR) &&
        used.get(Calendar.DAY_OF_YEAR) == other.get(Calendar.DAY_OF_YEAR)
    val day = at(now)
    val time = "%02d:%02d".format(used.get(Calendar.HOUR_OF_DAY), used.get(Calendar.MINUTE))
    if (sameDay(day)) return words.today.format(time)
    day.add(Calendar.DAY_OF_YEAR, -1)
    if (sameDay(day)) return words.yesterday.format(time)
    return "${used.get(Calendar.DAY_OF_MONTH)} ${words.months[used.get(Calendar.MONTH)]}"
}

/**
 * The phone row that takes the focus of the row [focused] when the list [before] becomes [after]: the
 * same phone, else the next one that stayed. Null = no phone row below it.
 */
fun remoteFocus(focused: String, before: List<String>, after: List<String>): String? {
    if (focused in after) return focused
    return before.drop(before.indexOf(focused) + 1).firstOrNull { it in after }
}
