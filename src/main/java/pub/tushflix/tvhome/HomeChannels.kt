package pub.tushflix.tvhome

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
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
import androidx.tvprovider.media.tv.TvContractCompat.PreviewPrograms
import androidx.tvprovider.media.tv.TvContractCompat.WatchNextPrograms
import androidx.tvprovider.media.tv.WatchNextProgram
import com.noma4i.dblayer.eq
import com.noma4i.dblayer.gte
import com.noma4i.dblayer.models.CachedItem
import com.noma4i.dblayer.models.HistoryEntry as DbHistoryEntry
import com.noma4i.dblayer.models.ListEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import pub.tushflix.R
import pub.tushflix.data.DblayerStore
import pub.tushflix.data.HiddenContent
import pub.tushflix.data.LocalCatalog
import pub.tushflix.data.Prefetch
import pub.tushflix.model.Item
import pub.tushflix.ui.CatalogSource
import pub.tushflix.ui.NEW_EPISODE_TABS
import pub.tushflix.ui.ShortcutRow
import pub.tushflix.ui.splitTitle

/** The second source of the default channel; no screen row syncs it. */
internal val POPULAR_SERIALS = CatalogSource(type = "serial", sort = null, shortcut = "popular")

/** Stored list keys of one channel, spec 09 P4.2. */
internal fun channelSources(channel: HomeChannel): List<String> = when (channel) {
    HomeChannel.NEW -> listOf(ShortcutRow("popular", "movie").key, Prefetch.catalogKey(POPULAR_SERIALS))
    HomeChannel.EPISODES -> listOf(Prefetch.catalogKey(NEW_EPISODE_TABS.first().second))
    HomeChannel.HOT -> listOf(ShortcutRow("hot", "serial").key)
    HomeChannel.FRESH -> listOf(ShortcutRow("fresh", "movie").key)
}

/**
 * Writer of the Android TV home screen: Play Next rows and the preview channels, built from the local
 * store. Only rows that differ from the provider are written. The refresh of the stored lists is
 * [HomeChannelsSync]. A missing or refusing provider throws; callers go through [guardProvider].
 */
