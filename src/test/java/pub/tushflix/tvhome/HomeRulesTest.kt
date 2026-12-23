package pub.tushflix.tvhome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pub.tushflix.data.HiddenContent
import pub.tushflix.data.HiddenSwitch
import pub.tushflix.data.Ttl
import pub.tushflix.model.Item

class HomeRulesTest {

    private fun film(id: Int, time: Long, duration: Long = 6000, seen: Long = id.toLong(), finished: Boolean = false) =
        ViewRow(id, "f$id", id, 0, 0, time, duration, finished, seen)

    private fun episode(id: Int, time: Long, duration: Long = 2400, seen: Long = id.toLong(), number: Int = 1) =
        ViewRow(id, "s$id", id * 10 + number, 1, number, time, duration, false, seen)

    private fun news(id: Int, count: Int = 1, updatedAt: Long = 0) = SerialNews(id, "n$id", count, updatedAt)

    private fun select(
        history: List<ViewRow>,
        serials: List<SerialNews> = emptyList(),
        removed: Map<Int, Long> = emptyMap(),
    ) = selectPlayNext(history, serials, trackNewCounts(emptyMap(), serials, 1_000_000), removed)

    @Test
    fun filmStartsOverTwoMinutesOrThreePercent() {
        assertFalse(isStarted(film(1, time = 120, duration = 6000)))
        assertTrue(isStarted(film(1, time = 121, duration = 6000)))
        assertTrue(isStarted(film(1, time = 31, duration = 1000)))
        assertFalse(isStarted(film(1, time = 30, duration = 1000)))
    }

    @Test
    fun episodeStartsOverTwoMinutesOnly() {
        assertFalse(isStarted(episode(1, time = 120, duration = 1000)))
        assertTrue(isStarted(episode(1, time = 121, duration = 1000)))
    }

    @Test
    fun filmIsFinishedUnderFivePercentLeft() {
        assertFalse(isFinished(film(1, time = 5700, duration = 6000)))
        assertTrue(isFinished(film(1, time = 5701, duration = 6000)))
        assertTrue(isFinished(film(1, time = 200, finished = true)))
    }

    @Test
    fun episodeIsFinishedUnderThreeMinutesLeft() {
        assertFalse(isFinished(episode(1, time = 2220)))
        assertTrue(isFinished(episode(1, time = 2221)))
    }

    @Test
    fun newAppearsOnlyWithoutContinue() {
        val result = select(listOf(episode(1, time = 600), episode(2, time = 2390)), listOf(news(1), news(2), news(3, 0)))
        assertEquals(mapOf(1 to NextKind.CONTINUE, 2 to NextKind.NEW), result.associate { it.itemId to it.kind })
    }

    @Test
    fun newestViewDecidesOneEntryPerTitle() {
        val rows = listOf(episode(1, time = 600, seen = 10, number = 1), episode(1, time = 700, seen = 20, number = 2))
        assertEquals(700L, select(rows).single().view?.timeSec)
    }

    @Test
    fun engagementIsTheViewTimeAndOrdersTheRows() {
        val result = select(listOf(film(1, time = 500, seen = 100), film(2, time = 500, seen = 900)))
        assertEquals(listOf(2 to 900_000L, 1 to 100_000L), result.map { it.itemId to it.engagedAtMs })
    }

    @Test
    fun newTimeIsTheMomentTheCountGrew() {
        val first = trackNewCounts(emptyMap(), listOf(news(1, 1, updatedAt = 500)), now = 1000)
        assertEquals(500L, first.getValue(1).grownAtMs)
        val same = trackNewCounts(first, listOf(news(1, 1)), now = 2000)
        assertEquals(500L, same.getValue(1).grownAtMs)
        val grown = trackNewCounts(same, listOf(news(1, 2)), now = 3000)
        assertEquals(3000L, grown.getValue(1).grownAtMs)
    }

    @Test
    fun playNextHoldsTenRows() {
        assertEquals(PLAY_NEXT_MAX, select((1..15).map { film(it, time = 500) }).size)
    }

    @Test
    fun removedItemStaysAwayUntilANewerView() {
        val removed = mapOf(1 to 50_000L)
        assertEquals(emptyList<NextEntry>(), select(listOf(film(1, time = 500, seen = 50)), removed = removed))
        assertEquals(1, select(listOf(film(1, time = 500, seen = 51)), removed = removed).size)
        assertEquals(emptyList<NextEntry>(), select(emptyList(), listOf(news(1)), removed = removed))
    }

    @Test
    fun removalsKeepTheNewestTwoHundred() {
        var removed = emptyMap<Int, Long>()
        (1..REMOVED_MAX + 2).forEach { removed = addRemoved(removed, it, it.toLong()) }
        assertEquals(REMOVED_MAX, removed.size)
        assertEquals(3, removed.keys.first())
    }

    @Test
    fun defaultChannelInterleavesFilmsAndSerials() {
        assertEquals(listOf(1, 10, 2, 11, 3), interleave(listOf(1, 2, 3), listOf(10, 11)))
        val items = interleave(listOf(Item(id = 1), Item(id = 2)), listOf(Item(id = 1), Item(id = 3)))
        assertEquals(listOf(1, 3), channelItems(items, removed = setOf(2)).map { it.id })
        assertEquals(CHANNEL_MAX, channelItems((1..30).map { Item(id = it) }, emptySet()).size)
    }

