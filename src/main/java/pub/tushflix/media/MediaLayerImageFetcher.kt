package pub.tushflix.media

import android.net.Uri
import coil.ImageLoader
import coil.decode.DataSource
import coil.decode.ImageSource
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.fetch.SourceResult
import coil.request.Options
import com.noma4i.medialayer.ImageFetchResult
import com.noma4i.medialayer.ImageOrigin
import okio.Buffer

/** True for the url schemes the fetcher serves: http and https. */
internal fun isRemoteScheme(scheme: String?): Boolean = scheme == "http" || scheme == "https"

/** Source of image bytes for Coil: the MediaLayer core, or null while the core is down. */
fun interface ImageBytesSource {
    suspend fun fetch(url: String): ImageFetchResult?
}

/**
 * Coil fetcher that suspends on the MediaLayer core. Coil only decodes: network
 * and disk belong to the core. Core down or failed -> throws, Coil keeps the placeholder.
 */
class MediaLayerImageFetcher(
    private val url: String,
    private val options: Options,
    private val bytes: ImageBytesSource,
) : Fetcher {

    override suspend fun fetch(): FetchResult {
        val result = bytes.fetch(url) ?: error("MediaLayer is down: $url")
        return SourceResult(
            source = ImageSource(Buffer().write(result.bytes), options.context),
            mimeType = null,
            dataSource = when (result.source) {
                ImageOrigin.NETWORK -> DataSource.NETWORK
                ImageOrigin.CACHE, ImageOrigin.LOCAL -> DataSource.DISK
            },
        )
    }

    /** Handles http and https urls only. */
    class Factory(
        private val bytes: ImageBytesSource = ImageBytesSource { url ->
            MediaLayerSetup.media?.fetchImage(url, emptyMap())
        },
    ) : Fetcher.Factory<Uri> {

        override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? =
            if (isRemoteScheme(data.scheme)) {
                MediaLayerImageFetcher(data.toString(), options, bytes)
            } else {
                null
            }
    }
}
