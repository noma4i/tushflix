package pub.tushflix.data

import android.content.Context

/** How the "new episodes" screen shows its series. */
enum class CatalogView { GRID, LIST }

/** Chosen view (spec 08-local-first L6.12a): SharedPreferences "tushflix_view", key "new_episodes"; default grid. */
class NewEpisodesViewStore(
    private val read: () -> String?,
    private val write: (String) -> Unit,
) {
    constructor(context: Context) : this(
        { context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY, null) },
        { context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(KEY, it).apply() },
    )

    fun load(): CatalogView {
        val stored = read()
        return CatalogView.entries.firstOrNull { it.name == stored } ?: CatalogView.GRID
    }

    fun save(view: CatalogView) = write(view.name)

    private companion object {
        const val KEY = "new_episodes"
    }
}

private const val FILE = "tushflix_view"
