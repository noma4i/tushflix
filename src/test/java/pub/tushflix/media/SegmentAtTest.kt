package pub.tushflix.media

import org.junit.Assert.assertEquals
import org.junit.Test

class SegmentAtTest {

    private val playlist = """
        #EXTM3U
        #EXT-X-TARGETDURATION:11
        #EXTINF:10.427,
        s0.ts
        #EXT-X-DISCONTINUITY
        #EXTINF:9.573,
        s1.ts
        #EXTINF:4,
        s2.ts
        #EXT-X-ENDLIST
    """.trimIndent()

    @Test
    fun picksTheLastSegmentThatStartsNotAfterThePosition() {
        val cases = listOf(
            0L to "s0.ts",
            5_000L to "s0.ts",
            10_426L to "s0.ts",
            10_427L to "s1.ts",
            20_000L to "s2.ts",
            90_000L to "s2.ts",
        )
        for ((positionMs, segment) in cases) assertEquals("at $positionMs", segment, segmentAt(playlist, positionMs))
    }

    @Test
    fun noSegmentGivesNothing() {
        assertEquals(null, segmentAt("", 0L))
        assertEquals(null, segmentAt("#EXTM3U\n#EXT-X-ENDLIST\n", 5_000L))
    }
}
