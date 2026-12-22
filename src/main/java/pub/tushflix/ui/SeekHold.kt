package pub.tushflix.ui

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

internal const val SEEK_FORWARD = 1
internal const val SEEK_BACK = -1

/** A press without a hold commits this long after it; presses inside the window add up. */
internal const val SEEK_COMMIT_DELAY_MS = 700L

private const val HOLD_START_MS = 400L
private const val HOLD_PERIOD_MS = 200L
private const val FASTER_AFTER_MS = 2_000L
private const val FASTEST_AFTER_MS = 5_000L
private const val END_MARGIN_MS = 5_000L

internal enum class SeekState { IDLE, COUNTING, COMMIT }

/** [deltaMs] = [targetMs] minus the position of the first press. COMMIT is returned once per seek. */
internal data class SeekStatus(
    val state: SeekState,
    val deltaMs: Long = 0,
    val targetMs: Long = 0,
    val durationMs: Long = 0,
)

/**
 * Seek with the arrows (W4.7.11): collects presses and holds into one target. A key down for
 * [HOLD_START_MS] is a hold: it adds one step then and one per [HOLD_PERIOD_MS] of [clock] time, whatever
 * the key repeat rate of the remote is. [step] is read at the first press of a seek.
 */
internal class SeekHold(private val clock: () -> Long, private val step: () -> Long) {
    var counting = false
        private set

    private var stepMs = 0L

    private var baseMs = 0L
    private var targetMs = 0L
    private var durationMs = 0L
    private var pressedAtMs = 0L
    private var heldDirection: Int? = null
    private var holdSteps = 0

    /** A key down. IDLE when the duration is unknown: nothing to seek. */
    fun press(direction: Int, positionMs: Long, durationMs: Long): SeekStatus {
        if (!counting) {
            if (durationMs <= 0) return SeekStatus(SeekState.IDLE)
            counting = true
            baseMs = positionMs
            targetMs = positionMs
            this.durationMs = durationMs
            stepMs = step()
        }
        pressedAtMs = clock()
        heldDirection = direction
        holdSteps = 0
        move(direction * stepMs)
        return status(SeekState.COUNTING)
    }

    /** A key repeat of the remote: only the clock counts. */
    fun repeat(): SeekStatus = tick()

    /** A key up: a hold commits at once, a press waits for more presses. */
    fun release(direction: Int): SeekStatus {
        if (!counting || heldDirection != direction) return tick()
        tick()
        heldDirection = null
        return if (holdSteps > 0) commit() else status(SeekState.COUNTING)
    }

    fun tick(): SeekStatus {
        if (!counting) return SeekStatus(SeekState.IDLE)
        val elapsed = clock() - pressedAtMs
        val direction = heldDirection
        if (direction == null) {
            return if (elapsed >= SEEK_COMMIT_DELAY_MS) commit() else status(SeekState.COUNTING)
        }
        while (elapsed >= stepAtMs(holdSteps)) {
            move(direction * holdStepMs(stepAtMs(holdSteps)))
            holdSteps++
        }
        return status(SeekState.COUNTING)
    }

    fun commit(): SeekStatus {
        if (!counting) return SeekStatus(SeekState.IDLE)
        val result = status(SeekState.COMMIT)
        cancel()
        return result
    }

    fun cancel(): SeekStatus {
        counting = false
        heldDirection = null
        holdSteps = 0
        return SeekStatus(SeekState.IDLE)
    }

    /** Time after the key down of the hold step number [index], from 0. */
    private fun stepAtMs(index: Int): Long = HOLD_START_MS + index * HOLD_PERIOD_MS

    private fun holdStepMs(heldMs: Long): Long = when {
        heldMs > FASTEST_AFTER_MS -> stepMs * 4
        heldMs > FASTER_AFTER_MS -> stepMs * 2
        else -> stepMs
    }

    /** Stops at 0 and before the end; a position already past the end limit is not pulled back. */
    private fun move(byMs: Long) {
        val last = maxOf(baseMs, durationMs - END_MARGIN_MS)
        targetMs = (targetMs + byMs).coerceIn(0L, last)
    }

    private fun status(state: SeekState) = SeekStatus(state, targetMs - baseMs, targetMs, durationMs)
}

/** The forms of one unit for [russianPlural], each a format with the number. */
internal class PluralForms(val one: String, val few: String, val many: String)

/** The words of the seek strip, from the string resources. */
internal class SeekWords(
    val forwardBy: String,
    val backBy: String,
    val minutes: PluralForms,
    val seconds: PluralForms,
    val shortHours: String,
    val shortMinutes: String,
    val shortSeconds: String,
)

/** The text above the knob: whole minutes or seconds in full words, a mixed value or from one hour short. */
internal fun seekStepText(deltaMs: Long, words: SeekWords): String {
    val total = abs(deltaMs) / 1000
    val amount = when {
        total < 60 -> fullWords(total.toInt(), words.seconds)
        total < 3600 && total % 60 == 0L -> fullWords((total / 60).toInt(), words.minutes)
        else -> shortTime(total, words)
    }
    return format(if (deltaMs < 0) words.backBy else words.forwardBy, amount)
}

/** The target, counted from the start: hours, minutes and seconds in short units. */
internal fun seekFromStartText(targetMs: Long, words: SeekWords): String =
    shortTime(targetMs.coerceAtLeast(0) / 1000, words)

/** Rounded down to minutes; under one minute in seconds. */
internal fun seekRemainingText(remainingMs: Long, words: SeekWords): String {
    val total = remainingMs.coerceAtLeast(0) / 1000
    return shortTime(if (total < 60) total else total - total % 60, words)
}

internal fun seekFraction(positionMs: Long, durationMs: Long): Float =
    if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

/**
 * Left x of the text above the knob: centered on the knob, kept inside [inset] on both sides. The line of
 * the bar is [linePad] further in than [inset].
 */
internal fun seekLabelX(fraction: Float, textWidth: Int, stripWidth: Int, inset: Int, linePad: Int): Int {
    val start = inset + linePad
    val knob = start + (stripWidth - 2 * start) * fraction
    val last = maxOf(inset, stripWidth - inset - textWidth)
    return (knob - textWidth / 2f).roundToInt().coerceIn(inset, last)
}

private fun fullWords(count: Int, forms: PluralForms): String =
    format(russianPlural(count, forms.one, forms.few, forms.many), count)

/** Hours, minutes and seconds with the zero parts left out; 0 is zero seconds. */
private fun shortTime(totalSeconds: Long, words: SeekWords): String {
    val parts = listOf(
        totalSeconds / 3600 to words.shortHours,
        totalSeconds % 3600 / 60 to words.shortMinutes,
        totalSeconds % 60 to words.shortSeconds,
    ).filter { it.first > 0 }
    if (parts.isEmpty()) return format(words.shortSeconds, 0)
    return parts.joinToString(" ") { (value, unit) -> format(unit, value) }
}

private fun format(pattern: String, value: Any): String = String.format(Locale.ROOT, pattern, value)
