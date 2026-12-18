package pub.kinopub.venomoose.ui

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.leanback.app.BrowseFragment
import androidx.leanback.widget.ArrayObjectAdapter
import androidx.leanback.widget.HeaderItem
import androidx.leanback.widget.ListRow
import androidx.leanback.widget.ListRowPresenter
import androidx.leanback.widget.OnItemViewClickedListener
import androidx.leanback.widget.Presenter
import coil.load
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import pub.kinopub.venomoose.R
import pub.kinopub.venomoose.VenomooseApp
import pub.kinopub.venomoose.api.PaginationResponse
import pub.kinopub.venomoose.model.Item

/**
 * Main catalog screen: horizontal rows of cards by content type.
 * Rows: movie, serial, 3D, concert, documovie, docuserial, tvshow.
 * Shortcuts (fresh, popular, hot): later step, see STATUS.md.
 * Card click opens InfoActivity. Rows load in parallel via coroutines.
 *
 * Leanback 1.0.0 BrowseFragment is a framework android.app.Fragment
 * (javap: BrandedFragment extends android.app.Fragment): no androidx
 * lifecycle here, so rows use an own coroutine scope and `activity`.
 */
class BrowseFragment : BrowseFragment() {

    companion object {
        val ROW_TYPES = listOf("movie", "serial", "3D", "concert", "documovie", "docuserial", "tvshow")
    }

    private var rowsAdapter: ArrayObjectAdapter? = null
    private var scope: CoroutineScope? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val adapter = ArrayObjectAdapter(ListRowPresenter())
        rowsAdapter = adapter
        setAdapter(adapter)

        setOnItemViewClickedListener(
            OnItemViewClickedListener { _, item, _, _ ->
                val act = activity
                when {
                    item is MenuCard && act != null -> when (item.target) {
                        MenuTarget.HISTORY ->
                            startActivity(Intent(act, HistoryActivity::class.java))
                        MenuTarget.SEARCH ->
                            startActivity(Intent(act, SearchActivity::class.java))
                        MenuTarget.BOOKMARKS ->
                            startActivity(Intent(act, BookmarksActivity::class.java))
                        MenuTarget.COLLECTIONS ->
                            startActivity(Intent(act, CollectionsActivity::class.java))
                        MenuTarget.TV ->
                            startActivity(Intent(act, TVActivity::class.java))
                        MenuTarget.SEEING ->
                            startActivity(Intent(act, ISeeActivity::class.java))
                        MenuTarget.FILTER ->
                            startActivity(Intent(act, FilterActivity::class.java))
                        MenuTarget.SETTINGS ->
                            startActivity(Intent(act, SettingsActivity::class.java))
                    }
                    item is Item && act != null ->
                        startActivity(Intent(act, InfoActivity::class.java).apply {
                            putExtra("item_id", item.id ?: 0)
                        })
                }
            }
        )

        if (scope == null) {
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        }
        addMenuRows()
        loadAllRows()
    }

    /**
     * Top shelf: one horizontal row of menu cards (sections). Content rows
     * follow below; the leanback sidebar mirrors the row headers.
     */
    private fun addMenuRows() {
        val rowAdapter = ArrayObjectAdapter(ItemCardPresenter())
        MENU_TARGETS.forEach { target -> rowAdapter.add(MenuCard(target)) }
        val header = HeaderItem("menu".hashCode().toLong(), getString(R.string.menu_row_title))
        rowsAdapter?.add(ListRow(header, rowAdapter))
    }

    private fun loadAllRows() {
        val app = activity?.application as? VenomooseApp ?: return
        val catalog = app.apiClient.catalog
        val coroutineScope = scope ?: return

        coroutineScope.launch {
            ROW_TYPES.forEachIndexed { index, type ->
                launch {
                    try {
                        val response = catalog.getItems(type = type, page = index + 1)
                        addRow(type, response)
                    } catch (_: Exception) {
                        // Row stays empty on error; the catalog must not crash.
                    }
                }
            }
        }
    }

    private fun addRow(type: String, response: PaginationResponse) {
        val items = response.items ?: return
        if (items.isEmpty()) return

        val rowAdapter = ArrayObjectAdapter(ItemCardPresenter())
        rowAdapter.addAll(0, items)

        val header = HeaderItem(type.hashCode().toLong(), getString(titleResFor(type)))
        rowsAdapter?.add(ListRow(header, rowAdapter))
    }

    private fun titleResFor(type: String): Int = when (type) {
        "movie" -> R.string.row_movies
        "serial" -> R.string.row_serials
        "3D" -> R.string.row_3d
        "concert" -> R.string.row_concerts
        "documovie" -> R.string.row_documentary
        "docuserial" -> R.string.row_documentary_series
        "tvshow" -> R.string.row_tv_shows
        else -> R.string.app_name
    }

    override fun onDestroy() {
        scope?.cancel()
        scope = null
        rowsAdapter = null
        super.onDestroy()
    }
}

