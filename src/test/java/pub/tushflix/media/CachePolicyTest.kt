package pub.tushflix.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CachePolicyTest {

    @Test
    fun largeStorageHitsTheCaps() {
        val total = 32 * GB
        val free = 20 * GB
        assertEquals(total * 15 / 100, reserveBytes(total))
        assertEquals(free - total * 15 / 100, usableBytes(free, total))
        val limits = autoLimits(free, total)
        assertEquals(1 * GB, limits.videoBytes)
        assertEquals(200 * MB, limits.imagesBytes)
    }

    @Test
    fun smallStorageUsesTheMinimumReserve() {
        val total = 8 * GB
        val free = 3 * GB
        assertEquals(2 * GB, reserveBytes(total))
        assertEquals(1 * GB, usableBytes(free, total))
        val limits = autoLimits(free, total)
        assertEquals(256 * MB, limits.videoBytes)
        assertEquals(51 * MB, limits.imagesBytes)
    }

    @Test
    fun ownCacheCountsAsFreeSpace() {
        val total = 8 * GB
        val available = 2764 * MB
        val free = policyFreeBytes(available, 308 * MB)
        assertEquals(3 * GB, free)
        assertEquals(256 * MB, autoLimits(free, total).videoBytes)
        assertTrue(autoLimits(available, total).videoBytes < 256 * MB)
    }

    @Test
    fun usableBelow80MbDropsVideoCache() {
        val limits = autoLimits(freeBytes = 2 * GB + 50 * MB, totalBytes = 8 * GB)
        assertEquals(0L, limits.videoBytes)
        assertEquals(30 * MB, limits.imagesBytes)
    }

    @Test
    fun freeBelowReserveStillKeepsOnlyImages() {
        val limits = autoLimits(freeBytes = 1 * GB, totalBytes = 8 * GB)
        assertEquals(0L, limits.videoBytes)
        assertEquals(30 * MB, limits.imagesBytes)
    }

    @Test
    fun ceilingsAreHalfAndTenthOfUsable() {
        val top = ceilings(freeBytes = 3 * GB, totalBytes = 8 * GB)
        assertEquals(512 * MB, top.videoBytes)
        assertEquals(102 * MB, top.imagesBytes)
    }

    @Test
    fun manualValueAboveCeilingIsLowered() {
        // usable 1 GB: video ceiling 512 MB
        val limits = effectiveLimits(CacheMode.MANUAL, 900, 10, 3 * GB, 8 * GB)
        assertEquals(512 * MB, limits.videoBytes)
        assertEquals(10 * MB, limits.imagesBytes)
    }

    @Test
    fun manualValueAboveFiveHundredCeilingIsFiveHundred() {
        // usable 1000 MB: video ceiling 500 MB
        val free = 2 * GB + 1000 * MB
        assertEquals(500 * MB, ceilings(free, 8 * GB).videoBytes)
        assertEquals(500 * MB, effectiveLimits(CacheMode.MANUAL, 900, 0, free, 8 * GB).videoBytes)
    }

    @Test
    fun autoModeIgnoresManualValues() {
        val auto = autoLimits(3 * GB, 8 * GB)
        assertEquals(auto, effectiveLimits(CacheMode.AUTO, 900, 900, 3 * GB, 8 * GB))
    }

    @Test
    fun limitsNeverExceedUsableSpace() {
        val total = 8 * GB
        for (freeMb in listOf(0L, 500L, 2100L, 2500L, 3000L, 10_000L)) {
            val free = freeMb * MB
            val top = ceilings(free, total)
            assertTrue(top.videoBytes + top.imagesBytes <= usableBytes(free, total))
        }
    }

    @Test
    fun stepsAreFiftyMegabytes() {
        val ceiling = 512 * MB
        assertEquals(50L, stepMb(0, +1, ceiling))
        assertEquals(100L, stepMb(50, +1, ceiling))
        assertEquals(50L, stepMb(100, -1, ceiling))
        assertEquals(0L, stepMb(0, -1, ceiling))
        assertEquals(0L, stepMb(30, -1, ceiling))
    }

    @Test
    fun stepsStopAtTheCeiling() {
        val ceiling = 512 * MB
        assertEquals(512L, stepMb(500, +1, ceiling))
        assertEquals(512L, stepMb(512, +1, ceiling))
        assertEquals(500L, stepMb(512, -1, ceiling))
    }

    @Test
    fun fillIsValueOverCeiling() {
        assertEquals(0.5f, fillFraction(256 * MB, 512 * MB), 0.0001f)
        assertEquals(0f, fillFraction(10 * MB, 0L), 0f)
        assertEquals(1f, fillFraction(900 * MB, 512 * MB), 0f)
    }

    @Test
    fun sizeFormatter() {
        assertEquals("0 MB", formatSize(0L, "MB", "GB"))
        assertEquals("245 MB", formatSize(245 * MB, "MB", "GB"))
        assertEquals("1023 MB", formatSize(1023 * MB, "MB", "GB"))
        assertEquals("1,0 GB", formatSize(1 * GB, "MB", "GB"))
        assertEquals("1,2 GB", formatSize(1 * GB + 250 * MB, "MB", "GB"))
        assertEquals("15,2 GB", formatSize(15 * GB + 220 * MB, "MB", "GB"))
    }
}
