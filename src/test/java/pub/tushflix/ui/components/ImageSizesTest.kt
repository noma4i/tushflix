package pub.tushflix.ui.components

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pub.tushflix.model.Posters

class ImageSizesTest {

    private val all = Posters(small = "s", medium = "m", big = "b", wide = "w")

    @Test
    fun cardPosterPrefersSmallThenMediumThenBig() {
        assertEquals("s", ImageSizes.cardPoster(all))
        assertEquals("m", ImageSizes.cardPoster(Posters(small = "", medium = "m", big = "b")))
        assertEquals("b", ImageSizes.cardPoster(Posters(small = " ", medium = null, big = "b")))
        assertNull(ImageSizes.cardPoster(Posters(small = "", medium = "", big = "", wide = "w")))
        assertNull(ImageSizes.cardPoster(null))
    }

    @Test
    fun detailPosterPrefersBigThenMedium() {
        assertEquals("b", ImageSizes.detailPoster(all))
        assertEquals("m", ImageSizes.detailPoster(Posters(small = "s", medium = "m", big = "")))
        assertNull(ImageSizes.detailPoster(Posters(small = "s", medium = null, big = " ")))
        assertNull(ImageSizes.detailPoster(null))
    }

    @Test
    fun backdropPrefersWideThenBig() {
        assertEquals("w", ImageSizes.backdrop(all))
        assertEquals("b", ImageSizes.backdrop(Posters(small = "s", medium = "m", big = "b", wide = "")))
        assertNull(ImageSizes.backdrop(Posters(small = "s", medium = "m", big = "", wide = null)))
        assertNull(ImageSizes.backdrop(null))
    }

    @Test
    fun collectionTilePrefersMediumThenBigThenSmall() {
        assertEquals("m", ImageSizes.collectionTile(all))
        assertEquals("b", ImageSizes.collectionTile(Posters(small = "s", medium = "", big = "b")))
        assertEquals("s", ImageSizes.collectionTile(Posters(small = "s", medium = " ", big = null)))
        assertNull(ImageSizes.collectionTile(Posters(small = "", medium = "", big = "")))
        assertNull(ImageSizes.collectionTile(null))
    }

    @Test
    fun aDeviceIsWeakByAndroidVersionLowRamFlagOrMemory() {
        class Device(val sdk: Int, val lowRam: Boolean, val totalMb: Long, val weak: Boolean)
        listOf(
            Device(28, false, 2900, true),
            Device(29, false, 2900, false),
            Device(31, true, 2900, true),
            Device(31, false, 1535, true),
            Device(31, false, 1536, false),
            // BRAVIA.
            Device(31, false, 2900, false),
        ).forEach {
            assertEquals("${it.sdk} ${it.lowRam} ${it.totalMb}", it.weak, weakDevice(it.sdk, it.lowRam, it.totalMb))
        }
    }

    @Test
    fun focusLoadsAfterTheDelay() = runBlocking {
        val loaded = mutableListOf<String>()
        val delayed = FocusDelay<String>(CoroutineScope(Dispatchers.Default), 200, {}, { loaded += it })
        delayed.focus("a")
        delay(80)
        assertEquals(emptyList<String>(), loaded)
        delay(400)
        assertEquals(listOf("a"), loaded)
    }

    @Test
    fun refocusBeforeTheDelayCancelsThePendingLoad() = runBlocking {
        val loaded = mutableListOf<String>()
        var cancels = 0
        val delayed = FocusDelay<String>(CoroutineScope(Dispatchers.Default), 300, { cancels++ }, { loaded += it })
        delayed.focus("a")
        delay(120)
        delayed.focus("b")
        delay(600)
        assertEquals(listOf("b"), loaded)
        assertEquals(2, cancels)
    }
}
