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

/** The "hide anime" switch (spec 08-local-first L6.12b): one value for all tabs and views; default off. */
class HideAnimeStore(
    private val read: () -> Boolean,
    private val write: (Boolean) -> Unit,
) {
    constructor(context: Context) : this(
        { context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(HIDE_ANIME_KEY, false) },
        { context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(HIDE_ANIME_KEY, it).apply() },
    )

    fun load(): Boolean = read()

    fun save(hide: Boolean) = write(hide)
}

private const val FILE = "tushflix_view"
private const val HIDE_ANIME_KEY = "new_episodes_hide_anime"
