package pub.tushflix.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/** A whole title that names only a frame rate, for example "24 fps"; "\u043a/\u0441" is the Russian unit. */
private val FRAME_RATE = Regex("""\d+([.,]\d+)?\s?(fps|\u043a/\u0441)""", setOf(RegexOption.IGNORE_CASE))

internal fun episodeTitle(raw: String): String = if (FRAME_RATE.matches(raw.trim())) "" else raw

/** The title of an episode, video or history media: the server sends a frame rate there for some files. */
internal object EpisodeTitleSerializer : KSerializer<String> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("pub.tushflix.model.EpisodeTitle", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): String = episodeTitle(decoder.decodeString())

    override fun serialize(encoder: Encoder, value: String) = String.serializer().serialize(encoder, value)
}
