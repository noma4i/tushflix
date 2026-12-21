package pub.tushflix.ui

import pub.tushflix.R
import java.util.TimeZone

private const val DAY_MS = 86_400_000L

/** What the brand corner of Home says about the subscription (R4.9a). */
internal sealed interface SubscriptionNotice {
    data class Left(val days: Int) : SubscriptionNotice
    data object Today : SubscriptionNotice
    data object Ended : SubscriptionNotice
}

/**
 * Calendar days of [zone] between [nowMs] and [endTimeSec]. An unknown end, or more than [limitDays]
 * days left, gives nothing.
 */
internal fun subscriptionNotice(endTimeSec: Long?, nowMs: Long, zone: TimeZone, limitDays: Int): SubscriptionNotice? {
    if (endTimeSec == null || endTimeSec <= 0) return null
    val endMs = endTimeSec * 1000
    if (endMs <= nowMs) return SubscriptionNotice.Ended
    val days = (epochDay(endMs, zone) - epochDay(nowMs, zone)).toInt()
    return when {
        days > limitDays -> null
        days == 0 -> SubscriptionNotice.Today
        else -> SubscriptionNotice.Left(days)
    }
}

private fun epochDay(ms: Long, zone: TimeZone): Long = (ms + zone.getOffset(ms)).floorDiv(DAY_MS)

/** The string of [notice]; a string of [SubscriptionNotice.Left] takes the day count. */
internal fun subscriptionNoticeText(notice: SubscriptionNotice): Int = when (notice) {
    is SubscriptionNotice.Left -> russianPlural(
        notice.days,
        R.string.subscription_days_one,
        R.string.subscription_days_few,
        R.string.subscription_days_many,
    )
    SubscriptionNotice.Today -> R.string.subscription_today
    SubscriptionNotice.Ended -> R.string.subscription_ended
}
