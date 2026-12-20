package pub.tushflix.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TokenPatternTest {

    // java.util.regex spells a named group (?<name>...); MediaLayer's pattern syntax uses (?P<name>...).
    private val regex = Regex(MediaLayerSetup.KINOPUB_TOKEN_PATTERN.replace("(?P<", "(?<"))

    @Test
    fun hlsSegmentUrlYieldsToken() {
        val match = regex.find("https://x.cdntogo.net/hls/TOK/6/51/a.mp4/index-v1.m3u8")
        assertTrue(match != null)
        assertEquals("TOK", match!!.groups["token"]?.value)
        assertEquals("hls", match.groupValues[1])
    }

    @Test
    fun manifestUrlYieldsToken() {
        val match = regex.find("https://api.srvkp.com/manifest/hls4/TOK/1181296.m3u8")
        assertTrue(match != null)
        assertEquals("TOK", match!!.groups["token"]?.value)
        assertEquals("manifest/hls4", match.groupValues[1])
    }
}
