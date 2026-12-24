package pub.tushflix.ui

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.util.Locale

class PlayerTrackLabelTest {

    private class Case(
        val kind: TrackKind,
        val height: Int?,
        val label: String?,
        val language: String?,
        val channels: Int?,
        val isHdr: Boolean,
        val expected: String,
    )

    private lateinit var savedLocale: Locale

    @Before
    fun useEnglish() {
        savedLocale = Locale.getDefault()
        Locale.setDefault(Locale.ENGLISH)
    }

    @After
    fun restoreLocale() {
        Locale.setDefault(savedLocale)
    }

    @Test
    fun trackLabelTable() {
        val cases = listOf(
            Case(TrackKind.VIDEO, 1080, null, null, null, false, "1080p"),
            Case(TrackKind.VIDEO, 2160, null, "ru", 6, true, "2160p HDR"),
            Case(TrackKind.VIDEO, 0, null, null, null, false, ""),
            Case(TrackKind.VIDEO, null, "x", null, null, false, ""),
            Case(TrackKind.AUDIO, null, "Dub", "ru", 2, false, "Dub"),
            Case(TrackKind.AUDIO, null, "  ", "ru", 2, false, "Russian"),
            Case(TrackKind.AUDIO, null, null, "ru", 6, false, "Russian, 5.1"),
            Case(TrackKind.AUDIO, null, "Dub", null, 6, false, "Dub, 5.1"),
            Case(TrackKind.AUDIO, null, null, "en", 8, false, "English"),
            Case(TrackKind.AUDIO, null, null, "und", 2, false, ""),
            Case(TrackKind.AUDIO, null, null, null, null, false, ""),
            Case(TrackKind.TEXT, null, null, "en", 6, false, "English"),
            Case(TrackKind.TEXT, null, "Forced", "en", null, false, "Forced"),
        )
        cases.forEach { c ->
            assertEquals(
                "${c.kind} h=${c.height} label=${c.label} lang=${c.language} ch=${c.channels}",
                c.expected,
                trackLabel(c.kind, c.height, c.label, c.language, c.channels, c.isHdr),
            )
        }
    }

    @Test
    fun videoClassFromWidth() {
        val cases = listOf(
            Triple(3840, 1600, "2160p"),
            Triple(1920, 800, "1080p"),
            Triple(1488, 1072, "1080p"),
            Triple(1472, 1072, "1080p"),
            Triple(1376, 1072, "1080p"),
            Triple(1280, 934, "720p"),
            Triple(1280, 534, "720p"),
            Triple(854, 356, "480p"),
            Triple(720, 300, "480p"),
            Triple(640, 266, "480p"),
            Triple(480, 200, "200p"),
        )
        cases.forEach { (w, h, expected) ->
            assertEquals("${w}x$h", expected, videoClassLabel(w, h))
            assertEquals(expected, trackLabel(TrackKind.VIDEO, h, null, null, null, false, w))
        }
        assertEquals("1080p HDR", trackLabel(TrackKind.VIDEO, 800, null, null, null, true, 1920))
    }

    @Test
    fun audioRowsCollapseDuplicatesAndSplitCollisions() {
        val dub = "Dub"
        assertEquals(listOf("Dub, 5.1"), audioRowLabels(listOf(Triple(dub, 6, "AC3"))))
        assertEquals(
            listOf("Dub 2.0 AAC", null, "Dub 5.1 AC3", "Orig"),
            audioRowLabels(
                listOf(
                    Triple(dub, 2, "AAC"),
                    Triple(dub, 2, "AAC"),
                    Triple(dub, 6, "AC3"),
                    Triple("Orig", 2, "AAC"),
                ),
            ),
        )
        assertEquals("EAC3", codecShortName("audio/eac3-joc"))
        assertEquals("AAC", codecShortName("audio/mp4a-latm"))
    }

    @Test
    fun playerTitleUsesLocalNameAndEpisode() {
        assertEquals("Local", playerTitle("Local / Original", null))
        assertEquals("Local - Pilot", playerTitle("Local / Original", "Pilot"))
        assertEquals("Local", playerTitle("Local", " "))
        assertEquals("Pilot", playerTitle(null, "Pilot"))
    }
}
