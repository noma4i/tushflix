package pub.tushflix.ui

import android.animation.ValueAnimator
import android.content.Intent
import android.graphics.Rect
import android.os.Bundle
import android.util.Log
import android.util.TypedValue
import android.view.KeyEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.view.ViewGroup
import pub.tushflix.ui.components.ChoiceDialog
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import pub.tushflix.media.PAGE_WARM_DELAY_MS
import pub.tushflix.media.TILE_WARM_DELAY_MS
import pub.tushflix.media.warmTarget
import pub.tushflix.model.Episode
import coil.load
import com.noma4i.dblayer.eq
import com.noma4i.dblayer.models.ListEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.data.DblayerStore
import pub.tushflix.data.Ttl
import pub.tushflix.databinding.ActivityInfoBinding
import pub.tushflix.databinding.ComponentMetaBadgeBinding
import pub.tushflix.model.Folder
import pub.tushflix.model.Item
import pub.tushflix.ui.components.CardWidth
import pub.tushflix.ui.components.ComponentAdapter
import pub.tushflix.ui.components.FadeAxis
import pub.tushflix.ui.components.applyEdgeFade
import pub.tushflix.ui.components.backdropDim
import pub.tushflix.ui.components.ImageSizes
import pub.tushflix.ui.components.NavigationDim
import pub.tushflix.ui.components.Pill
import pub.tushflix.ui.components.PillModel
import pub.tushflix.ui.components.PillStyle
import pub.tushflix.ui.components.PosterCard
import pub.tushflix.ui.components.PosterCardModel

/** Item types with seasons. */
internal val SERIAL_TYPES = setOf("serial", "docuserial", "tvshow")

/**
 * Item details screen. Local-first: the stored row of the item renders at once,
 * then one sync refreshes it from api/v1/items/{id} and every stored change rebinds the screen.
 * Any stored list row of the item fills the first frame before the item stream delivers.
 * Play opens PlayerActivity; the bookmark button opens a folder picker that checks the folders
 * holding the item; cast and director names open PersonResultsActivity. Below page 1 are the
 * episode sections (a click plays) and the similar row (a click opens another item).
 */
class InfoActivity : TushflixActivity() {

    private companion object {
        const val TAG = "TushflixInfo"
        const val MAX_CAST_CHIPS = 6
        const val COLUMN_WEIGHT = 0.44f
        const val WIDE_COLUMN_WEIGHT = 0.62f
        const val PEEK_MS = 180L
        const val LABEL_FADE_MS = 120L
    }

    /** What the choice of the plot step depends on. */
    private data class PlotKey(val width: Int, val viewport: Int, val texts: List<String>)

    private lateinit var binding: ActivityInfoBinding
    private lateinit var similarAdapter: ComponentAdapter<PosterCardModel>
    private val personPill = Pill()
    /** The action row (R3.3), in screen order. */
    private lateinit var playButton: View
    private lateinit var trailerButton: View
    private lateinit var seasonsButton: View
    private lateinit var episodesButton: View
    private val similarApplier = ProjectionApplier<ListEntry, Item>(
        notifier = SubmitNotifier,
        map = { (application as TushflixApp).localCatalog.decodeItem(it.payload) },
        key = { it.apiId to it.payload },
    )
    private var currentItem: Item? = null
    private var detailShown = false
    private var detailFailed = false
    private var detailFetchedAt: Long? = null
    private var focusedEpisode: Episode? = null
    private lateinit var sections: ItemSections
    private var hasSimilar = false
    private var shownBackdropUrl: String? = null
    private var watchlistBusy = false
    private var watchlistOn = false

    private var resumedOnce = false
    private var cornerReturn: View? = null
    private var peekAnimator: ValueAnimator? = null
    private var plotKey: PlotKey? = null
    private var plotStep: PlotStep? = null
    /** Height of page 1 without its bottom padding when no step fits (R3.2b step 5), else 0. */
    private var tallPageContent = 0

