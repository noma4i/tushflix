package pub.tushflix.tvhome

import android.content.ActivityNotFoundException
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import androidx.core.net.toUri
import androidx.tvprovider.media.tv.Channel
import androidx.tvprovider.media.tv.ChannelLogoUtils
import androidx.tvprovider.media.tv.PreviewProgram
import androidx.tvprovider.media.tv.TvContractCompat
import androidx.tvprovider.media.tv.TvContractCompat.WatchNextPrograms
import androidx.tvprovider.media.tv.WatchNextProgram
import com.noma4i.dblayer.eq
import com.noma4i.dblayer.gte
import com.noma4i.dblayer.models.HistoryEntry as DbHistoryEntry
import com.noma4i.dblayer.models.ListEntry
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import pub.tushflix.R
import pub.tushflix.data.DblayerStore
import pub.tushflix.data.LocalCatalog
import pub.tushflix.data.Prefetch
import pub.tushflix.data.TokenStore
import pub.tushflix.model.HistoryEntry
import pub.tushflix.model.Item

/**
 * Android TV home screen: Watch Next rows and the preview channel with fresh movies.
 * Programs carry the item id as provider id and open `tushflix://item/<id>`.
 * Both sections are built from the local store; the refresh of the stored lists is [HomeChannelsSync].
 */