class HomeChannels(
    private val context: Context,
    private val localCatalog: LocalCatalog,
    private val hidden: () -> HiddenContent,
    private val signedIn: () -> Boolean,
) {

    private val resolver = context.contentResolver
    private val state = HomeState(context)

    suspend fun sync() {
        DblayerStore.ready.await()
        lock.withLock {
            if (!signedIn()) return
            syncPlayNext()
            ensureChannelsLocked(HomeChannel.entries).forEach { (channel, id) -> syncChannel(channel, id) }
        }
    }

    /** Provider ids of [channels], created on first use; an older unnamed channel becomes the default one. */
    suspend fun ensureChannels(channels: List<HomeChannel> = HomeChannel.entries): Map<HomeChannel, Long> =
        lock.withLock { ensureChannelsLocked(channels) }

    /** Channels of this app by key with their `browsable` column; a visible one is remembered. */
    fun visibility(): Map<HomeChannel, Boolean> = storedChannels().mapNotNull { stored ->
        val channel = channelOf(stored) ?: return@mapNotNull null
        if (stored.isBrowsable) state.markSeenVisible(channel)
        channel to stored.isBrowsable
    }.toMap()

    /** The user removed a row on the home screen: delete it and remember the item. */
    suspend fun remove(programId: Long, playNext: Boolean) {
        lock.withLock {
            val uri = if (playNext) {
                TvContractCompat.buildWatchNextProgramUri(programId)
            } else {
                TvContractCompat.buildPreviewProgramUri(programId)
            }
            val projection = if (playNext) WatchNextProgram.PROJECTION else PreviewProgram.PROJECTION
            val itemId = resolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                val providerId = if (playNext) {
                    WatchNextProgram.fromCursor(cursor).internalProviderId
                } else {
                    PreviewProgram.fromCursor(cursor).internalProviderId
                }
                providerId?.toIntOrNull()
            } ?: return
            val now = System.currentTimeMillis()
            if (playNext) {
                state.removedNext = addRemoved(state.removedNext, itemId, now)
            } else {
                state.removedPreview = addRemoved(state.removedPreview, itemId, now)
            }
            resolver.delete(uri, null, null)
        }
    }

    /** Sign-out: programs go, channels stay. */
    suspend fun clearPrograms() {
        lock.withLock {
            state.clearAccount()
            existingPlayNext().forEach { resolver.delete(TvContractCompat.buildWatchNextProgramUri(it.programId), null, null) }
            storedChannels().forEach { channel ->
                existingPrograms(channel.id).forEach {
                    resolver.delete(TvContractCompat.buildPreviewProgramUri(it.programId), null, null)
                }
            }
        }
    }

    /** Items whose detail the jobs keep fresh: trailer programs and Play Next episodes. */
    suspend fun detailIds(): List<Int> {
        DblayerStore.ready.await()
        val trailers = trailerProgramIds()
        val episodes = viewRows().filter { it.isEpisode && isStarted(it) && !isFinished(it) }
            .sortedByDescending { it.lastSeenSec }
            .map { it.itemId }
            .distinct()
            .take(PLAY_NEXT_MAX)
        return (episodes + trailers).distinct()
    }

    /** Fetch times of the trailer program details; null = no stored detail. */
    suspend fun trailerDetailTimes(): List<Long?> {
        DblayerStore.ready.await()
        return trailerProgramIds().map { detail(it)?.second }
    }

    private suspend fun trailerProgramIds(): List<Int> {
        val removed = state.removedPreview.keys
        return HomeChannel.entries.flatMap { channel ->
            channelItems(channelList(channel), removed).take(TRAILER_PROGRAMS).mapNotNull { it.id }
        }.distinct()
    }

    private suspend fun viewRows(): List<ViewRow> =
        DbHistoryEntry.where(DbHistoryEntry.time gte 0L).read().map {
            ViewRow(
                itemId = it.apiId.toInt(),
                title = it.title.orEmpty(),
                mediaId = it.mediaId.toInt(),
                season = it.season.toInt(),
                episode = it.episode.toInt(),
                timeSec = it.time,
                durationSec = it.duration,
                finished = it.finished,
                lastSeenSec = it.lastSeen,
            )
        }

    /** Items of the stored list [key] in row order; a row that does not decode is skipped. */
    private suspend fun storedItems(key: String): List<Item> =
        ListEntry.where(ListEntry.listKey eq key).order(ListEntry.position.asc).read().mapNotNull {
            runCatching { localCatalog.decodeItem(it.payload) }
                .onFailure { e -> Log.w(TAG, "stored item of $key does not decode", e) }
                .getOrNull()
        }

    private suspend fun channelList(channel: HomeChannel): List<Item> =
        channelCandidates(channelSources(channel).map { storedItems(it) }, hidden())

    /** The stored item detail with its fetch time. */
    private suspend fun detail(itemId: Int): Pair<Item, Long>? {
        val row = CachedItem.where(CachedItem.apiId eq itemId.toLong()).read().firstOrNull() ?: return null
        val item = runCatching { localCatalog.decodeItem(row.payload) }.getOrNull() ?: return null
        return item to row.fetchedAt
    }

    private suspend fun syncPlayNext() {
        val serials = storedItems(Prefetch.watchingKey("serials")).map {
            SerialNews(it.id ?: 0, it.title.orEmpty(), it.newItem ?: 0, (it.updatedAt ?: 0) * 1000L)
        }
        val counts = trackNewCounts(state.newCounts, serials, System.currentTimeMillis())
        state.newCounts = counts
        val rows = selectPlayNext(viewRows(), serials, counts, state.removedNext).map { nextRow(it) }
        val plan = planRows(existingPlayNext(), rows) { it.itemId }
        plan.delete.forEach { resolver.delete(TvContractCompat.buildWatchNextProgramUri(it), null, null) }
        plan.insert.forEach { resolver.insert(WatchNextPrograms.CONTENT_URI, nextValues(it)) }
        plan.update.forEach { (id, row) ->
            resolver.update(TvContractCompat.buildWatchNextProgramUri(id), nextValues(row), null, null)
        }
    }

    private suspend fun nextRow(entry: NextEntry): NextRow {
        val item = detail(entry.itemId)?.first
        val view = entry.view
        val episodeTitle = view?.takeIf { it.isEpisode }?.let { seen ->
            item?.seasons.orEmpty().firstOrNull { it.number == seen.season }
                ?.episodes.orEmpty().firstOrNull { it.number == seen.episode }?.title
        }
        return NextRow(
            itemId = entry.itemId,
            kind = entry.kind,
            title = splitTitle(entry.title).first,
            art = wideArt(entry.itemId, item?.posters?.wide),
            engagedAtMs = entry.engagedAtMs,
            isEpisode = view?.isEpisode == true,
            season = view?.season ?: 0,
            episode = view?.episode ?: 0,
            episodeTitle = episodeTitle?.takeIf { it.isNotBlank() },
            positionMs = (view?.timeSec ?: 0L) * 1000,
            durationMs = (view?.durationSec ?: 0L) * 1000,
            newCount = entry.newCount,
            mediaId = view?.mediaId ?: 0,
        )
    }

    private fun nextValues(row: NextRow): ContentValues {
        val builder = WatchNextProgram.Builder()
            .setType(if (row.isEpisode) WatchNextPrograms.TYPE_TV_EPISODE else WatchNextPrograms.TYPE_MOVIE)
            .setWatchNextType(
                when (row.kind) {
                    NextKind.CONTINUE -> WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE
                    NextKind.NEW -> WatchNextPrograms.WATCH_NEXT_TYPE_NEW
                },
            )
            .setLastEngagementTimeUtcMillis(row.engagedAtMs)
            .setTitle(row.title)
            .setPosterArtUri(row.art.toUri())
            .setPosterArtAspectRatio(WatchNextPrograms.ASPECT_RATIO_16_9)
            .setInternalProviderId(row.itemId.toString())
            .setInternalProviderData(rowHash(row).toByteArray())
        when (row.kind) {
            NextKind.CONTINUE -> {
                builder.setIntentUri(playUri(row.itemId, row.mediaId))
                builder.setLastPlaybackPositionMillis(row.positionMs.toInt())
                if (row.durationMs > 0) builder.setDurationMillis(row.durationMs.toInt())
            }
            NextKind.NEW -> {
                builder.setIntentUri(itemUri(row.itemId))
                builder.setDescription(context.getString(R.string.tvhome_new_episodes, row.newCount))
            }
        }
        if (row.isEpisode) {
            builder.setSeasonNumber(row.season).setEpisodeNumber(row.episode)
            row.episodeTitle?.let { builder.setEpisodeTitle(it) }
        }
        return builder.build().toContentValues().clearAbsent(
            WatchNextPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS,
            WatchNextPrograms.COLUMN_DURATION_MILLIS,
            WatchNextPrograms.COLUMN_SHORT_DESCRIPTION,
            WatchNextPrograms.COLUMN_SEASON_DISPLAY_NUMBER,
            WatchNextPrograms.COLUMN_EPISODE_DISPLAY_NUMBER,
            WatchNextPrograms.COLUMN_EPISODE_TITLE,
        )
    }

    private suspend fun syncChannel(channel: HomeChannel, channelId: Long) {
        val items = channelItems(channelList(channel), state.removedPreview.keys)
        val now = System.currentTimeMillis()
        val rows = items.mapIndexed { index, item -> cardRow(item, index, items.size, now) }
        val plan = planRows(existingPrograms(channelId), rows) { it.itemId }
        plan.delete.forEach { resolver.delete(TvContractCompat.buildPreviewProgramUri(it), null, null) }
        plan.insert.forEach { resolver.insert(PreviewPrograms.CONTENT_URI, cardValues(channelId, it)) }
        plan.update.forEach { (id, row) ->
            resolver.update(TvContractCompat.buildPreviewProgramUri(id), cardValues(channelId, row), null, null)
        }
    }

    private suspend fun cardRow(item: Item, index: Int, count: Int, now: Long): CardRow {
        val id = item.id ?: 0
        val serial = isSerialType(item.type)
        val stored = if (index < TRAILER_PROGRAMS) detail(id) else null
        val seconds = if (serial) item.duration?.average?.toLong() ?: 0L else (item.duration?.total ?: 0).toLong()
        return CardRow(
            itemId = id,
            isSeries = serial,
            title = splitTitle(item.title).first,
            plot = item.plot?.trim()?.takeIf { it.isNotEmpty() },
            genres = item.genres.orEmpty().mapNotNull { it.title?.takeIf(String::isNotBlank) }
                .joinToString(", ").takeIf { it.isNotEmpty() },
            year = item.year ?: 0,
            durationMs = seconds * 1000,
            stars = stars(item.kinopoiskRating, item.imdbRating),
            art = wideArt(id, item.posters?.wide),
            trailer = stored?.let { (detail, fetchedAt) -> trailerUrl(detail.trailer?.url, fetchedAt, now) },
            weight = count - index,
        )
    }

    private fun cardValues(channelId: Long, row: CardRow): ContentValues {
        val builder = PreviewProgram.Builder()
            .setChannelId(channelId)
            .setWeight(row.weight)
            .setType(if (row.isSeries) PreviewPrograms.TYPE_TV_SERIES else PreviewPrograms.TYPE_MOVIE)
            .setTitle(row.title)
            .setPosterArtUri(row.art.toUri())
            .setPosterArtAspectRatio(PreviewPrograms.ASPECT_RATIO_16_9)
            .setInternalProviderId(row.itemId.toString())
            .setInternalProviderData(rowHash(row).toByteArray())
            .setIntentUri(itemUri(row.itemId))
        row.plot?.let { builder.setDescription(it) }
        row.genres?.let { builder.setGenre(it) }
        if (row.year > 0) builder.setReleaseDate(row.year.toString())
        if (row.durationMs > 0) builder.setDurationMillis(row.durationMs.toInt())
        row.stars?.let {
            builder.setReviewRatingStyle(PreviewPrograms.REVIEW_RATING_STYLE_STARS).setReviewRating(it)
        }
        row.trailer?.let { builder.setPreviewVideoUri(it.toUri()) }
        return builder.build().toContentValues().clearAbsent(
            PreviewPrograms.COLUMN_SHORT_DESCRIPTION,
            PreviewPrograms.COLUMN_GENRE,
            PreviewPrograms.COLUMN_RELEASE_DATE,
            PreviewPrograms.COLUMN_DURATION_MILLIS,
            PreviewPrograms.COLUMN_REVIEW_RATING_STYLE,
            PreviewPrograms.COLUMN_REVIEW_RATING,
            PreviewPrograms.COLUMN_PREVIEW_VIDEO_URI,
        )
    }

    /** An update keeps a column that is not in the values: an absent optional one is written as null. */
    private fun ContentValues.clearAbsent(vararg columns: String): ContentValues = apply {
        columns.forEach { if (!containsKey(it)) putNull(it) }
    }

    private fun existingPlayNext(): List<StoredProgram> =
        resolver.query(WatchNextPrograms.CONTENT_URI, WatchNextProgram.PROJECTION, null, null, null)
            ?.use { cursor ->
                buildList {
                    while (cursor.moveToNext()) {
                        val program = WatchNextProgram.fromCursor(cursor)
                        val itemId = program.internalProviderId?.toIntOrNull() ?: continue
                        add(
                            StoredProgram(
                                programId = program.id,
                                itemId = itemId,
                                hash = program.internalProviderDataByteArray?.decodeToString(),
                                // "Add to Play Next" of the user is not ours to delete.
                                keep = program.watchNextType == WatchNextPrograms.WATCH_NEXT_TYPE_WATCHLIST,
                            ),
                        )
                    }
                }
            }.orEmpty()

    private fun existingPrograms(channelId: Long): List<StoredProgram> =
        resolver.query(
            TvContractCompat.buildPreviewProgramsUriForChannel(channelId),
            PreviewProgram.PROJECTION, null, null, null,
        )?.use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val program = PreviewProgram.fromCursor(cursor)
                    val itemId = program.internalProviderId?.toIntOrNull() ?: continue
                    add(StoredProgram(program.id, itemId, program.internalProviderDataByteArray?.decodeToString()))
                }
            }
        }.orEmpty()

    private fun storedChannels(): List<Channel> =
        resolver.query(TvContractCompat.Channels.CONTENT_URI, Channel.PROJECTION, null, null, null)
            ?.use { cursor ->
                buildList {
                    while (cursor.moveToNext()) add(Channel.fromCursor(cursor))
                }
            }.orEmpty()

    /** A channel without a key is the single channel of an older version. */
    private fun channelOf(channel: Channel): HomeChannel? {
        val key = channel.internalProviderId ?: return HomeChannel.NEW
        return HomeChannel.entries.firstOrNull { it.key == key }
    }

    /** Caller holds [lock]. Channels are updated, never deleted. */
    private fun ensureChannelsLocked(channels: List<HomeChannel>): Map<HomeChannel, Long> {
        val stored = storedChannels()
        return channels.mapNotNull { channel ->
            val current = stored.firstOrNull { it.internalProviderId == channel.key }
                ?: stored.firstOrNull { channelOf(it) == channel }
            val name = context.getString(channel.nameRes)
            val builder = Channel.Builder()
                .setType(TvContractCompat.Channels.TYPE_PREVIEW)
                .setDisplayName(name)
                .setInternalProviderId(channel.key)
            context.packageManager.getLeanbackLaunchIntentForPackage(context.packageName)
                ?.let { builder.setAppLinkIntent(it) }
            val values = builder.build().toContentValues()
            val id = when {
                current == null -> resolver.insert(TvContractCompat.Channels.CONTENT_URI, values)
                    ?.let { ContentUris.parseId(it) }
                    ?.also { storeLogo(it) }
                else -> current.id.also {
                    if (current.displayName != name || current.internalProviderId != channel.key) {
                        resolver.update(TvContractCompat.buildChannelUri(it), values, null, null)
                    }
                }
            }
            id?.let { channel to it }
        }.toMap()
    }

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

    companion object {
        private const val TAG = "HomeChannels"
        private val lock = Mutex()
        private const val LOGO_SIZE = 160

        fun itemUri(id: Int): Uri = "tushflix://item/$id".toUri()

        /** Plays the media [mediaId] of the item at once. */
        fun playUri(id: Int, mediaId: Int): Uri = "tushflix://item/$id?play=$mediaId".toUri()

        /** Every provider call survives a refusing or missing provider, spec 09 P4.7. */
        suspend fun <T> guardProvider(what: String, block: suspend () -> T): T? =
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "$what failed", e)
                null
            }
    }
}
