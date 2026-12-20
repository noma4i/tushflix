package pub.tushflix.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CachePolicyTest {

    @Test
    fun largeStorageHitsTheCaps() {
        val total = 32 * GB
        val free = 20 * GB
        assertEquals(total * 10 / 100, reserveBytes(total))
        assertEquals(free - total * 10 / 100, usableBytes(free, total))
        val limits = autoLimits(free, total)
        assertEquals(1 * GB, limits.videoBytes)
        assertEquals(200 * MB, limits.imagesBytes)
    }

    @Test
    fun smallStorageUsesTheMinimumReserve() {
        val total = 4 * GB
        val free = 1524 * MB
        assertEquals(500 * MB, reserveBytes(total))
        assertEquals(1 * GB, usableBytes(free, total))
        val limits = autoLimits(free, total)
        assertEquals(256 * MB, limits.videoBytes)
        assertEquals(51 * MB, limits.imagesBytes)
    }

    @Test
    fun braviaStorageKeepsVideoCache() {
        val total = 4277040L * 1024L
        val free = 1216296L * 1024L
        assertEquals(500 * MB, reserveBytes(total))
        assertEquals(free - 500 * MB, usableBytes(free, total))
        val limits = autoLimits(free, total)
        assertEquals(171 * MB, limits.videoBytes)
        assertEquals(34 * MB, limits.imagesBytes)
    }

    @Test
    fun ownCacheCountsAsFreeSpace() {
        val total = 4 * GB
        val available = 1216 * MB
        val free = policyFreeBytes(available, 308 * MB)
        assertEquals(1524 * MB, free)
        assertEquals(256 * MB, autoLimits(free, total).videoBytes)
        assertTrue(autoLimits(available, total).videoBytes < 256 * MB)
    }

    @Test
    fun usableBelow80MbDropsVideoCache() {
        val limits = autoLimits(freeBytes = 550 * MB, totalBytes = 4 * GB)
        assertEquals(0L, limits.videoBytes)
        assertEquals(30 * MB, limits.imagesBytes)
    }

    @Test
    fun freeBelowReserveStillKeepsOnlyImages() {
        val limits = autoLimits(freeBytes = 400 * MB, totalBytes = 4 * GB)
        assertEquals(0L, limits.videoBytes)
        assertEquals(30 * MB, limits.imagesBytes)
    }

    @Test
    fun ceilingsAreHalfAndTenthOfUsable() {
        val top = ceilings(freeBytes = 1524 * MB, totalBytes = 4 * GB)
        assertEquals(512 * MB, top.videoBytes)
        assertEquals(102 * MB, top.imagesBytes)
    }

    @Test
    fun manualValueAboveCeilingIsLowered() {
        // usable 1 GB: video ceiling 512 MB
        val limits = effectiveLimits(CacheMode.MANUAL, 900, 10, 1524 * MB, 4 * GB)
        assertEquals(512 * MB, limits.videoBytes)
        assertEquals(10 * MB, limits.imagesBytes)
    }

    @Test
    fun manualValueAboveFiveHundredCeilingIsFiveHundred() {
        // usable 1000 MB: video ceiling 500 MB
        val free = 500 * MB + 1000 * MB
        assertEquals(500 * MB, ceilings(free, 4 * GB).videoBytes)
        assertEquals(500 * MB, effectiveLimits(CacheMode.MANUAL, 900, 0, free, 4 * GB).videoBytes)
    }

    @Test
    fun autoModeIgnoresManualValues() {
        val auto = autoLimits(1524 * MB, 4 * GB)
        assertEquals(auto, effectiveLimits(CacheMode.AUTO, 900, 900, 1524 * MB, 4 * GB))
    }

    @Test
    fun limitsNeverExceedUsableSpace() {
        val total = 4 * GB
        for (freeMb in listOf(0L, 400L, 550L, 1000L, 1524L, 10_000L)) {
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
