package pub.tushflix.remote

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import pub.tushflix.data.TokenStorage

/** A remembered phone: its own id and key, so it reconnects without a scan. */
@Serializable
data class RemotePhone(val id: String, val key: String, val name: String, val lastUsed: Long)

/** The room of this TV: [id] is in the QR, [tvToken] never leaves TV and server. */
data class RemoteRoom(val id: String, val tvToken: String)

/**
 * Stored remote state in its own preferences file (excluded from backup): on/off, room, TV token and
 * at most [MAX_PHONES] phones. Called from the link thread only.
 */
class RemoteStore(
    private val storage: TokenStorage,
    private val clock: () -> Long = System::currentTimeMillis,
) {

    var enabled: Boolean
        get() = storage.getInt(KEY_ENABLED, 1) != 0
        private set(value) = storage.putInt(KEY_ENABLED, if (value) 1 else 0)

    /** The stored room; a new one is made and stored when there is none. */
    fun room(): RemoteRoom {
        val id = storage.getString(KEY_ROOM)
        val token = storage.getString(KEY_TOKEN)
        if (id != null && token != null) return RemoteRoom(id, token)
        val fresh = RemoteRoom(RemoteCrypto.randomId(ROOM_BYTES), RemoteCrypto.randomId(TOKEN_BYTES))
        storage.putString(KEY_ROOM, fresh.id)
        storage.putString(KEY_TOKEN, fresh.tvToken)
        return fresh
    }

    /** In pairing order. */
    fun phones(): List<RemotePhone> = storage.getString(KEY_PHONES)?.let { raw ->
        runCatching { Json.decodeFromString(serializer, raw) }.getOrNull()
    }.orEmpty()

    /**
     * Stores a new phone in place of the record [replaces], when that is stored; then with [MAX_PHONES]
     * stored the one used longest ago leaves. One write.
     */
    fun addPhone(name: String, replaces: String? = null): RemotePhone {
        val phone = RemotePhone(
            id = RemoteCrypto.randomId(PHONE_ID_BYTES),
            key = RemoteCrypto.randomId(RemoteCrypto.KEY_BYTES),
            name = name.take(MAX_NAME),
            lastUsed = clock(),
        )
        val stored = phones().filterNot { it.id == replaces }
        val kept = stored.sortedByDescending { it.lastUsed }.take(MAX_PHONES - 1).mapTo(HashSet()) { it.id }
        save(stored.filter { it.id in kept } + phone)
        return phone
    }

    fun removePhone(id: String) = save(phones().filterNot { it.id == id })

    fun touch(id: String) {
        save(phones().map { if (it.id == id) it.copy(lastUsed = clock()) else it })
    }

    /** Forgets phones, room and token; the next [room] call makes a new one. */
    fun reset() {
        storage.putString(KEY_PHONES, null)
        storage.putString(KEY_ROOM, null)
        storage.putString(KEY_TOKEN, null)
    }

    fun disable() {
        enabled = false
        reset()
    }

    fun enable() {
        reset()
        enabled = true
    }

    private fun save(phones: List<RemotePhone>) = storage.putString(KEY_PHONES, Json.encodeToString(serializer, phones))

    companion object {
        const val PREFS = "tushflix_remote"
        const val MAX_PHONES = 8
        private const val MAX_NAME = 40
        private const val ROOM_BYTES = 16
        private const val TOKEN_BYTES = 32
        private const val PHONE_ID_BYTES = 8
        private const val KEY_ENABLED = "enabled"
        private const val KEY_ROOM = "room"
        private const val KEY_TOKEN = "tvToken"
        private const val KEY_PHONES = "phones"
        private val serializer = ListSerializer(RemotePhone.serializer())
    }
}