    /** Back from the player or another screen: a stale stored row refetches, a fresh one stays. */
    override fun onResume() {
        super.onResume()
        if (!resumedOnce) {
            resumedOnce = true
            return
        }
        val itemId = intent.getIntExtra("item_id", 0)
        if (itemId > 0) lifecycleScope.launch { syncStored(itemId, Ttl.ITEM) }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        handleSearchKey(event) || sections.handleKey(event, binding.actionRow, playButton) ||
            movePeopleFocus(event) || moveCornerFocus(event) || super.dispatchKeyEvent(event)

    /** D-pad between cast, director and the action row while cast and director share 1 row (R3.2b). */
    private fun movePeopleFocus(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN || binding.infoPeople.orientation != LinearLayout.HORIZONTAL) return false
        val focused = currentFocus ?: return false
        val cast = binding.infoCastChips
        val director = binding.infoDirectorChips
        val lastCast = cast.getChildAt(cast.childCount - 1)
        val firstDirector = director.getChildAt(0)
        val target = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_RIGHT -> firstDirector.takeIf { focused == lastCast }
            KeyEvent.KEYCODE_DPAD_LEFT -> lastCast.takeIf { focused == firstDirector }
            KeyEvent.KEYCODE_DPAD_DOWN -> playButton.takeIf { focused.parent == cast || focused.parent == director }
            KeyEvent.KEYCODE_DPAD_UP -> (cast.getChildAt(0) ?: firstDirector).takeIf { focused.parent == binding.actionRow }
            else -> null
        } ?: return false
        target.requestFocus()
        return true
    }

    /** D-pad moves into, inside and out of the corner button column (R3.3a). */
    private fun moveCornerFocus(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) return false
        val focused = currentFocus ?: return false
        val column = binding.cornerColumn.children.filter { it.isVisible }.toList()
        val lastAction = binding.actionRow.children.last { it.isVisible }
        val index = column.indexOf(focused)
        val target = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_RIGHT ->
                column.lastOrNull().takeIf { focused == lastAction || isLastChip(focused) }
            KeyEvent.KEYCODE_DPAD_LEFT ->
                if (index < 0) null else cornerReturn?.takeIf { it.isShown } ?: playButton
            KeyEvent.KEYCODE_DPAD_UP -> focused.takeIf { index == 0 }
            KeyEvent.KEYCODE_DPAD_DOWN -> lastAction.takeIf { index >= 0 && index == column.lastIndex }
            else -> null
        } ?: return false
        target.requestFocus()
        return true
    }

    /** True for the chip that has no right neighbour in its row. */
    private fun isLastChip(view: View): Boolean {
        val chips = view.parent as? ViewGroup ?: return false
        if (chips != binding.infoCastChips && chips != binding.infoDirectorChips) return false
        return chips.indexOfChild(view) == chips.childCount - 1
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityInfoBinding.inflate(layoutInflater)
        setContentView(binding.root)
        holdFirstFrame()
        binding.infoScroll.leastFirstPage = ::leastFirstPage

        binding.infoScroll.applyEdgeFade(FadeAxis.Vertical)

        // Content entrance: fade + rise once per open.
        binding.infoPage.apply {
            alpha = 0f
            translationY = 48f
            animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(260)
                .setInterpolator(android.view.animation.DecelerateInterpolator())
                .start()
        }

        playButton = addAction(R.string.play, R.drawable.ic_play, PillStyle.PRIMARY)
        trailerButton = addAction(R.string.trailer_button, R.drawable.ic_play)
        seasonsButton = addAction(R.string.seasons_button, R.drawable.ic_seasons)
        episodesButton = addAction(R.string.episodes_button, R.drawable.ic_episodes)
        listOf(trailerButton, seasonsButton, episodesButton).forEach { it.isVisible = false }

        playButton.setOnClickListener {
            val id = currentItem?.id ?: 0
            if (id > 0) {
                startActivity(Intent(this, PlayerActivity::class.java).apply {
                    putExtra("item_id", id)
                })
            }
        }

        trailerButton.setOnClickListener {
            val item = currentItem ?: return@setOnClickListener
            val url = item.trailer?.url
            if (!url.isNullOrBlank()) {
                startActivity(Intent(this, PlayerActivity::class.java).apply {
                    putExtra("item_id", item.id ?: 0)
                    putExtra("trailer_url", url)
                })
            }
        }
        binding.btnWatchlist.setOnClickListener { toggleWatchlist() }
        binding.btnBookmark.setOnClickListener {
            showFolderPicker()
        }
        seasonsButton.setOnClickListener {
            startActivity(Intent(this, SeasonActivity::class.java).apply {
                putExtra("item_id", currentItem?.id ?: 0)
            })
        }
        episodesButton.setOnClickListener {
            startActivity(Intent(this, VideoActivity::class.java).apply {
                putExtra("item_id", currentItem?.id ?: 0)
            })
        }

        binding.root.viewTreeObserver.addOnGlobalFocusChangeListener { old, new ->
            if (old != null && new?.parent == binding.cornerColumn && old.parent != binding.cornerColumn) {
                cornerReturn = old
            }
        }

        bindActionLabel(binding.btnBookmark) { getString(R.string.add_bookmark) }
        bindActionLabel(binding.btnWatchlist) {
            getString(if (watchlistOn) R.string.watchlist_remove else R.string.watchlist_add)
        }

        similarAdapter = ComponentAdapter(
            component = PosterCard(CardWidth.FIXED),
            key = { it.key },
            onClick = { openItem(it.key as? Int ?: 0) },
        )
        sections = ItemSections(binding.infoScroll, binding.itemSections, similarAdapter, ::dimBackdrop, ::onEpisodeFocus) { episode ->
            playEpisode(this, currentItem?.id ?: 0, episode)
        }
        NavigationDim.attachRows(binding.itemSections)
        // Play takes the first focus of the page: the window would give it to a corner button.
        playButton.requestFocus()

        val itemId = intent.getIntExtra("item_id", 0)
        if (itemId > 0) {
            loadItem(itemId)
            loadSimilar(itemId)
        }
    }

    /** Appends one split pill to the action row, 12 dp after the one before it. */
    private fun addAction(label: Int, icon: Int, style: PillStyle = PillStyle.SECONDARY): View {
        val row = binding.actionRow
        val pill = Pill()
        val button = pill.create(row)
        val text = getString(label)
        pill.bind(button, PillModel(key = label, iconRes = icon, label = text, style = style))
        button.updateLayoutParams<ViewGroup.MarginLayoutParams> {
            marginStart = if (row.childCount == 0) 0 else resources.getDimensionPixelSize(R.dimen.action_gap)
            marginEnd = 0
        }
        row.addView(button)
        return button
    }

    /** The backdrop dims under the lists as the page scrolls to them (R3.1a). */
    private fun dimBackdrop() {
        val scroll = binding.infoScroll
        // A higher page 1 scrolls on its own first: that part is still page 1.
        val rest = scroll.firstPageRest
        binding.infoBackdropDim.alpha = backdropDim(scroll.scrollY - rest, scroll.firstSectionOffset - rest)
    }

    /** A similar card opens its item as a new screen; BACK returns to this one. */
    private fun openItem(id: Int) {
        if (id <= 0) return
        startActivity(Intent(this, InfoActivity::class.java).apply { putExtra("item_id", id) })
    }

    /** The "similar" row: stored cards stream in, a stale list is fetched once; hidden while empty. */
    private fun loadSimilar(itemId: Int) {
        val app = application as TushflixApp
        val key = "similar:$itemId"
        lifecycleScope.launch {
            DblayerStore.ready.await()
            val local = app.localCatalog
            try {
                val films = local.filmStream(key, this)
                launch {
                    films.collect {
                        similarApplier.deliverFilms(it)
                        similarAdapter.submit(similarApplier.items.map { it.toPosterCardModel() })
                        hasSimilar = similarApplier.items.isNotEmpty()
                        showSections()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "open stream failed: $key", e)
            }
            val result = local.syncList(key, Ttl.SIMILAR) {
                app.apiClient.catalog.getSimilarItems(itemId).items.orEmpty()
                    .filter { (it.id ?: 0) > 0 }
                    .map { local.encode(it, Item.serializer()) }
            }
            result.exceptionOrNull()?.let { Log.w(TAG, "sync failed: $key", it) }
        }
    }

    /**
     * Puts the sections of the stored item and the similar row below page 1. Page 1 gives the first
     * one [R.dimen.section_peek]; on a laid out screen page 1 slides up, so nothing jumps.
     */
    private fun showSections() {
        val item = currentItem
        val wasEmpty = sections.isEmpty
        sections.submit(itemSections(item?.seasons, item?.videos, hasSimilar, detailShown || detailFailed))
        if (wasEmpty == sections.isEmpty) return
        val peek = if (sections.isEmpty) 0 else resources.getDimensionPixelSize(R.dimen.section_peek)
        peekAnimator?.cancel()
        if (!binding.infoScroll.isLaidOut) {
            setPeek(peek)
            return
        }
        peekAnimator = ValueAnimator.ofInt(binding.infoScroll.peek, peek).apply {
            duration = PEEK_MS
            addUpdateListener { setPeek(it.animatedValue as Int) }
            start()
        }
    }

    /** The action row keeps [R.dimen.info_bottom_margin] to the screen bottom, or sits above the peek. */
    private fun setPeek(peek: Int) {
        binding.infoScroll.peek = peek
        binding.infoContent.updatePadding(bottom = bottomPadding(peek))
    }

    private fun bottomPadding(peek: Int): Int =
        (resources.getDimensionPixelSize(R.dimen.info_bottom_margin) - peek)
            .coerceAtLeast(resources.getDimensionPixelSize(R.dimen.screen_margin_v))

    /** First frame: any stored list row of the item, until the item stream delivers the full row. */
    private suspend fun bindFromListRow(itemId: Int) {
        val local = (application as TushflixApp).localCatalog
        val row = withContext(Dispatchers.IO) {
            try {
                ListEntry.where(ListEntry.apiId eq itemId.toLong()).limit(1).read().firstOrNull()
                    ?.let { local.decodeItem(it.payload) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "list row read failed item=$itemId", e)
                null
            }
        } ?: return
        if (currentItem == null) {
            currentItem = row
            bind(row)
        }
        contentReady()
    }

    private fun loadItem(itemId: Int) {
        val app = application as TushflixApp
        lifecycleScope.launch {
            DblayerStore.ready.await()
            bindFromListRow(itemId)
            val synced = collectStoredRow(this, app.localCatalog, app.apiClient, itemId, Ttl.ITEM) { item, fetchedAt ->
                currentItem = item
                detailShown = true
                detailFetchedAt = fetchedAt
                bind(item)
                warmPlaylists()
                contentReady()
            }
            contentReady()
            if (synced.isFailure && !detailShown) {
                detailFailed = true
                showSections()
                Toast.makeText(applicationContext, R.string.error_server, Toast.LENGTH_LONG).show()
            }
        }
    }

    /** Spec M1.1b: the focused episode tile, else what "Watch" starts. A hidden page asks for nothing. */
    private fun warmPlaylists() {
        val item = currentItem ?: return
        if (!detailShown || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
        val focused = focusedEpisode
        val target = warmTarget(item.id, focused ?: pickMedia(item, 0).media, detailFetchedAt, System.currentTimeMillis())
        val delayMs = if (focused == null) PAGE_WARM_DELAY_MS else TILE_WARM_DELAY_MS
        (application as TushflixApp).playlistWarmer.warm(target, delayMs)
    }

    /** An episode tile of the sections took the focus; null: it lost it. */
    private fun onEpisodeFocus(episode: Episode?) {
        focusedEpisode = episode
        if (episode == null) (application as TushflixApp).playlistWarmer.dropPending() else warmPlaylists()
    }

    /** Refreshes the stored row when it is older than [ttlMs]; a stored change reaches [bind] through the stream. */
    private suspend fun syncStored(itemId: Int, ttlMs: Long): Result<Unit> {
        val app = application as TushflixApp
        return syncStoredItem(app.localCatalog, app.apiClient, itemId, ttlMs)
    }

    /** Flips the button at once, calls the server, then refreshes the stored row; failure reverts and shows a toast. */
    private fun toggleWatchlist() {
        val itemId = currentItem?.id ?: 0
        if (itemId <= 0 || watchlistBusy) return
        val app = application as TushflixApp
        val before = watchlistOn
        watchlistBusy = true
        showWatchlist(!before)
        lifecycleScope.launch {
            try {
                val response = app.apiClient.catalog.toggleWatchlist(itemId)
                showWatchlist(response.watching ?: !before)
                watchlistBusy = false
                syncStored(itemId, 0L)
            } catch (e: Exception) {
                android.util.Log.e("TushflixInfo", "toggle watchlist failed item=$itemId", e)
                watchlistBusy = false
                showWatchlist(before)
                Toast.makeText(applicationContext, R.string.error_server, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun showWatchlist(on: Boolean) {
        watchlistOn = on
        val button = binding.btnWatchlist
        val label = getString(if (on) R.string.watchlist_remove else R.string.watchlist_add)
        button.contentDescription = label
        // In the watchlist: accent fill; focus adds the white stroke from the button style, never a white fill.
        button.backgroundTintList = getColorStateList(if (on) R.color.button_bg_primary else R.color.button_bg_secondary)
        if (button.isFocused) showActionLabel(button, label)
    }

    /** Shows the shared label pill left of [button] while it holds focus. */
    private fun bindActionLabel(button: View, label: () -> String) {
        button.setOnFocusChangeListener { _, focused ->
            if (focused) showActionLabel(button, label()) else hideActionLabel()
        }
    }

    private fun hideActionLabel() {
        val pill = binding.actionLabel
        pill.animate().alpha(0f).setDuration(LABEL_FADE_MS).withEndAction { pill.visibility = View.GONE }.start()
    }

    private fun showActionLabel(button: View, text: String) {
        val pill = binding.actionLabel
        pill.animate().cancel()
        pill.text = text
        pill.visibility = View.INVISIBLE
        pill.post {
            // Focus can leave before this runs: the pill then stays hidden.
            if (!button.isFocused) return@post
            val bounds = Rect(0, 0, button.width, button.height)
            binding.infoFirstPage.offsetDescendantRectToMyCoords(button, bounds)
            val gap = resources.getDimensionPixelSize(R.dimen.space_sm)
            pill.translationX = (bounds.left - gap - pill.width).toFloat()
            pill.translationY = bounds.exactCenterY() - pill.height / 2f
            pill.alpha = 0f
            pill.visibility = View.VISIBLE
            pill.animate().alpha(1f).setDuration(LABEL_FADE_MS).start()
        }
    }

    private fun showFolderPicker() {
        val itemId = currentItem?.id ?: 0
        if (itemId <= 0) {
            Toast.makeText(applicationContext, R.string.error_server, Toast.LENGTH_SHORT).show()
            return
        }
        val app = application as TushflixApp
        lifecycleScope.launch {
            DblayerStore.ready.await()
            var folders = storedFolders(app)
            if (folders.isEmpty()) {
                syncFolders(app, Ttl.BOOKMARKS)
                folders = storedFolders(app)
            } else {
                // Stored folders show at once; a stale list refreshes for the next open.
                launch { syncFolders(app, Ttl.BOOKMARKS) }
            }
            if (folders.isEmpty()) {
                Toast.makeText(applicationContext, R.string.bookmarks_empty, Toast.LENGTH_SHORT).show()
                return@launch
            }
            val held = currentItem?.bookmarks.orEmpty().mapNotNull { it.id }.toSet()
            val checked = BooleanArray(folders.size) { folders[it].id in held }
            ChoiceDialog.multi(
                this@InfoActivity,
                getString(R.string.bookmark_pick_folder),
                folders.map { it.title ?: "" },
                checked,
                android.R.string.ok,
            ) { which, isChecked, dialog ->
                setBookmark(itemId, folders[which], isChecked, dialog, which)
            }
        }
    }

    /** Folders of the stored "bookmarks" list in row order; empty when nothing is stored or a read fails. */
    private suspend fun storedFolders(app: TushflixApp): List<Folder> = withContext(Dispatchers.IO) {
        try {
            ListEntry.where(ListEntry.listKey eq FOLDERS_KEY).order(ListEntry.position.asc).read()
                .map { app.localCatalog.decode(it.payload, Folder.serializer()) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "stored folders read failed", e)
            emptyList()
        }
    }

    /** Adds or removes the item in [folder]; the stored row refreshes after, a failure unchecks the box again. */
    private fun setBookmark(itemId: Int, folder: Folder, add: Boolean, dialog: ChoiceDialog, position: Int) {
        val app = application as TushflixApp
        val folderId = folder.id ?: return
        lifecycleScope.launch {
            try {
                val catalog = app.apiClient.catalog
                if (add) catalog.addBookmarkItem(itemId, folderId) else catalog.removeBookmarkItem(itemId, folderId)
                syncStored(itemId, 0L)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("TushflixBookmark", "set failed item=$itemId folder=$folderId add=$add", e)
                dialog.setChecked(position, !add)
                Toast.makeText(applicationContext, R.string.error_server, Toast.LENGTH_SHORT).show()
            }
        }
    }

    /**
     * R3.2b: runs in the measure pass, so the step stands before the text is drawn. The page of the
     * choice always has the section peek under it, so sections that arrive later keep the step.
     */
    private fun leastFirstPage(width: Int, viewport: Int): Int {
        if (currentItem == null) return 0
        val texts = listOf(binding.infoTitle, binding.infoOriginal, binding.infoGenres, binding.infoPlot)
            .map { it.text.toString() }
        val people = listOf(binding.infoCastChips, binding.infoDirectorChips)
            .map { chips -> chips.children.joinToString { it.contentDescription.toString() } }
        val key = PlotKey(width, viewport, texts + people)
        val peek = resources.getDimensionPixelSize(R.dimen.section_peek)
        if (key != plotKey) {
            val kept = plotStep.takeIf { plotKey?.width == width && plotKey?.viewport == viewport }
            val page = viewport - peek
            val choice = choosePlotStep(PLOT_STEPS, page, kept) { pageContentHeight(it, width, peek) }
            plotKey = key
            plotStep = choice.step
            tallPageContent = if (choice.missingHeight > 0) page + choice.missingHeight - bottomPadding(peek) else 0
            binding.infoScrimLeft.setBackgroundResource(
                if (choice.step.wide) R.drawable.hero_scrim_left_wide else R.drawable.hero_scrim_left,
            )
        }
        return if (tallPageContent > 0) tallPageContent + binding.infoContent.paddingBottom else 0
    }

    /** Puts [step] on the views and returns the natural height of page 1 with [peek] under it. */
    private fun pageContentHeight(step: PlotStep, width: Int, peek: Int): Int {
        val content = binding.infoContent
        val weight = if (step.wide) WIDE_COLUMN_WEIGHT else COLUMN_WEIGHT
        val columnWidth = ((width - content.paddingStart - content.paddingEnd) * weight).toInt()
        binding.infoColumn.updateLayoutParams<LinearLayout.LayoutParams> { this.weight = weight }
        placePeople(step.peopleInRow, columnWidth)
        binding.infoPlot.setTextSize(TypedValue.COMPLEX_UNIT_SP, step.plotSp.toFloat())

        // The column gives its last child only what is left: sum the natural heights.
        val unbounded = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        var height = content.paddingTop + bottomPadding(peek)
        for (child in binding.infoColumn.children) {
            if (child.visibility == View.GONE) continue
            val lp = child.layoutParams as ViewGroup.MarginLayoutParams
            val childWidth = columnWidth - lp.leftMargin - lp.rightMargin
            child.measure(View.MeasureSpec.makeMeasureSpec(childWidth, View.MeasureSpec.EXACTLY), unbounded)
            height += child.measuredHeight + lp.topMargin + lp.bottomMargin
        }
        val actions = binding.actionRow
        actions.measure(unbounded, unbounded)
        return height + actions.measuredHeight + (actions.layoutParams as ViewGroup.MarginLayoutParams).topMargin
    }

    /** In 1 row the cast takes the free width; the director stands after it, at most half the column. */
    private fun placePeople(inRow: Boolean, columnWidth: Int) {
        val castRow = binding.infoCastRow
        val directorRow = binding.infoDirectorRow
        val rowTop = resources.getDimensionPixelSize(R.dimen.space_md)
        binding.infoPeople.orientation = if (inRow) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        castRow.updateLayoutParams<LinearLayout.LayoutParams> {
            width = if (inRow) 0 else ViewGroup.LayoutParams.MATCH_PARENT
            weight = if (inRow) 1f else 0f
        }
        directorRow.updateLayoutParams<LinearLayout.LayoutParams> {
            width = if (inRow) ViewGroup.LayoutParams.WRAP_CONTENT else ViewGroup.LayoutParams.MATCH_PARENT
            topMargin = if (inRow) rowTop else resources.getDimensionPixelSize(R.dimen.space_sm)
            marginStart = if (inRow && castRow.isVisible) rowTop else 0
        }
        if (!inRow || !castRow.isVisible || !directorRow.isVisible) return
        val unbounded = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        directorRow.measure(unbounded, unbounded)
        if (directorRow.measuredWidth > columnWidth / 2) directorRow.updateLayoutParams { width = columnWidth / 2 }
    }

    private fun bind(item: Item) {
        val (local, original) = splitTitle(item.title)
        binding.infoTitle.text = local
        binding.infoOriginal.text = original.orEmpty()
        binding.infoOriginal.visibility = if (original != null) View.VISIBLE else View.GONE
        listOf(binding.badgeYear, binding.badgeKp, binding.badgeImdb)
            .zip(metaBadges(item))
            .forEach { (view, badge) -> bindBadge(view, badge) }
        binding.infoGenres.text = item.genres?.joinToString(", ") { it.title ?: "" } ?: ""
        binding.infoPlot.text = item.plot ?: ""
        bindPeople(
            binding.infoCastRow, binding.infoCast, binding.infoCastChips, R.string.info_cast_label,
            splitNames(item.cast).take(MAX_CAST_CHIPS), PersonResultsActivity.KIND_ACTOR,
        )
        bindPeople(
            binding.infoDirectorRow, binding.infoDirector, binding.infoDirectorChips,
            R.string.info_director_label, splitNames(item.director), PersonResultsActivity.KIND_DIRECTOR,
        )
        val posterUrl = ImageSizes.detailPoster(item.posters).orEmpty()
        seasonsButton.visibility =
            if (!item.seasons.isNullOrEmpty()) android.view.View.VISIBLE else android.view.View.GONE
        episodesButton.visibility =
            if ((item.videos?.size ?: 0) > 1) android.view.View.VISIBLE else android.view.View.GONE
        val backdropUrl = ImageSizes.backdrop(item.posters) ?: posterUrl
        if (backdropUrl.isNotBlank() && backdropUrl != shownBackdropUrl) {
            shownBackdropUrl = backdropUrl
            binding.infoBackdrop.load(backdropUrl) {
                crossfade(400)
                size(1920, 1080)
            }
        }
        trailerButton.visibility =
            if (!item.trailer?.url.isNullOrBlank()) View.VISIBLE else View.GONE
        val serial = item.type in SERIAL_TYPES
        binding.btnWatchlist.visibility = if (serial) View.VISIBLE else View.GONE
        if (serial && !watchlistBusy) showWatchlist(item.inWatchlist == true)
        // A new text of the same height asks for no layout: ask, so the step is chosen again.
        binding.infoScroll.requestLayout()
        showSections()
    }

    private fun bindBadge(view: ComponentMetaBadgeBinding, badge: MetaBadge?) {
        view.root.isVisible = badge != null
        if (badge == null) return
        val tile = badge.mark.tile
        view.badgeIcon.isVisible = tile == null
        view.badgeMark.isVisible = tile != null
        if (tile != null) {
            view.badgeMark.setText(tile.label)
            view.badgeMark.setTextColor(getColor(tile.text))
            view.badgeMark.backgroundTintList = getColorStateList(tile.background)
        }
        view.badgeValue.text = badge.value
        view.root.contentDescription = getString(badge.mark.description, badge.value)
    }

    private fun splitNames(value: String?): List<String> =
        value.orEmpty().split(",").map { it.trim() }.filter { it.isNotEmpty() }

    /** One labelled row of person chips; chips are rebuilt only when the names change, so focus stays. */
    private fun bindPeople(
        row: View,
        label: TextView,
        chips: ViewGroup,
        labelRes: Int,
        names: List<String>,
        kind: String,
    ) {
        row.isVisible = names.isNotEmpty()
        label.text = getString(labelRes)
        val shown = (0 until chips.childCount).map { chips.getChildAt(it).contentDescription?.toString() }
        if (shown == names) return
        chips.removeAllViews()
        names.forEach { name ->
            val chip = personPill.create(chips)
            personPill.bind(chip, PillModel(key = name, label = name, style = PillStyle.SECONDARY))
            chip.setOnClickListener {
                startActivity(Intent(this, PersonResultsActivity::class.java).apply {
                    putExtra(PersonResultsActivity.EXTRA_PERSON, name)
                    putExtra(PersonResultsActivity.EXTRA_KIND, kind)
                })
            }
            chips.addView(chip)
        }
    }
}