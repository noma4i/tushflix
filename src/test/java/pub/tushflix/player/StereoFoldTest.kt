package pub.tushflix.player

import android.media.AudioDeviceInfo
import android.media.AudioFormat.CHANNEL_OUT_7POINT1_SURROUND
import android.media.AudioFormat.CHANNEL_OUT_MONO
import android.media.AudioFormat.CHANNEL_OUT_STEREO
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StereoFoldTest {

    private val rate = 48_000

    private fun processor(channels: Int, encoding: Int = C.ENCODING_PCM_FLOAT, fold: Boolean = true): StereoFoldProcessor {
        val processor = StereoFoldProcessor(shouldFold = { fold }, log = {})
        processor.configure(AudioFormat(rate, channels, encoding))
        processor.flush()
        return processor
    }

    private fun buffer(bytes: Int): ByteBuffer = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder())

    private fun floats(samples: FloatArray): ByteBuffer {
        val input = buffer(samples.size * 4)
        samples.forEach { input.putFloat(it) }
        input.flip()
        return input
    }

    private fun MutableList<Float>.drain(output: ByteBuffer) {
        while (output.hasRemaining()) add(output.float)
    }

    /** Feeds [samples] in buffers of 1024 frames, ends the stream, returns the interleaved stereo. */
    private fun run(processor: StereoFoldProcessor, channels: Int, samples: FloatArray): FloatArray {
        val output = mutableListOf<Float>()
        samples.toList().chunked(1024 * channels).forEach {
            processor.queueInput(floats(it.toFloatArray()))
            output.drain(processor.output)
        }
        processor.queueEndOfStream()
        while (!processor.isEnded) output.drain(processor.output)
        return output.toFloatArray()
    }

    private fun assertChannel(channels: Int, channel: Int, value: Float, left: Float, right: Float) {
        val samples = FloatArray(channels * 1000) { if (it % channels == channel) value else 0f }
        val output = run(processor(channels), channels, samples)
        assertEquals(2000, output.size)
        assertEquals("left of $channels/$channel", left, output[1000], 1e-6f)
        assertEquals("right of $channels/$channel", right, output[1001], 1e-6f)
    }

    @Test
    fun gainsOf51() {
        assertChannel(6, 0, 0.8f, 0.8f, 0f)
        assertChannel(6, 1, 0.8f, 0f, 0.8f)
        assertChannel(6, 2, 0.5f, 0.5f, 0.5f)
        assertChannel(6, 3, 0.5f, 0.1f, 0.1f)
        assertChannel(6, 4, 0.5f, 0.3f, 0f)
        assertChannel(6, 5, 0.5f, 0f, 0.3f)
    }

    @Test
    fun frontAtFullScaleIsHeldAtTheCeiling() {
        assertChannel(6, 0, 1f, LookAheadLimiter.CEILING, 0f)
    }

    @Test
    fun sidesOf71AndBackOfQuad() {
        assertChannel(8, 6, 0.5f, 0.3f, 0f)
        assertChannel(8, 7, 0.5f, 0f, 0.3f)
        assertChannel(4, 2, 0.5f, 0.3f, 0f)
        assertChannel(5, 4, 0.5f, 0f, 0.3f)
    }

    @Test
    fun fullScaleOnAllChannelsStaysUnderTheCeilingWithoutJumps() {
        // Quiet lead, then full scale in all channels, then quiet again.
        val tone = FloatArray(rate) {
            val level = if (it in rate / 4 until rate / 2) 1f else 0.05f
            level * sin(2 * Math.PI * 200 * it / rate).toFloat()
        }
        val output = run(processor(6), 6, FloatArray(rate * 6) { tone[it / 6] })

        assertEquals(rate * 2, output.size)
        var inputStep = 0f
        var outputStep = 0f
        for (i in 1 until rate) {
            // Mix of one side: front 1 + center 1 + LFE 0.2 + back 0.6.
            inputStep = max(inputStep, abs(tone[i] - tone[i - 1]) * 2.8f)
            outputStep = max(outputStep, abs(output[i * 2] - output[i * 2 - 2]))
        }
        val ceiling = 10f.pow(-1f / 20)
        assertTrue(output.all { abs(it) <= ceiling })
        assertTrue("$outputStep > $inputStep", outputStep <= inputStep)
    }

    @Test
    fun quietSignalIsNotRaised() {
        val output = run(processor(6), 6, FloatArray(6 * 4800) { if (it % 6 == 0) 0.01f else 0f })
        assertTrue((0 until 4800).all { output[it * 2] == 0.01f })
    }

    @Test
    fun pcm16KeepsItsEncodingAndFrameCount() {
        val processor = processor(6, C.ENCODING_PCM_16BIT)
        val input = buffer(6 * 2 * 1000)
        repeat(6000) { input.putShort(if (it % 6 == 2) 16384 else 0) }
        input.flip()
        val output = mutableListOf<Short>()
        fun read(chunk: ByteBuffer) {
            while (chunk.hasRemaining()) output.add(chunk.short)
        }

        processor.queueInput(input)
        read(processor.output)
        processor.queueEndOfStream()
        while (!processor.isEnded) read(processor.output)

        assertEquals(2000, output.size)
        assertTrue(output.all { it == 16384.toShort() })
    }

    @Test
    fun stereoMonoAndSurroundOutputAreInactive() {
        assertFalse(processor(2).isActive)
        assertFalse(processor(1).isActive)
        assertFalse(processor(6, fold = false).isActive)
        assertTrue(processor(6).isActive)
    }

    @Test
    fun flushDropsOldSamples() {
        val processor = processor(6)
        processor.queueInput(floats(FloatArray(6 * 1000) { 0.3f }))
        processor.output
        processor.flush()

        val output = run(processor, 6, FloatArray(6 * 1000))

        assertEquals(2000, output.size)
        assertTrue(output.all { it == 0f })
    }

    @Test
    fun streamShorterThanTheLookAheadKeepsItsFrames() {
        assertEquals(20, run(processor(6), 6, FloatArray(6 * 10) { 0.1f }).size)
    }

    @Test
    fun foldRuleFollowsThePcmMasksOfTheOutput() {
        // BRAVIA on HDMI ARC: PCM mono and stereo only.
        assertTrue(foldForPcmMasks(listOf(CHANNEL_OUT_MONO, CHANNEL_OUT_STEREO)))
        assertFalse(foldForPcmMasks(listOf(CHANNEL_OUT_STEREO, CHANNEL_OUT_7POINT1_SURROUND)))
        assertTrue(foldForPcmMasks(emptyList()))
    }

    @Test
    fun hdmiArcWinsOverTheBuiltInSpeaker() {
        val types = listOf(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_HDMI_ARC)
        assertEquals(1, mediaOutputIndex(types))
        assertEquals(-1, mediaOutputIndex(emptyList()))
    }

    @Test(timeout = 10_000)
    fun aMinuteOf51FoldsUnderASecond() {
        val processor = processor(6, C.ENCODING_PCM_16BIT)
        val input = buffer(1024 * 6 * 2)
        repeat(1024 * 6) { input.putShort((20_000 * sin(it * 0.01)).toInt().toShort()) }
        val started = System.nanoTime()
        repeat(60 * rate / 1024) {
            input.position(0).limit(input.capacity())
            processor.queueInput(input)
            processor.output
        }
        val millis = (System.nanoTime() - started) / 1_000_000
        println("fold of 60 s 5.1: $millis ms")
        assertTrue("$millis ms", millis < 1000)
    }
}
