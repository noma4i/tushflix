package pub.tushflix.data

import android.content.Context

/** Key-value access that [pub.tushflix.auth.AuthRepository] needs; unit tests give a map-backed one. */
interface TokenStorage {
    fun getString(key: String): String?
    fun getInt(key: String, default: Int): Int
    fun getLong(key: String, default: Long): Long
    fun putString(key: String, value: String?)
    fun putInt(key: String, value: Int)
    fun putLong(key: String, value: Long)
    fun clear()
}

/**
 * [TokenStorage] in SharedPreferences; the default file holds access/refresh/expiry/device id.
 */
class TokenStore(context: Context, name: String = "tushflix_prefs") : TokenStorage {

    private val prefs by lazy { context.getSharedPreferences(name, Context.MODE_PRIVATE) }

    override fun getString(key: String): String? = prefs.getString(key, null)

    override fun getInt(key: String, default: Int): Int = prefs.getInt(key, default)

    override fun getLong(key: String, default: Long): Long = prefs.getLong(key, default)

    override fun putString(key: String, value: String?) {
        prefs.edit().putString(key, value).apply()
    }

    override fun putInt(key: String, value: Int) {
        prefs.edit().putInt(key, value).apply()
    }

    override fun putLong(key: String, value: Long) {
        prefs.edit().putLong(key, value).apply()
    }

    override fun clear() {
        prefs.edit().clear().apply()
    }
}