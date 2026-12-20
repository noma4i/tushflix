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
 * Token persistence (access/refresh/expiry/device id) in SharedPreferences.
 */
class TokenStore(context: Context) : TokenStorage {

    private val prefs = context.getSharedPreferences("tushflix_prefs", Context.MODE_PRIVATE)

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