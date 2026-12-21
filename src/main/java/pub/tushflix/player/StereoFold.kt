package pub.tushflix.player

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max

/**
 * Fold of 3 to 8 interleaved channels to stereo (spec W4.7.12): front 1.0, center 1.0, back and
 * side 0.6, LFE 0.2, no division. Channel order is the WAVE order of the Android output masks:
 * 3 = FL FR FC, 4 = FL FR BL BR, 5 = FL FR FC BL BR, 6 = FL FR FC LFE BL BR, 7 = 5.1 + BC,
 * 8 = 5.1 + SL SR.
 */
internal class StereoFold(private val channels: Int) {

    private val left = FloatArray(channels)
    private val right = FloatArray(channels)

    init {
        require(channels in MIN_CHANNELS..MAX_CHANNELS) { "unsupported channel count $channels" }
        LAYOUTS[channels - MIN_CHANNELS].forEachIndexed { index, speaker ->
            left[index] = speaker.left
            right[index] = speaker.right
        }
    }

    /** Folds [frames] interleaved frames of [input] into interleaved stereo [output]. */
    fun mix(input: FloatArray, frames: Int, output: FloatArray) {
        if (channels == SURROUND_51) mix51(input, frames, output) else mixAny(input, frames, output)
    }

    // 5.1 is the common case: unrolled, the terms with gain 0 are left out.
    private fun mix51(input: FloatArray, frames: Int, output: FloatArray) {
        val frontLeft = left[0]
        val frontRight = right[1]
        val centerLeft = left[2]
        val centerRight = right[2]
        val lfeLeft = left[3]
        val lfeRight = right[3]
        val backLeft = left[4]
        val backRight = right[5]
        var at = 0
        var out = 0
        repeat(frames) {
            val center = input[at + 2]
            val lfe = input[at + 3]
            output[out] = 0f + input[at] * frontLeft + center * centerLeft + lfe * lfeLeft + input[at + 4] * backLeft
            output[out + 1] =
                0f + input[at + 1] * frontRight + center * centerRight + lfe * lfeRight + input[at + 5] * backRight
            at += SURROUND_51
            out += 2
        }
    }

    private fun mixAny(input: FloatArray, frames: Int, output: FloatArray) {
        var at = 0
        for (frame in 0 until frames) {
            var sumLeft = 0f
            var sumRight = 0f
            for (channel in 0 until channels) {
                sumLeft += input[at] * left[channel]
                sumRight += input[at] * right[channel]
                at++
            }
            output[frame * 2] = sumLeft
            output[frame * 2 + 1] = sumRight
        }
    }

    private enum class Speaker(val left: Float, val right: Float) {
        FL(1f, 0f),
        FR(0f, 1f),
        FC(1f, 1f),
        LFE(0.2f, 0.2f),
        BL(0.6f, 0f),
        BR(0f, 0.6f),
        // One rear speaker is split over both sides at equal power.
        BC(0.424f, 0.424f),
        SL(0.6f, 0f),
        SR(0f, 0.6f),
    }

    companion object {
        const val MIN_CHANNELS = 3
        const val MAX_CHANNELS = 8
        private const val SURROUND_51 = 6

        private val LAYOUTS: List<List<Speaker>> = with(Speaker.entries.associateBy { it.name }) {
            listOf(
                "FL FR FC",
                "FL FR BL BR",
                "FL FR FC BL BR",
                "FL FR FC LFE BL BR",
                "FL FR FC LFE BL BR BC",
                "FL FR FC LFE BL BR SL SR",
            ).map { layout -> layout.split(' ').map { getValue(it) } }
        }
    }
}

/**
 * Stereo peak limiter: one gain for both sides, never above [CEILING].
 *
 * The gain that a frame needs is held over a window of [LOOK_AHEAD_MS] (sliding minimum), recovers
 * with [RELEASE_MS], and is averaged over the same window. The average turns a step down into a
 * ramp that ends on the peak, so the output is delayed by [delayFrames] and is never clipped.
 * A signal below the ceiling keeps gain 1.
 */
internal class LookAheadLimiter(sampleRate: Int) {

    private val window = max(2, sampleRate * LOOK_AHEAD_MS / 1000)
    private val recovery = 1.0 - exp(-1000.0 / (RELEASE_MS * sampleRate))

    val delayFrames: Int = window - 1

    // Interleaved stereo ring; slot = frames % window.
    private val delayed = FloatArray(window * 2)
    private val silence = FloatArray(delayFrames * 2)
    private val gains = DoubleArray(window)
    // Monotonic queue of the sliding minimum: values grow from head to tail.
    private val minValues = DoubleArray(window)
    private val minFrames = LongArray(window)
    private var minHead = 0
    private var minSize = 0
    private var frames = 0L
    private var slot = 0
    private var released = 1.0
    private var gainSum = 0.0
    // Gains in the window that are not 1.
    private var reduced = 0

