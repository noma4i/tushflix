package pub.tushflix.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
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
        val frame = FloatArray(channels)
    }

    private var engine: Engine? = null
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
        val output = replaceOutputBuffer(frames * outputAudioFormat.bytesPerFrame)
        val float = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        val frame = current.frame
        repeat(frames) {
            for (channel in frame.indices) {
                frame[channel] = if (float) inputBuffer.float else inputBuffer.short / PCM_16_SCALE
            }
            if (current.limiter.push(current.fold.left(frame), current.fold.right(frame))) {
                write(output, current.limiter, float)
            }
        }
        output.flip()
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
        repeat(current.limiter.delayFrames) {
            if (current.limiter.push(0f, 0f)) write(tail, current.limiter, float)
        }
        tail.flip()
        tailPending = tail.hasRemaining()
        current.limiter.reset()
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
        engine = null
        tail = AudioProcessor.EMPTY_BUFFER
        tailPending = false
    }

    private fun write(output: ByteBuffer, limiter: LookAheadLimiter, float: Boolean) {
        if (float) {
            output.putFloat(limiter.outputLeft).putFloat(limiter.outputRight)
        } else {
            output.putShort(pcm16(limiter.outputLeft)).putShort(pcm16(limiter.outputRight))
        }
    }

    private fun pcm16(sample: Float): Short = (sample * PCM_16_SCALE).roundToInt().toShort()

    private companion object {
        const val PCM_16_SCALE = 32768f
    }
}