/**
 * Card presenter: poster + title + year.
 * Poster loading (Coil): later step; banner placeholder for now.
 * Leanback 1.0.0 Presenter abstract members (javap): onCreateViewHolder,
 * onBindViewHolder(ViewHolder, Object), onUnbindViewHolder.
 */
class ItemCardPresenter : Presenter() {

    override fun onCreateViewHolder(parent: ViewGroup): ViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.card_item, parent, false)
        // Focus feedback: scale up while focused (TV design: focus = scale + outline).
        view.setOnFocusChangeListener { v, focused ->
            val target = if (focused) 1.06f else 1f
            v.animate().scaleX(target).scaleY(target).setDuration(150).start()
        }
        return ViewHolder(view)
    }

    override fun onBindViewHolder(viewHolder: ViewHolder, item: Any?) {
        val card = viewHolder.view
        val poster = card.findViewById<ImageView>(R.id.card_poster)
        val title = card.findViewById<TextView>(R.id.card_title)
        val year = card.findViewById<TextView>(R.id.card_year)

        if (item is Item) {
            title.text = item.title ?: ""
            year.text = item.year?.toString() ?: ""
            val url = item.posters?.medium?.takeIf { it.isNotBlank() }
                ?: item.posters?.small.orEmpty()
            if (url.isNotBlank()) {
                poster.load(url)
            } else {
                poster.setImageResource(R.drawable.tv_banner)
            }
        } else if (item is MenuCard) {
            title.text = card.context.getString(menuTitleRes(item.target))
            year.text = ""
            poster.setImageResource(R.drawable.tv_banner)
        } else {
            poster.setImageResource(0)
            title.text = ""
            year.text = ""
        }
    }

    override fun onUnbindViewHolder(viewHolder: ViewHolder) {
        val card = viewHolder.view
        card.findViewById<ImageView>(R.id.card_poster).setImageResource(0)
        card.findViewById<TextView>(R.id.card_title).text = ""
        card.findViewById<TextView>(R.id.card_year).text = ""
    }
}

/** Left menu sections; click on a marker card opens the section screen. */
enum class MenuTarget { HISTORY, SEARCH, BOOKMARKS, COLLECTIONS, TV, SEEING, FILTER, SETTINGS }

/** Marker card in a menu row; holds the section to open. */
data class MenuCard(val target: MenuTarget)

private val MENU_TARGETS = listOf(
    MenuTarget.HISTORY,
    MenuTarget.SEEING,
    MenuTarget.SEARCH,
    MenuTarget.BOOKMARKS,
    MenuTarget.COLLECTIONS,
    MenuTarget.TV,
    MenuTarget.FILTER,
    MenuTarget.SETTINGS,
)

private fun menuTitleRes(target: MenuTarget): Int = when (target) {
    MenuTarget.HISTORY -> R.string.history_title
    MenuTarget.SEARCH -> R.string.search_title
    MenuTarget.BOOKMARKS -> R.string.bookmarks_title
    MenuTarget.COLLECTIONS -> R.string.collections_title
    MenuTarget.TV -> R.string.tv_title
    MenuTarget.SEEING -> R.string.isee_title
    MenuTarget.FILTER -> R.string.filter_title
    MenuTarget.SETTINGS -> R.string.settings_title
}