    init {
        reset()
    }

    fun reset() {
        delayed.fill(0f)
        gains.fill(1.0)
        gainSum = window.toDouble()
        reduced = 0
        minHead = 0
        minSize = 0
        frames = 0L
        slot = 0
        released = 1.0
    }

    /**
     * Takes [count] interleaved stereo frames and writes the frames that are [delayFrames] older.
     * Returns how many were written: fewer than [count] only at the start of a stream.
     */
    fun process(input: FloatArray, count: Int, output: FloatArray): Int =
        if (reduced == 0 && released == 1.0 && isQuiet(input, count)) delay(input, count, output)
        else limit(input, count, output)

    /** Ends the stream: writes the [delayFrames] frames still held, then resets. */
    fun drain(output: FloatArray): Int {
        val written = process(silence, delayFrames, output)
        reset()
        return written
    }

    private fun isQuiet(input: FloatArray, count: Int): Boolean {
        for (index in 0 until count * 2) {
            val sample = input[index]
            if (sample > CEILING || sample < -CEILING) return false
        }
        return true
    }

    /**
     * Idle limiter and a block under the ceiling: every gain stays 1, so only the delay line moves.
     * [gains] and [gainSum] keep their values, and an empty queue acts like a queue of ones.
     */
    private fun delay(input: FloatArray, count: Int, output: FloatArray): Int {
        val first = max(0L, frames - delayFrames)
        val end = frames + count - delayFrames
        val written = max(0L, end - first).toInt()
        if (written > 0) {
            val held = (minOf(end, frames) - first).toInt()
            if (held > 0) {
                var from = slot - (frames - first).toInt()
                if (from < 0) from += window
                val beforeWrap = minOf(held, window - from)
                System.arraycopy(delayed, from * 2, output, 0, beforeWrap * 2)
                System.arraycopy(delayed, 0, output, beforeWrap * 2, (held - beforeWrap) * 2)
            }
            System.arraycopy(input, 0, output, held * 2, (written - held) * 2)
        }
        val kept = minOf(count, window)
        val to = (slot + count - kept) % window
        val beforeWrap = minOf(kept, window - to)
        System.arraycopy(input, (count - kept) * 2, delayed, to * 2, beforeWrap * 2)
        System.arraycopy(input, (count - kept + beforeWrap) * 2, delayed, 0, (kept - beforeWrap) * 2)
        slot = (slot + count) % window
        frames += count
        minHead = 0
        minSize = 0
        return written
    }

    private fun limit(input: FloatArray, count: Int, output: FloatArray): Int {
        var written = 0
        for (index in 0 until count) {
            val left = input[index * 2]
            val right = input[index * 2 + 1]
            delayed[slot * 2] = left
            delayed[slot * 2 + 1] = right

            val peak = max(abs(left), abs(right))
            val needed = if (peak > CEILING) CEILING.toDouble() / peak else 1.0
            if (minSize > 0 && minFrames[minHead] <= frames - window) {
                if (++minHead == window) minHead = 0
                minSize--
            }
            while (minSize > 0 && minValues[queueIndex(minSize - 1)] >= needed) minSize--
            val tail = queueIndex(minSize)
            minValues[tail] = needed
            minFrames[tail] = frames
            minSize++

            var recovered = released + (1.0 - released) * recovery
            if (recovered > UNITY_SNAP) recovered = 1.0
            released = minOf(minValues[minHead], recovered)
            val leaving = gains[slot]
            if (leaving != 1.0) reduced--
            if (released != 1.0) reduced++
            gainSum += released - leaving
            gains[slot] = released

            frames++
            // The oldest frame of the window sits in the slot after the newest.
            if (++slot == window) slot = 0
            if (frames > delayFrames) {
                val gain = minOf(1.0, gainSum / window).toFloat()
                output[written * 2] = delayed[slot * 2] * gain
                output[written * 2 + 1] = delayed[slot * 2 + 1] * gain
                written++
            }
        }
        return written
    }

    private fun queueIndex(offset: Int): Int {
        val index = minHead + offset
        return if (index >= window) index - window else index
    }

    companion object {
        /** -1 dBFS, rounded down so that 16-bit rounding stays below it. */
        const val CEILING = 0.891f
        private const val LOOK_AHEAD_MS = 5
        private const val RELEASE_MS = 120
        private const val UNITY_SNAP = 0.99999
    }
}
