package pub.tushflix.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pub.tushflix.R
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.TimeZone

class SubscriptionNoticeTest {

    private val utc = TimeZone.getTimeZone("UTC")
    private val sydney = TimeZone.getTimeZone("Australia/Sydney")

    private fun at(zone: TimeZone, day: Int, hour: Int, minute: Int = 0): Long =
        GregorianCalendar(zone).apply {
            clear()
            set(2026, Calendar.DECEMBER, day, hour, minute)
        }.timeInMillis

    private fun notice(nowMs: Long, endMs: Long, zone: TimeZone = utc, limit: Int = REMIND_DAYS_DEFAULT) =
        subscriptionNotice(endMs / 1000, nowMs, zone, limit)

    @Test
    fun shownUpToTheLimit() {
        val now = at(utc, 1, 12)
        for (limit in REMIND_DAYS) {
            assertEquals(SubscriptionNotice.Left(limit), notice(now, at(utc, 1 + limit, 12), limit = limit))
            assertNull(notice(now, at(utc, 2 + limit, 0), limit = limit))
        }
    }

    @Test
    fun daysAreCalendarDaysAcrossMidnight() {
        assertEquals(SubscriptionNotice.Left(1), notice(at(utc, 10, 23, 59), at(utc, 11, 0, 1)))
        assertEquals(SubscriptionNotice.Today, notice(at(utc, 11, 0), at(utc, 11, 23, 59)))
        assertEquals(SubscriptionNotice.Left(12), notice(at(utc, 1, 1), at(utc, 13, 0)))
    }

    @Test
    fun daysFollowTheZoneOfTheTv() {
        val now = at(utc, 10, 12)
        val end = at(utc, 10, 14)
        assertEquals(SubscriptionNotice.Today, notice(now, end, utc))
        assertEquals(SubscriptionNotice.Left(1), notice(now, end, sydney))
    }

    @Test
    fun endedFromTheEndTimeOn() {
        val end = at(utc, 10, 12)
        assertEquals(SubscriptionNotice.Ended, notice(end, end))
        assertEquals(SubscriptionNotice.Ended, notice(at(utc, 20, 0), end))
    }

    @Test
    fun unknownEndGivesNothing() {
        assertNull(subscriptionNotice(null, at(utc, 10, 0), utc, REMIND_DAYS_DEFAULT))
        assertNull(subscriptionNotice(0, at(utc, 10, 0), utc, REMIND_DAYS_DEFAULT))
    }

    @Test
    fun textFollowsRussianPlurals() {
        val expected = mapOf(
            1 to R.string.subscription_days_one,
            2 to R.string.subscription_days_few,
            5 to R.string.subscription_days_many,
            11 to R.string.subscription_days_many,
            21 to R.string.subscription_days_one,
        )
        assertEquals(expected, expected.mapValues { subscriptionNoticeText(SubscriptionNotice.Left(it.key)) })
        assertEquals(R.string.subscription_today, subscriptionNoticeText(SubscriptionNotice.Today))
        assertEquals(R.string.subscription_ended, subscriptionNoticeText(SubscriptionNotice.Ended))
    }
}
