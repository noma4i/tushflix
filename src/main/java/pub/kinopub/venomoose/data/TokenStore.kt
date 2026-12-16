package pub.kinopub.venomoose.data

import android.content.Context

/**
 * Token persistence (access/refresh/expiry/device id).
 * Old app stored the same four values in SharedPreferences; one small
 * store replaces the RxJava + Room sprawl.
 */
class TokenStore(context: Context) {

    private val prefs = context.getSharedPreferences("venomoose_prefs", Context.MODE_PRIVATE)

    fun getString(key: String): String? = prefs.getString(key, null)

    fun getInt(key: String, default: Int): Int = prefs.getInt(key, default)

    fun getLong(key: String, default: Long): Long = prefs.getLong(key, default)

    fun putString(key: String, value: String?) {
        prefs.edit().putString(key, value).apply()
    }

    fun putInt(key: String, value: Int) {
        prefs.edit().putInt(key, value).apply()
    }

    fun putLong(key: String, value: Long) {
        prefs.edit().putLong(key, value).apply()
    }

    fun clear() {
        prefs.edit().clear().apply()
    }
}