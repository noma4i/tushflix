package pub.tushflix.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SlowSegmentSelectionTest {

    /** 1080p, 720p, 480p, in the order of a selection. */
    private val three = mapOf(0 to 4_000_000, 1 to 2_000_000, 2 to 800_000)

    /** Speed of a load of [loadedBytes] in [loadTimeMs]; a 10 s segment of the first variant is 5 MB. */
    private data class Case(
        val name: String,
        val expected: Set<Int>,
        val loadedBytes: Long = 250_000,
        val loadTimeMs: Long = 2_000,
        val bitrate: Int = 4_000_000,
        val bufferedS: Long = 5,
        val variants: Map<Int, Int>? = null,
    )

    @Test
    fun decisionTable() {
        val cases = listOf(
            Case("slow, small buffer", setOf(0, 1)),
            Case("slow, stalled", setOf(0, 1), bufferedS = 0),
            Case("middle speed keeps what it carries", setOf(0), loadedBytes = 625_000),
            Case("fast network", emptySet(), loadedBytes = 2_000_000),
            Case("slow, big buffer", emptySet(), bufferedS = 40),
            Case("only 1 variant", emptySet(), variants = mapOf(0 to 4_000_000)),
            Case("already lowest", emptySet(), loadedBytes = 100_000, bitrate = 800_000, bufferedS = 0),
            Case("0 bytes", emptySet(), loadedBytes = 0, loadTimeMs = 30_000),
            Case("under 2 s", emptySet(), loadedBytes = 100_000, loadTimeMs = 1_999),
            // 0.5 MB left of 5 MB; the lowest variant needs 1 MB.
            Case("lower variant not faster than the rest", emptySet(), loadedBytes = 4_500_000,
                loadTimeMs = 36_000, bufferedS = 0),
        )
        for (case in cases) {
            val dropped = variantsToDrop(
                case.loadedBytes, case.loadTimeMs, case.bitrate, 10_000_000, case.bufferedS * 1_000_000,
                case.variants ?: three,
            )
            assertEquals(case.name, case.expected, dropped)
        }
    }

    @Test
    fun lowestVariantIsNeverExcluded() {
        val unordered = mapOf(0 to 800_000, 1 to 4_000_000, 2 to 2_000_000)
        for (loadedBytes in listOf(1L, 1_000L, 25_000L, 200_000L, 900_000L)) {
            val dropped = variantsToDrop(loadedBytes, 2_000, 4_000_000, 10_000_000, 0, unordered)
            assertFalse("$loadedBytes bytes", 0 in dropped)
        }
    }
}
