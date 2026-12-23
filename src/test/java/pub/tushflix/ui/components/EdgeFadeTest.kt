package pub.tushflix.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class EdgeFadeTest {

    @Test
    fun theGradientIsPaintedUpToApi25() {
        listOf(23 to true, 24 to true, 25 to true, 26 to false, 28 to false, 31 to false).forEach { (sdk, painted) ->
            assertEquals("API $sdk", painted, paintsEdgeFade(sdk))
        }
    }

    @Test
    fun stripCoversOnlyTheChildInTheEdge() {
        class Case(val name: String, val strip: Bounds, val child: Bounds, val alongX: Boolean, val cover: List<Float>?)

        // A grid of 1000x500 with a fade of 40.
        val top = Bounds(0f, 0f, 1000f, 40f)
        val bottom = Bounds(0f, 460f, 1000f, 500f)
        val left = Bounds(0f, 0f, 40f, 500f)
        val right = Bounds(960f, 0f, 1000f, 500f)
        listOf(
            Case("top inside", top, Bounds(100f, 5f, 200f, 35f), true, listOf(100f, 0f, 200f, 40f)),
            Case("top reaching in", top, Bounds(100f, 30f, 200f, 230f), true, listOf(100f, 0f, 200f, 40f)),
            Case("top cut", top, Bounds(100f, -80f, 200f, 120f), true, listOf(100f, 0f, 200f, 40f)),
            Case("top outside", top, Bounds(100f, 40f, 200f, 240f), true, null),
            Case("bottom inside", bottom, Bounds(100f, 465f, 200f, 495f), true, listOf(100f, 460f, 200f, 500f)),
            Case("bottom reaching in", bottom, Bounds(100f, 300f, 200f, 470f), true, listOf(100f, 460f, 200f, 500f)),
            Case("bottom cut", bottom, Bounds(-20f, 400f, 200f, 600f), true, listOf(0f, 460f, 200f, 500f)),
            Case("bottom outside", bottom, Bounds(100f, 260f, 200f, 460f), true, null),
            Case("left inside", left, Bounds(5f, 100f, 35f, 300f), false, listOf(0f, 100f, 40f, 300f)),
            Case("left reaching in", left, Bounds(30f, 100f, 180f, 300f), false, listOf(0f, 100f, 40f, 300f)),
            Case("left cut", left, Bounds(-90f, 100f, 60f, 300f), false, listOf(0f, 100f, 40f, 300f)),
            Case("left outside", left, Bounds(-150f, 100f, 0f, 300f), false, null),
            Case("right inside", right, Bounds(965f, 100f, 995f, 300f), false, listOf(960f, 100f, 1000f, 300f)),
            Case("right reaching in", right, Bounds(820f, 100f, 970f, 300f), false, listOf(960f, 100f, 1000f, 300f)),
            Case("right cut", right, Bounds(940f, 400f, 1090f, 600f), false, listOf(960f, 400f, 1000f, 500f)),
            Case("right outside", right, Bounds(1000f, 100f, 1150f, 300f), false, null),
        ).forEach {
            val out = Bounds()
            val covered = coverStrip(it.strip, it.child, it.alongX, out)
            val cover = if (covered) listOf(out.left, out.top, out.right, out.bottom) else null
            assertEquals(it.name, it.cover, cover)
        }
    }
}
