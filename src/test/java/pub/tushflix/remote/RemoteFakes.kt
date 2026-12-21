package pub.tushflix.remote

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import pub.tushflix.data.TokenStorage
import pub.tushflix.model.Item

class MapStorage : TokenStorage {
    val values = HashMap<String, Any>()

    override fun getString(key: String): String? = values[key] as String?
    override fun getInt(key: String, default: Int): Int = values[key] as Int? ?: default
    override fun getLong(key: String, default: Long): Long = values[key] as Long? ?: default
    override fun putString(key: String, value: String?) {
        if (value == null) values.remove(key) else values[key] = value
    }
    override fun putInt(key: String, value: Int) {
        values[key] = value
    }
    override fun putLong(key: String, value: Long) {
        values[key] = value
    }
    override fun clear() = values.clear()
}

/** Delayed tasks run only when [advance] passes their time. */
class FakeScheduler : RemoteScheduler {
    private class Task(val at: Long, val run: () -> Unit)

    private val tasks = ArrayList<Task>()
    var now = 0L

    override fun schedule(delayMs: Long, task: () -> Unit): () -> Unit {
        val entry = Task(now + delayMs, task)
        tasks.add(entry)
        return { tasks.remove(entry) }
    }

    fun advance(ms: Long) {
        val end = now + ms
        while (true) {
            val next = tasks.filter { it.at <= end }.minByOrNull { it.at } ?: break
            tasks.remove(next)
            now = next.at
            next.run()
        }
        now = end
    }
}

class FakeSocket(val sentRequest: Request, val listener: WebSocketListener) : WebSocket {
    val sent = ArrayList<String>()
    var closed = false

    fun open() = listener.onOpen(
        this,
        Response.Builder().request(sentRequest).protocol(Protocol.HTTP_1_1).code(101).message("").build(),
    )

    fun receive(text: String) = listener.onMessage(this, text)

    fun frames(): List<TvFrame> = sent.map { RemoteJson.decodeFromString(TvFrame.serializer(), it) }

    override fun request(): Request = sentRequest
    override fun queueSize(): Long = 0
    override fun send(text: String): Boolean = sent.add(text)
    override fun send(bytes: ByteString): Boolean = false
    override fun close(code: Int, reason: String?): Boolean {
        closed = true
        return true
    }
    override fun cancel() {
        closed = true
    }
}

class FakeData(var items: Item = Item(id = 1)) : RemoteData {
    val played = ArrayList<Pair<Int, Int>>()

    override suspend fun list(src: String, page: Int): ItemPage? =
        if (src == "popular") ItemPage(listOf(itemCard(items)), more = false) else null
    override suspend fun search(query: String, page: Int): ItemPage = ItemPage(listOf(itemCard(items)), more = false)
    override suspend fun folders(): List<FolderCard> = listOf(FolderCard(3, "Folder", 2))
    override suspend fun item(id: Int): Item = items
    override suspend fun play(id: Int, videoId: Int): Boolean {
        played.add(id to videoId)
        return true
    }
}

class Harness(val data: FakeData = FakeData()) {
    val storage = MapStorage()
    val scheduler = FakeScheduler()
    val sockets = ArrayList<FakeSocket>()
    var sessionValid = true
    val store = RemoteStore(storage) { scheduler.now++ }
    val link = RemoteLink(
        store = store,
        requests = RemoteRequests(data),
        tvName = "TV",
        sessionValid = { sessionValid },
        connector = { request, listener -> FakeSocket(request, listener).also { sockets.add(it) } },
        control = { it.run() },
        scheduler = scheduler,
        scope = CoroutineScope(Dispatchers.Unconfined),
        clock = { scheduler.now },
        jitter = { 0.5 },
    )
    val socket: FakeSocket get() = sockets.last()
    val room: String get() = store.room().id
    val ready: RemoteState.Ready get() = link.state.value as RemoteState.Ready
    val pairKey: ByteArray get() = RemoteCrypto.decode(ready.qrUrl.substringAfter('.').substringAfterLast('.'))!!

    fun start(): Harness {
        link.setForeground(true)
        socket.open()
        return this
    }

    /** Opens phone [cid] and returns its session id. */
    fun openPhone(cid: Int): String {
        socket.receive("""{"e":"open","c":$cid}""")
        return socket.frames().last { it.h != null }.h!!
    }

    fun send(cid: Int, keyId: String, key: ByteArray, plain: String) {
        val box = RemoteCrypto.seal(key, room, Direction.PHONE_TO_TV, plain)
        socket.receive("""{"c":$cid,"k":"$keyId","b":"$box"}""")
    }

    fun answer(key: ByteArray): JsonObject {
        val box = socket.frames().last { it.b != null }.b!!
        return RemoteJson.parseToJsonElement(RemoteCrypto.open(key, room, Direction.TV_TO_PHONE, box)!!).jsonObject
    }

    /** Pairs a new phone on [cid]; returns its id, key and the session id. */
    fun pair(cid: Int): Triple<String, ByteArray, String> {
        val sid = openPhone(cid)
        send(cid, "p", pairKey, """{"s":"$sid","n":1,"m":"pair","name":"phone$cid"}""")
        val paired = answer(pairKey)
        val id = paired["id"]!!.jsonPrimitive.content
        return Triple(id, RemoteCrypto.decode(paired["key"]!!.jsonPrimitive.content)!!, sid)
    }
}
