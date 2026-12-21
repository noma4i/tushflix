package pub.tushflix.remote

import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.io.encoding.Base64

/** Direction of a box, part of its AAD: a box cannot be played back to its sender. */
enum class Direction(val tag: String) { PHONE_TO_TV("p2t"), TV_TO_PHONE("t2p") }

/** Ids and AES-128-GCM boxes of protocol v1 (spec 12 P2, P5): box = iv(12) | ciphertext | tag(16). */
object RemoteCrypto {
    const val KEY_BYTES = 16
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    private val base64 = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL)
    private val random = SecureRandom()

    fun bytes(count: Int): ByteArray = ByteArray(count).also(random::nextBytes)

    fun randomId(count: Int): String = encode(bytes(count))

    fun encode(data: ByteArray): String = base64.encode(data).trimEnd('=')

    fun decode(text: String): ByteArray? = try {
        base64.decode(text)
    } catch (_: IllegalArgumentException) {
        null
    }

    fun seal(key: ByteArray, room: String, direction: Direction, plain: String, iv: ByteArray = bytes(IV_BYTES)): String =
        encode(iv + cipher(Cipher.ENCRYPT_MODE, key, iv, room, direction).doFinal(plain.encodeToByteArray()))

    /** The plaintext, or null when the box is malformed or does not decrypt with this key, room and direction. */
    fun open(key: ByteArray, room: String, direction: Direction, box: String): String? {
        val data = decode(box)?.takeIf { it.size > IV_BYTES + TAG_BITS / 8 } ?: return null
        return try {
            cipher(Cipher.DECRYPT_MODE, key, data.copyOf(IV_BYTES), room, direction)
                .doFinal(data, IV_BYTES, data.size - IV_BYTES)
                .decodeToString()
        } catch (_: GeneralSecurityException) {
            null
        }
    }

    private fun cipher(mode: Int, key: ByteArray, iv: ByteArray, room: String, direction: Direction): Cipher =
        Cipher.getInstance(TRANSFORMATION).apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
            updateAAD("$room|${direction.tag}".encodeToByteArray())
        }
}
