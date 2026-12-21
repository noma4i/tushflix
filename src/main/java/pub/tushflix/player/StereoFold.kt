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

    fun left(frame: FloatArray): Float = mix(frame, left)

    fun right(frame: FloatArray): Float = mix(frame, right)

    private fun mix(frame: FloatArray, gains: FloatArray): Float {
        var sum = 0f
        for (channel in 0 until channels) sum += frame[channel] * gains[channel]
        return sum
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

    private val delayedLeft = FloatArray(window)
    private val delayedRight = FloatArray(window)
    private val gains = DoubleArray(window)
    // Monotonic queue of the sliding minimum: values grow from head to tail.
    private val minValues = DoubleArray(window)
    private val minFrames = LongArray(window)
    private var minHead = 0
    private var minSize = 0
    private var frames = 0L
    private var released = 1.0
    private var gainSum = 0.0

    var outputLeft = 0f
        private set
    var outputRight = 0f
        private set

    init {
        reset()
    }

    fun reset() {
        delayedLeft.fill(0f)
        delayedRight.fill(0f)
        gains.fill(1.0)
        gainSum = window.toDouble()
        minHead = 0
        minSize = 0
        frames = 0L
        released = 1.0
    }

    /** Takes one frame. True: [outputLeft] and [outputRight] hold the frame [delayFrames] before it. */
    fun push(left: Float, right: Float): Boolean {
        val slot = (frames % window).toInt()
        delayedLeft[slot] = left
        delayedRight[slot] = right

        val peak = max(abs(left), abs(right))
        val needed = if (peak > CEILING) CEILING.toDouble() / peak else 1.0
        if (minSize > 0 && minFrames[minHead] <= frames - window) {
            minHead = (minHead + 1) % window
            minSize--
        }
        while (minSize > 0 && minValues[(minHead + minSize - 1) % window] >= needed) minSize--
        val tail = (minHead + minSize) % window
        minValues[tail] = needed
        minFrames[tail] = frames
        minSize++

        var recovered = released + (1.0 - released) * recovery
        if (recovered > UNITY_SNAP) recovered = 1.0
        released = minOf(minValues[minHead], recovered)
        gainSum += released - gains[slot]
        gains[slot] = released

        frames++
        if (frames <= delayFrames) return false
        val oldest = (frames % window).toInt()
        val gain = minOf(1.0, gainSum / window).toFloat()
        outputLeft = delayedLeft[oldest] * gain
        outputRight = delayedRight[oldest] * gain
        return true
    }

    companion object {
        /** -1 dBFS, rounded down so that 16-bit rounding stays below it. */
        const val CEILING = 0.891f
        private const val LOOK_AHEAD_MS = 5
        private const val RELEASE_MS = 120
        private const val UNITY_SNAP = 0.99999
    }
}
