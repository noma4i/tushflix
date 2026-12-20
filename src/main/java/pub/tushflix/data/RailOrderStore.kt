package pub.tushflix.data

import android.content.Context
import pub.tushflix.ui.NavSection
import pub.tushflix.ui.RailOrder

/** Local rail order (spec 07 W6.7): comma-joined NavTarget names per section in SharedPreferences "tushflix_rail". */
class RailOrderStore(context: Context) {

    private val prefs = context.getSharedPreferences("tushflix_rail", Context.MODE_PRIVATE)

    /** Stored names per section; null when nothing was saved yet. */
    fun load(): Map<NavSection, List<String>>? {
        if (!prefs.contains(KEY_LIBRARY) && !prefs.contains(KEY_MORE)) return null
        return mapOf(
            NavSection.LIBRARY to split(prefs.getString(KEY_LIBRARY, null)),
            NavSection.MORE to split(prefs.getString(KEY_MORE, null)),
        )
    }

    fun save(order: RailOrder) {
        prefs.edit()
            .putString(KEY_LIBRARY, order.library.joinToString(",") { it.name })
            .putString(KEY_MORE, order.more.joinToString(",") { it.name })
            .apply()
    }

    private fun split(value: String?): List<String> = value.orEmpty().split(',').filter { it.isNotBlank() }

    private companion object {
        const val KEY_LIBRARY = "library"
        const val KEY_MORE = "more"
    }
}