    @Test
    fun aChannelIsRefilledAfterHiding() {
        fun list(ids: IntRange) = ids.map { Item(id = it, type = if (it % 2 == 0) "tvshow" else "serial") }
        val lists = listOf(list(1..30), list(101..130))
        val off = channelItems(channelCandidates(lists, HiddenContent()), emptySet())
        assertEquals((1..10).flatMap { listOf(it, it + 100) }, off.map { it.id })
        val on = channelItems(channelCandidates(lists, HiddenContent(setOf(HiddenSwitch.TV_SHOWS))), removed = setOf(1))
        assertEquals(CHANNEL_MAX, on.size)
        assertEquals((101..119 step 2).toList(), on.map { it.id!! }.filter { it > 100 })
        assertEquals((3..21 step 2).toList(), on.map { it.id!! }.filter { it < 100 })
    }

    @Test
    fun equalRowsAreNotWrittenAgain() {
        val rows = listOf("a", "b2", "c")
        val ids = mapOf("a" to 1, "b2" to 2, "c" to 3)
        val stored = listOf(
            StoredProgram(11, 1, rowHash("a")),
            StoredProgram(12, 2, rowHash("b1")),
            StoredProgram(14, 4, rowHash("d")),
            StoredProgram(15, 5, null, keep = true),
        )
        val plan = planRows(stored, rows) { ids.getValue(it) }
        assertEquals(listOf("c"), plan.insert)
        assertEquals(listOf(12L to "b2"), plan.update)
        assertEquals(listOf(14L), plan.delete)
    }

    @Test
    fun trailerNeedsADetailYoungerThanTwelveHours() {
        val now = 100 * TRAILER_DETAIL_MAX_AGE_MS
        assertEquals("u", trailerUrl("u", now - TRAILER_DETAIL_MAX_AGE_MS + 1, now))
        assertNull(trailerUrl("u", now - TRAILER_DETAIL_MAX_AGE_MS, now))
        assertNull(trailerUrl("u", null, now))
        assertNull(trailerUrl(" ", now, now))
    }

    @Test
    fun visibilityDecisionTable() {
        val flags = listOf(false, true)
        for (isDefault in flags) for (dialog in flags) for (seen in flags) for (asked in flags) {
            val expected = when {
                seen -> Ask.NONE
                isDefault -> Ask.REQUEST
                asked || dialog -> Ask.NONE
                else -> Ask.REQUEST
            }
            val case = "default=$isDefault dialog=$dialog seen=$seen asked=$asked"
            assertEquals(case, expected, visibilityAsk(isDefault, dialog, false, seen, asked))
            assertEquals(case, Ask.NONE, visibilityAsk(isDefault, dialog, true, seen, asked))
        }
    }

    @Test
    fun startWithTheSystemDialogRequestsTheDefaultChannelOnly() {
        val asks = HomeChannel.entries.associateWith { channel ->
            visibilityAsk(channel == HomeChannel.NEW, hasDialog = true, browsable = false, seenVisible = false, asked = false)
        }
        assertEquals(
            mapOf(
                HomeChannel.NEW to Ask.REQUEST,
                HomeChannel.EPISODES to Ask.NONE,
                HomeChannel.HOT to Ask.NONE,
                HomeChannel.FRESH to Ask.NONE,
            ),
            asks,
        )
    }

    @Test
    fun oneTimeDetailsJobNeedsASignedInUserAMissingOrOldDetailAndAnHourGap() {
        val now = 100 * Ttl.TRAILER
        val fresh = now - Ttl.TRAILER
        val old = fresh - 1
        fun needed(fetchedAt: List<Long?>, lastStartAt: Long? = null, signedIn: Boolean = true) =
            detailsJobNeeded(signedIn, fetchedAt, lastStartAt, now, Ttl.TRAILER)

        assertTrue("missing", needed(listOf(fresh, null)))
        assertTrue("old", needed(listOf(fresh, old)))
        assertFalse("fresh", needed(listOf(fresh, now)))
        assertFalse("no programs", needed(emptyList()))
        assertFalse("within 1 h", needed(listOf(null), lastStartAt = now - DETAILS_ONCE_GAP_MS + 1))
        assertTrue("1 h later", needed(listOf(null), lastStartAt = now - DETAILS_ONCE_GAP_MS))
        assertFalse("signed out", needed(listOf(null), signedIn = false))
    }

    @Test
    fun starsAreHalfOfTheKinopoiskOrImdbRating() {
        assertEquals("4.0", stars(8.0, 6.0))
        assertEquals("3.0", stars(0.0, 6.0))
        assertNull(stars(null, 0.0))
    }

    @Test
    fun debounceSkipsRunWithinGap() {
        assertTrue(shouldSyncNow(lastRunAt = null, now = 1_000))
        assertFalse(shouldSyncNow(lastRunAt = 1_000, now = 1_000 + SYNC_DEBOUNCE_MS - 1))
        assertTrue(shouldSyncNow(lastRunAt = 1_000, now = 1_000 + SYNC_DEBOUNCE_MS))
        assertTrue(shouldSyncNow(lastRunAt = 5_000, now = 1_000))
    }
}
