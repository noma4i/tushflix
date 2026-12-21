package pub.tushflix.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Folds decoded multichannel PCM to stereo in the app (spec W4.7.12). Active for 3 to 8 channels
 * when [shouldFold] says so at configure time; otherwise the sink skips it.
 */
@OptIn(UnstableApi::class)
internal class StereoFoldProcessor(
    private val shouldFold: () -> Boolean,
    private val log: (String) -> Unit,
) : BaseAudioProcessor() {

    private class Engine(val channels: Int, val sampleRate: Int) {
        val fold = StereoFold(channels)
        val limiter = LookAheadLimiter(sampleRate)
        val samples = FloatArray(BLOCK_FRAMES * channels)
        val mixed = FloatArray(BLOCK_FRAMES * 2)
        val limited = FloatArray(max(BLOCK_FRAMES, limiter.delayFrames) * 2)

        // Own buffers with permanent views: bulk reads and writes without an object per buffer.
        val input = direct(BLOCK_FRAMES * channels * Float.SIZE_BYTES)
        val inputShorts: ShortBuffer = input.asShortBuffer()
        val inputFloats: FloatBuffer = input.asFloatBuffer()
        val shorts = ShortArray(BLOCK_FRAMES * channels)
        val output = direct(limited.size * Float.SIZE_BYTES)
        val outputShorts: ShortBuffer = output.asShortBuffer()
        val outputFloats: FloatBuffer = output.asFloatBuffer()
        val folded = ShortArray(limited.size)
    }

    private var engine: Engine? = null
    private var costNanos = 0L
    private var costAudioNanos = 0L
    // The drained look-ahead has its own buffer: the sink may still read the last output buffer.
    private var tail: ByteBuffer = AudioProcessor.EMPTY_BUFFER
    private var tailPending = false

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        val encoding = inputAudioFormat.encoding
        if (encoding != C.ENCODING_PCM_16BIT && encoding != C.ENCODING_PCM_FLOAT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        val channels = inputAudioFormat.channelCount
        val fold = channels in StereoFold.MIN_CHANNELS..StereoFold.MAX_CHANNELS && shouldFold()
        log("audio: in $channels ch -> out ${if (fold) 2 else channels} ch, fold=$fold")
        return if (fold) AudioFormat(inputAudioFormat.sampleRate, 2, encoding) else AudioFormat.NOT_SET
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val current = engine ?: return
        val frames = inputBuffer.remaining() / inputAudioFormat.bytesPerFrame
        if (frames == 0) return
        val started = System.nanoTime()
        val output = replaceOutputBuffer(frames * outputAudioFormat.bytesPerFrame)
        val float = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        var left = frames
        while (left > 0) {
            val count = minOf(left, BLOCK_FRAMES)
            read(inputBuffer, current, count, float)
            current.fold.mix(current.samples, count, current.mixed)
            write(output, current, current.limiter.process(current.mixed, count, current.limited), float)
            left -= count
        }
        output.flip()
        costNanos += System.nanoTime() - started
        costAudioNanos += frames * NANOS_PER_SECOND / inputAudioFormat.sampleRate
        if (costAudioNanos >= COST_LOG_PERIOD_NANOS) logCost()
    }

    override fun getOutput(): ByteBuffer {
        val output = super.getOutput()
        if (output.hasRemaining() || !tailPending) return output
        tailPending = false
        return tail
    }

    override fun isEnded(): Boolean = !tailPending && super.isEnded()

    override fun onQueueEndOfStream() {
        val current = engine ?: return
        val float = outputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        tail.clear()
        write(tail, current, current.limiter.drain(current.limited), float)
        tail.flip()
        tailPending = tail.hasRemaining()
    }

    override fun onFlush() {
        tailPending = false
        if (!isActive) return
        val channels = inputAudioFormat.channelCount
        val sampleRate = inputAudioFormat.sampleRate
        val current = engine?.takeIf { it.channels == channels && it.sampleRate == sampleRate }
            ?: Engine(channels, sampleRate).also { engine = it }
        current.limiter.reset()
        val tailBytes = current.limiter.delayFrames * outputAudioFormat.bytesPerFrame
        if (tail.capacity() < tailBytes) {
            tail = ByteBuffer.allocateDirect(tailBytes).order(ByteOrder.nativeOrder())
        }
    }

    override fun onReset() {
        if (costAudioNanos > 0) logCost()
        engine = null
        tail = AudioProcessor.EMPTY_BUFFER
        tailPending = false
    }

    /** Moves [frames] frames of [source] into [Engine.samples]. */
    private fun read(source: ByteBuffer, engine: Engine, frames: Int, float: Boolean) {
        val count = frames * engine.channels
        val limit = source.limit()
        source.limit(source.position() + count * if (float) Float.SIZE_BYTES else Short.SIZE_BYTES)
        engine.input.clear()
        engine.input.put(source)
        source.limit(limit)
        if (float) {
            engine.inputFloats.position(0)
            engine.inputFloats.get(engine.samples, 0, count)
        } else {
            engine.inputShorts.position(0)
            engine.inputShorts.get(engine.shorts, 0, count)
            for (index in 0 until count) engine.samples[index] = engine.shorts[index] * PCM_16_STEP
        }
    }

    /** Appends [frames] stereo frames of [Engine.limited] to [target]. */
    private fun write(target: ByteBuffer, engine: Engine, frames: Int, float: Boolean) {
        val count = frames * 2
        if (float) {
            engine.outputFloats.position(0)
            engine.outputFloats.put(engine.limited, 0, count)
        } else {
            for (index in 0 until count) {
                engine.folded[index] = (engine.limited[index] * PCM_16_SCALE).roundToInt().toShort()
            }
            engine.outputShorts.position(0)
            engine.outputShorts.put(engine.folded, 0, count)
        }
        engine.output.position(0).limit(count * if (float) Float.SIZE_BYTES else Short.SIZE_BYTES)
        target.put(engine.output)
    }

    private fun logCost() {
        val perSecond = costNanos / 1_000.0 / (costAudioNanos.toDouble() / NANOS_PER_SECOND)
        log(String.format(Locale.US, "audio: fold cost %.0f us per s (%.2f %% of a core)", perSecond, perSecond / 10_000))
        costNanos = 0
        costAudioNanos = 0
    }

    private companion object {
        const val BLOCK_FRAMES = 1024
        const val PCM_16_SCALE = 32768f
        const val PCM_16_STEP = 1f / PCM_16_SCALE
        const val NANOS_PER_SECOND = 1_000_000_000L
        const val COST_LOG_PERIOD_NANOS = 30 * NANOS_PER_SECOND

        fun direct(bytes: Int): ByteBuffer = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder())
    }
}