class HomeChannels(
    private val context: Context,
    private val localCatalog: LocalCatalog,
    private val tokens: TokenStore,
) {

    private val resolver = context.contentResolver
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Sync both sections. [requestBrowsable] only from a foreground start: the system shows a dialog. */
    suspend fun sync(requestBrowsable: Boolean) {
        DblayerStore.ready.await()
        syncLock.withLock {
            syncWatchNext()
            syncFresh(requestBrowsable)
        }
    }

    /** Stored history rows, newest view first, as [selectWatchNext] input. */
    private suspend fun storedHistoryEntries(): List<HistoryEntry> =
        storedHistory(
            DbHistoryEntry.where(DbHistoryEntry.time gte 0L).read().map {
                StoredHistory(it.apiId, it.title, it.poster, it.time, it.duration, it.finished, it.lastSeen)
            },
        )

    /** Items of the stored list [key] in row order; a row that does not decode is skipped. */
    private suspend fun storedItems(key: String): List<Item> =
        ListEntry.where(ListEntry.listKey eq key).order(ListEntry.position.asc).read().mapNotNull {
            runCatching { localCatalog.decodeItem(it.payload) }
                .onFailure { e -> Log.w(TAG, "stored item of $key does not decode", e) }
                .getOrNull()
        }

    private suspend fun syncWatchNext() {
        val wanted = selectWatchNext(storedHistoryEntries(), storedItems(Prefetch.watchingKey("serials")))
        val wantedIds = wanted.map { it.itemId.toString() }.toSet()
        val existing = existingWatchNext()
        existing.filterKeys { it !in wantedIds }
            .values.forEach { resolver.delete(TvContractCompat.buildWatchNextProgramUri(it), null, null) }
        wanted.forEach { entry ->
            val values = watchNextProgram(entry).toContentValues()
            val programId = existing[entry.itemId.toString()]
            if (programId == null) {
                resolver.insert(WatchNextPrograms.CONTENT_URI, values)
            } else {
                resolver.update(TvContractCompat.buildWatchNextProgramUri(programId), values, null, null)
            }
        }
    }

    private suspend fun syncFresh(requestBrowsable: Boolean) {
        val items = storedItems(FRESH_KEY)
        val channelId = ensureChannel() ?: return
        if (requestBrowsable) requestBrowsableOnce(channelId)
        val wanted = selectFresh(items)
        val wantedIds = wanted.map { it.id.toString() }.toSet()
        val existing = existingPreview(channelId)
        existing.filterKeys { it !in wantedIds }
            .values.forEach { resolver.delete(TvContractCompat.buildPreviewProgramUri(it), null, null) }
        wanted.forEach { item ->
            val values = previewProgram(channelId, item).toContentValues()
            val programId = existing[item.id.toString()]
            if (programId == null) {
                resolver.insert(TvContractCompat.PreviewPrograms.CONTENT_URI, values)
            } else {
                resolver.update(TvContractCompat.buildPreviewProgramUri(programId), values, null, null)
            }
        }
    }

    private fun watchNextProgram(entry: WatchNextEntry): WatchNextProgram {
        val builder = WatchNextProgram.Builder()
            .setType(WatchNextPrograms.TYPE_MOVIE)
            .setWatchNextType(
                when (entry.kind) {
                    WatchNextKind.CONTINUE -> WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE
                    WatchNextKind.NEW -> WatchNextPrograms.WATCH_NEXT_TYPE_NEW
                },
            )
            .setLastEngagementTimeUtcMillis(System.currentTimeMillis())
            .setTitle(entry.title)
            .setInternalProviderId(entry.itemId.toString())
            .setIntentUri(itemUri(entry.itemId))
        entry.posterUrl?.let {
            builder.setPosterArtUri(it.toUri())
                .setPosterArtAspectRatio(
                    if (entry.posterIsWide) WatchNextPrograms.ASPECT_RATIO_16_9 else WatchNextPrograms.ASPECT_RATIO_2_3,
                )
        }
        when (entry.kind) {
            WatchNextKind.CONTINUE -> {
                builder.setLastPlaybackPositionMillis(entry.positionMs.toInt())
                if (entry.durationMs > 0) builder.setDurationMillis(entry.durationMs.toInt())
            }
            WatchNextKind.NEW ->
                builder.setDescription(context.getString(R.string.tvhome_new_episodes, entry.newEpisodes))
        }
        return builder.build()
    }

    private fun previewProgram(channelId: Long, item: Item): PreviewProgram {
        val id = item.id ?: 0
        val builder = PreviewProgram.Builder()
            .setChannelId(channelId)
            .setType(TvContractCompat.PreviewPrograms.TYPE_MOVIE)
            .setTitle(item.title.orEmpty())
            .setInternalProviderId(id.toString())
            .setIntentUri(itemUri(id))
        item.posters?.big?.takeIf { it.isNotBlank() }?.let {
            builder.setPosterArtUri(it.toUri())
                .setPosterArtAspectRatio(TvContractCompat.PreviewPrograms.ASPECT_RATIO_2_3)
        }
        return builder.build()
    }

    /** Provider channel id, created on first use or when the system dropped it. */
    fun ensureChannel(): Long? {
        val stored = prefs.getLong(KEY_CHANNEL_ID, NO_ID)
        if (stored != NO_ID && channelExists(stored)) return stored
        val builder = Channel.Builder()
            .setType(TvContractCompat.Channels.TYPE_PREVIEW)
            .setDisplayName(context.getString(R.string.tvhome_channel_name))
        context.packageManager.getLaunchIntentForPackage(context.packageName)?.let { builder.setAppLinkIntent(it) }
        val uri = resolver.insert(TvContractCompat.Channels.CONTENT_URI, builder.build().toContentValues()) ?: return null
        val id = ContentUris.parseId(uri)
        prefs.edit().putLong(KEY_CHANNEL_ID, id).apply()
        storeLogo(id)
        return id
    }

    private fun channelExists(id: Long): Boolean =
        resolver.query(TvContractCompat.buildChannelUri(id), arrayOf(TvContractCompat.Channels._ID), null, null, null)
            ?.use { it.count > 0 } ?: false

    /** brand_mark rendered centered into a square bitmap. */
    private fun storeLogo(channelId: Long) {
        val drawable = ContextCompat.getDrawable(context, R.drawable.brand_mark) ?: return
        val bitmap = createBitmap(LOGO_SIZE, LOGO_SIZE, Bitmap.Config.ARGB_8888)
        val scale = LOGO_SIZE.toFloat() / maxOf(drawable.intrinsicWidth, drawable.intrinsicHeight)
        val width = (drawable.intrinsicWidth * scale).toInt()
        val height = (drawable.intrinsicHeight * scale).toInt()
        val left = (LOGO_SIZE - width) / 2
        val top = (LOGO_SIZE - height) / 2
        drawable.setBounds(left, top, left + width, top + height)
        drawable.draw(Canvas(bitmap))
        ChannelLogoUtils.storeChannelLogo(context, channelId, bitmap)
    }

    /** One system dialog per install. The flag is set only when the dialog started. */
    private fun requestBrowsableOnce(channelId: Long) {
        if (tokens.getInt(KEY_BROWSABLE_REQUESTED, 0) == 1) return
        val intent = Intent(TvContractCompat.ACTION_REQUEST_CHANNEL_BROWSABLE)
            .putExtra(TvContractCompat.EXTRA_CHANNEL_ID, channelId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
            tokens.putInt(KEY_BROWSABLE_REQUESTED, 1)
        } catch (e: ActivityNotFoundException) {
            Log.i(TAG, "no browsable dialog on this device: ${e.message}")
        }
    }

    /** Item id (provider id) -> program row id for Watch Next rows of this app. */
    private fun existingWatchNext(): Map<String, Long> =
        resolver.query(WatchNextPrograms.CONTENT_URI, WatchNextProgram.PROJECTION, null, null, null)
            ?.use { cursor ->
                buildMap {
                    while (cursor.moveToNext()) {
                        val program = WatchNextProgram.fromCursor(cursor)
                        program.internalProviderId?.let { put(it, program.id) }
                    }
                }
            }.orEmpty()

    private fun existingPreview(channelId: Long): Map<String, Long> =
        resolver.query(
            TvContractCompat.buildPreviewProgramsUriForChannel(channelId),
            PreviewProgram.PROJECTION, null, null, null,
        )?.use { cursor ->
            buildMap {
                while (cursor.moveToNext()) {
                    val program = PreviewProgram.fromCursor(cursor)
                    program.internalProviderId?.let { put(it, program.id) }
                }
            }
        }.orEmpty()

    companion object {
        private const val TAG = "HomeChannels"
        const val FRESH_KEY = "shortcut:fresh:movie"
        private val syncLock = Mutex()
        private const val PREFS = "tushflix_tvhome"
        private const val KEY_CHANNEL_ID = "channel_id"
        private const val KEY_BROWSABLE_REQUESTED = "tvhome_browsable_requested"
        private const val NO_ID = -1L
        private const val LOGO_SIZE = 160

        fun itemUri(id: Int): Uri = "tushflix://item/$id".toUri()
    }
}
