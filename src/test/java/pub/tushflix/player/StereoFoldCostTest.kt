package pub.tushflix.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The block processing of the fold: same bits as frame by frame, and its cost. */
class StereoFoldCostTest {

    private val rate = 48_000
    private val frames = 420_000

    // Bursts over the ceiling: at the stream start, on borders of 240, 1024 and 4096 frames,
    // one frame and a run inside a block, and into the drain. The gaps let the release finish.
    private val bursts = listOf(0..9, 92_160..96_255, 180_000..180_000, 261_120..262_119, 340_123..343_000, 419_900..419_999)

    private fun signal(): ShortArray {
        val random = Random(7)
        val samples = ShortArray(frames * 6) { random.nextInt(-4_000, 4_000).toShort() }
        bursts.forEach { burst ->
            for (index in burst.first * 6 until (burst.last + 1) * 6) {
                samples[index] = random.nextInt(-32_768, 32_768).toShort()
            }
        }
        return samples
    }

    private fun processor(encoding: Int, log: (String) -> Unit = {}): StereoFoldProcessor {
        val processor = StereoFoldProcessor(shouldFold = { true }, log = log)
        processor.configure(AudioFormat(rate, 6, encoding))
        processor.flush()
        return processor
    }

    private fun buffer(bytes: Int): ByteBuffer = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder())

    /** Raw bits of the stereo output for [samples] fed in buffers of [block] frames. */
    private fun run(samples: ShortArray, encoding: Int, block: Int): IntArray {
        val float = encoding == C.ENCODING_PCM_FLOAT
        val processor = processor(encoding)
        val input = buffer(block * 6 * 4)
        val output = IntArray(samples.size / 3)
        var written = 0
        fun read() {
            val chunk = processor.output
            while (chunk.hasRemaining()) output[written++] = if (float) chunk.int else chunk.short.toInt()
        }
        var at = 0
        while (at < samples.size) {
            val count = minOf(block * 6, samples.size - at)
            input.clear()
            for (index in at until at + count) {
                if (float) input.putFloat(samples[index] / 32768f) else input.putShort(samples[index])
            }
            input.flip()
            processor.queueInput(input)
            read()
            at += count
        }
        processor.queueEndOfStream()
        while (!processor.isEnded) read()
        assertEquals(output.size, written)
        return output
    }

    @Test(timeout = 30_000)
    fun blocksGiveTheSameBitsAsFrameByFrame() {
        val samples = signal()
        val reference = Reference(rate)
        val mixed = FloatArray(frames * 2)
        var written = 0
        var burstsFromIdle = 0
        fun emit() {
            mixed[written++] = reference.outputLeft
            mixed[written++] = reference.outputRight
        }
        for (frame in 0 until frames) {
            if (bursts.any { it.first == frame } && reference.isIdle) burstsFromIdle++
            val f = FloatArray(6) { samples[frame * 6 + it] / 32768f }
            val left = 0f + f[0] * 1f + f[1] * 0f + f[2] * 1f + f[3] * 0.2f + f[4] * 0.6f + f[5] * 0f
            val right = 0f + f[0] * 0f + f[1] * 1f + f[2] * 1f + f[3] * 0.2f + f[4] * 0f + f[5] * 0.6f
            if (reference.push(left, right)) emit()
        }
        repeat(reference.delayFrames) { if (reference.push(0f, 0f)) emit() }
        assertEquals(frames * 2, written)
        // The signal must leave limiting before each burst, or the fast path is not exercised.
        assertEquals(bursts.size, burstsFromIdle)

        val floats = IntArray(mixed.size) { mixed[it].toRawBits() }
        val shorts = IntArray(mixed.size) { (mixed[it] * 32768f).roundToInt().toShort().toInt() }
        for (block in listOf(1, 239, 240, 1024, 4096)) {
            assertArrayEquals("float, block $block", floats, run(samples, C.ENCODING_PCM_FLOAT, block))
            assertArrayEquals("16 bit, block $block", shorts, run(samples, C.ENCODING_PCM_16BIT, block))
        }
    }

    private fun millisForAMinute(amplitude: Int): Long {
        val processor = processor(C.ENCODING_PCM_16BIT)
        val input = buffer(1024 * 6 * 2)
        repeat(1024 * 6) { input.putShort((amplitude * sin(it / 6 * 0.05)).toInt().toShort()) }
        fun minute() {
            repeat(60 * rate / 1024) {
                input.position(0).limit(input.capacity())
                processor.queueInput(input)
                processor.output
            }
        }
        repeat(3) { minute() }
        // The best of 5: other builds on the machine slow down a single run.
        return (1..5).minOf {
            val started = System.nanoTime()
            minute()
            (System.nanoTime() - started) / 1_000_000
        }
    }

    @Test(timeout = 30_000)
    fun aMinuteOf51IsCheap() {
        val quiet = millisForAMinute(amplitude = 5_000)
        val limited = millisForAMinute(amplitude = 20_000)
        println("fold of 60 s 5.1: quiet $quiet ms, limiting $limited ms")
        assertTrue("quiet $quiet ms", quiet < 4 * 25)
        assertTrue("limiting $limited ms", limited < 4 * 80)
    }

    @Test
    fun costIsLoggedEvery30SecondsAndAtReset() {
        val lines = mutableListOf<String>()
        val processor = processor(C.ENCODING_PCM_16BIT) { lines.add(it) }
        val input = buffer(rate * 6 * 2)
        repeat(31) {
            input.clear()
            processor.queueInput(input)
            processor.output
        }
        processor.reset()

        val cost = lines.filter { it.startsWith("audio: fold cost ") }
        assertEquals(2, cost.size)
        assertTrue(cost[0], cost[0].matches(Regex("audio: fold cost \\d+ us per s \\(\\d+\\.\\d\\d % of a core\\)")))
    }

    /** The limiter as it was before block processing: one frame at a time. */
    private class Reference(sampleRate: Int) {
        private val window = max(2, sampleRate * 5 / 1000)
        private val recovery = 1.0 - exp(-1000.0 / (120 * sampleRate))
        val delayFrames = window - 1
        private val delayedLeft = FloatArray(window)
        private val delayedRight = FloatArray(window)
        private val gains = DoubleArray(window) { 1.0 }
        private val minValues = DoubleArray(window)
        private val minFrames = LongArray(window)
        private var minHead = 0
        private var minSize = 0
        private var frames = 0L
        private var released = 1.0
        private var gainSum = window.toDouble()
        var outputLeft = 0f
        var outputRight = 0f
        val isIdle: Boolean get() = released == 1.0 && gains.all { it == 1.0 }

        fun push(left: Float, right: Float): Boolean {
            val slot = (frames % window).toInt()
            delayedLeft[slot] = left
            delayedRight[slot] = right
            val peak = max(abs(left), abs(right))
            val needed = if (peak > 0.891f) 0.891f.toDouble() / peak else 1.0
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
            if (recovered > 0.99999) recovered = 1.0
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
    }
}
