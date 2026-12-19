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
    fun playerTitleUsesLocalNameAndEpisode() {
        assertEquals("Local", playerTitle("Local / Original", null))
        assertEquals("Local - Pilot", playerTitle("Local / Original", "Pilot"))
        assertEquals("Local", playerTitle("Local", " "))
        assertEquals("Pilot", playerTitle(null, "Pilot"))
    }
}
