package pub.tushflix.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SlowSegmentSelectionTest {

    /** 1080p, 720p, 480p, in the order of a selection. */
    private val three = mapOf(0 to 4_000_000, 1 to 2_000_000, 2 to 800_000)

    /** A 10 s segment of the first variant is 5 MB; [speed] is in bit/s. */
    private data class Case(
        val name: String,
        val expected: Set<Int>,
        val speed: Long = 1_000_000,
        val loadedBytes: Long = 250_000,
        val bitrate: Int = 4_000_000,
        val bufferedS: Long = 5,
        val variants: Map<Int, Int>? = null,
    )

    @Test
    fun decisionTable() {
        val cases = listOf(
            Case("slow, small buffer", setOf(0, 1)),
            Case("slow, stalled", setOf(0, 1), bufferedS = 0),
            Case("stopped load, 15 s ahead", setOf(0, 1), speed = 0, bufferedS = 15),
            Case("stopped load, 60 s ahead", emptySet(), speed = 0, bufferedS = 60),
            Case("trickle, 60 s ahead", emptySet(), speed = 100_000, bufferedS = 60),
            Case("middle speed keeps what it carries", setOf(0), speed = 2_500_000),
            Case("fast network", emptySet(), speed = 8_000_000),
            Case("slow, big buffer", emptySet(), bufferedS = 40),
            Case("only 1 variant", emptySet(), variants = mapOf(0 to 4_000_000)),
            Case("already lowest", emptySet(), speed = 400_000, bitrate = 800_000, bufferedS = 0),
            Case("0 bytes", emptySet(), speed = 0, loadedBytes = 0),
            // 0.5 MB left of 5 MB; the lowest variant needs 1 MB.
            Case("lower variant not faster than the rest", emptySet(), loadedBytes = 4_500_000, bufferedS = 0),
        )
        for (case in cases) {
            val dropped = variantsToDrop(
                case.loadedBytes, case.speed, case.bitrate, 10_000_000, case.bufferedS * 1_000_000,
                case.variants ?: three,
            )
            assertEquals(case.name, case.expected, dropped)
        }
    }

    @Test
    fun lowestVariantIsNeverExcluded() {
        val unordered = mapOf(0 to 800_000, 1 to 4_000_000, 2 to 2_000_000)
        for (speed in listOf(0L, 4_000L, 100_000L, 800_000L, 3_600_000L)) {
            val dropped = variantsToDrop(250_000, speed, 4_000_000, 10_000_000, 0, unordered)
            assertFalse("$speed bit/s", 0 in dropped)
        }
    }

    /** Looks at a 10 s segment of the first variant every 100 ms; the first drop with its time. */
    private fun firstDrop(untilMs: Long, loaded: (Long) -> Long): Pair<Long, Set<Int>>? {
        val watch = SegmentWatch(0L)
        for (nowMs in 0L..untilMs step 100L) {
            val bytes = minOf(loaded(nowMs), 5_769_720L)
            val dropped = watch.variantsToDrop(nowMs, bytes, 4_600_000, 10_000_000, 5_000_000, three)
            if (dropped.isNotEmpty()) return nowMs to dropped
        }
        return null
    }

    /** Linear between the points of (time, bytes). */
    private fun along(vararg points: Pair<Long, Long>): (Long) -> Long = { atMs ->
        val next = points.indexOfFirst { it.first >= atMs }
        if (next <= 0) {
            if (next == 0) points.first().second else points.last().second
        } else {
            val (fromMs, from) = points[next - 1]
            val (toMs, to) = points[next]
            from + (to - from) * (atMs - fromMs) / (toMs - fromMs)
        }
    }

    @Test
    fun rampUpOfAGoodConnectionIsNotDropped() {
        val seen = along(0L to 0L, 2_000L to 483_094L, 3_000L to 3_000_000L, 3_800L to 5_769_720L)
        assertEquals(null, firstDrop(8_000, seen))
    }

    @Test
    fun slowNetworkDropsAfter4Seconds() {
        // 0.9 Mbit/s = 112 500 bytes a second after the same start.
        val slow = along(0L to 0L, 2_000L to 483_094L, 12_000L to 1_608_094L)
        assertEquals(4_000L to setOf(0, 1), firstDrop(8_000, slow))
    }

    @Test
    fun stoppedStreamIsDropped() {
        assertEquals(4_000L to setOf(0, 1), firstDrop(8_000, along(0L to 0L, 1_000L to 483_094L)))
    }
}
