package pub.tushflix.player

import pub.tushflix.model.Episode
import pub.tushflix.model.StreamUrls
import java.util.Locale

/** The URLs of the file the player starts: the best one, by the largest height. */
internal fun bestFileUrls(media: Episode?): StreamUrls? = media?.files?.maxByOrNull { it.height ?: 0 }?.urls

/**
 * The URL by streaming type: default hls4, fallback hls; hls2; http. Shared by the player and the warm-up.
 * The default type is hls while the reserve is remembered (spec M1.1i).
 */
internal fun selectStreamUrl(streamUrls: StreamUrls, type: String = defaultStreamType(streamUrls)): String? {
    fun String?.nonEmpty(): String? = this?.takeIf { it.isNotEmpty() }
    return when (type.lowercase(Locale.US)) {
        "hls4" -> streamUrls.hls4.nonEmpty() ?: streamUrls.hls.nonEmpty()
        "hls2" -> streamUrls.hls2.nonEmpty() ?: streamUrls.hls4.nonEmpty()
        "hls" -> streamUrls.hls.nonEmpty()
        "http" -> streamUrls.http.nonEmpty() ?: streamUrls.hls4.nonEmpty()
        else -> streamUrls.hls4.nonEmpty() ?: streamUrls.hls.nonEmpty()
    }
}
