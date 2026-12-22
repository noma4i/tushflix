package pub.tushflix.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayerLabelsTest {

    private val dubbing = "\u0414\u0443\u0431\u043b\u044f\u0436"
    private val russian = "\u0420\u0443\u0441\u0441\u043a\u0438\u0435"
    private val forced = "\u0444\u043e\u0440\u0441\u0438\u0440\u043e\u0432\u0430\u043d\u043d\u044b\u0435"
    private val forcedShort = "\u0444\u043e\u0440\u0441."
    private val off = "\u0412\u044b\u043a\u043b"
    private val auto = "\u0410\u0432\u0442\u043e"

    @Test
    fun audioShortLabelIsCodeAndChannels() {
        assertEquals("RUS 5.1", shortAudioLabel("01. $dubbing (RUS), 5.1"))
        assertEquals("RUS 5.1", shortAudioLabel("$dubbing (RUS), 5.1"))
    }

    @Test
    fun audioShortLabelWithoutChannelsIsCode() {
        assertEquals("ENG", shortAudioLabel("02. Original (ENG)"))
    }

    @Test
    fun audioShortLabelWithCodecSuffixKeepsChannels() {
        assertEquals("RUS 5.1", shortAudioLabel("$dubbing (RUS) 5.1 EAC3"))
    }

    @Test
    fun audioShortLabelWithoutCodeCutsFirstWord() {
        assertEquals("LOS 5.1", shortAudioLabel("LostFilm, 5.1"))
    }

    @Test
    fun blankAudioStaysBlank() {
        assertEquals("", shortAudioLabel(""))
    }

    @Test
    fun subtitleLabelKeepsTheWholeName() {
        val vietnamese = "\u0412\u044c\u0435\u0442\u043d\u0430\u043c\u0441\u043a\u0438\u0435"
        val portuguese = "\u041f\u043e\u0440\u0442\u0443\u0433\u0430\u043b\u044c\u0441\u043a\u0438\u0435"
        val ukrainian = "\u0423\u043a\u0440\u0430\u0438\u043d\u0441\u043a\u0438\u0435"
        val cases = listOf(
            vietnamese to vietnamese,
            russian to russian,
            "$russian 2" to "$russian 2",
            "$russian ($forced)" to "$russian $forcedShort",
            "$portuguese 2" to "$portuguese 2",
            "$ukrainian ($forced) 2" to "$ukrainian $forcedShort 2",
            "XX" to "XX",
            off to off,
            "" to "",
        )
        cases.forEach { (label, expected) -> assertEquals(label, expected, shortSubtitleLabel(label, forced, forcedShort)) }
    }

    @Test
    fun qualityLabelsStayWhole() {
        assertEquals(auto, shortQualityLabel(auto))
        assertEquals("1080p", shortQualityLabel("1080p"))
    }

    @Test
    fun longLabelEndsWithEllipsis() {
        assertEquals(SHORT_LABEL_MAX, capLabel("1234567890123456789").length)
        assertEquals("1234567890123\u2026", capLabel("1234567890123456789"))
    }

    @Test
    fun listAudioLabelDropsNumberPrefix() {
        assertEquals("$dubbing (RUS), 5.1", listAudioLabel("01. $dubbing (RUS), 5.1"))
        assertEquals("$dubbing (RUS)", listAudioLabel("$dubbing (RUS)"))
        assertEquals("5.1 Mix", listAudioLabel("5.1 Mix"))
    }

    @Test
    fun backHidesAnythingVisible() {
        assertEquals(BackAction.HIDE_ALL, backAction(panelVisible = true, controllerVisible = false, noticeVisible = false))
        assertEquals(BackAction.HIDE_ALL, backAction(panelVisible = false, controllerVisible = true, noticeVisible = false))
        assertEquals(BackAction.HIDE_ALL, backAction(panelVisible = false, controllerVisible = false, noticeVisible = true))
        assertEquals(BackAction.HIDE_ALL, backAction(panelVisible = true, controllerVisible = true, noticeVisible = true))
    }

    @Test
    fun backFinishesWhenNothingIsVisible() {
        assertEquals(BackAction.FINISH, backAction(panelVisible = false, controllerVisible = false, noticeVisible = false))
    }

    @Test
    fun remainingTimeIsNegativeHoursMinutesSeconds() {
        assertEquals("-1:45:54", remainingTime(positionMs = 973_000, durationMs = 7_327_000))
    }

    @Test
    fun remainingTimeUnderAnHourHasNoHours() {
        assertEquals("-2:05", remainingTime(positionMs = 55_000, durationMs = 180_000))
    }

    @Test
    fun remainingTimeIsBlankWithoutDuration() {
        assertEquals("", remainingTime(positionMs = 1_000, durationMs = -9_223_372_036_854_775_807L))
    }

    private val label = { season: Int, number: Int -> "S$season E$number" }

    @Test
    fun episodeLineJoinsLabelAndName() {
        assertEquals("S2 E5 \u00b7 Name", episodeLine(season = 2, number = 5, name = "Name", label = label))
    }

    @Test
    fun episodeLineWithoutNameIsLabelOnly() {
        assertEquals("S2 E5", episodeLine(season = 2, number = 5, name = " ", label = label))
    }

    @Test
    fun trackButtonShowsDashWhileTracksUnknown() {
        assertEquals("\u2014", trackButtonLabel(false, off))
        assertEquals("\u2014", trackButtonLabel(false, auto))
        assertEquals("\u2014", trackButtonLabel(false, ""))
    }

    @Test
    fun trackButtonShowsLabelOnceTracksKnown() {
        assertEquals("RUS 5.1", trackButtonLabel(true, "RUS 5.1"))
        assertEquals("\u2014", trackButtonLabel(true, ""))
    }

    @Test
    fun loaderRunsOnlyWhileBufferingAndStarted() {
        val buffering = androidx.media3.common.Player.STATE_BUFFERING
        assertEquals(true, loaderRuns(buffering, true, false))
        assertEquals(false, loaderRuns(buffering, false, false))
        assertEquals(false, loaderRuns(buffering, true, true))
        assertEquals(false, loaderRuns(androidx.media3.common.Player.STATE_READY, true, false))
        assertEquals(false, loaderRuns(androidx.media3.common.Player.STATE_IDLE, true, false))
    }

    @Test
    fun loaderShowsTheCanBeforeTheFirstPictureAndTheRingAfterTheDelay() {
        class Step(val name: String, val buffering: Boolean, val started: Boolean, val face: LoaderFace, val delayOver: Boolean = false)
        val steps = listOf(
            Step("start", true, false, LoaderFace.CAN),
            Step("request repeated", true, false, LoaderFace.CAN),
            Step("first picture", false, true, LoaderFace.NONE),
            Step("stall", true, true, LoaderFace.RING_PENDING),
            Step("stall of 300 ms", true, true, LoaderFace.RING, delayOver = true),
            Step("stall over", false, true, LoaderFace.NONE),
            Step("short wait", true, true, LoaderFace.RING_PENDING),
            Step("short wait over", false, true, LoaderFace.NONE),
            Step("seek", true, true, LoaderFace.RING_PENDING),
            Step("another seek before the ring", true, true, LoaderFace.RING_PENDING),
            Step("ring due", true, true, LoaderFace.RING, delayOver = true),
            Step("another seek under the ring", true, true, LoaderFace.RING),
            Step("next media", true, false, LoaderFace.CAN),
            Step("picture before the request ends", true, true, LoaderFace.RING_PENDING),
            Step("picture", false, true, LoaderFace.NONE),
        )
        var face = LoaderFace.NONE
        val actual = steps.map {
            face = loaderStep(it.buffering, face, it.started, it.delayOver)
            "${it.name}: $face"
        }
        assertEquals(steps.map { "${it.name}: ${it.face}" }, actual)
    }

    @Test
    fun remainingTimeLabelIsPlaceholderWithoutDuration() {
        assertEquals("--:--", remainingTimeLabel(0, -1))
        assertEquals("-0:10", remainingTimeLabel(50_000, 60_000))
    }

    @Test
    fun episodeLineIsNullForFilm() {
        assertNull(episodeLine(season = null, number = null, name = "Film", label = label))
    }
}
