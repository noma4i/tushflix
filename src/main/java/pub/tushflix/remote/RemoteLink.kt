package pub.tushflix.remote

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.Executor

sealed interface RemoteState {
    data object Off : RemoteState
    data object Connecting : RemoteState

    /** Connected: [qrUrl] pairs a phone, [phones] is the count of phones that proved a key. */
    data class Ready(val qrUrl: String, val phones: Int) : RemoteState
}

/** A remembered phone as the screens see it, without its key. */
data class RemotePhoneInfo(val id: String, val name: String, val lastUsed: Long, val connected: Boolean)

/** Runs [task] after [delayMs]; the returned function cancels it. */
fun interface RemoteScheduler {
    fun schedule(delayMs: Long, task: () -> Unit): () -> Unit
}

private const val MIN_DELAY_MS = 1_000L
private const val MAX_DELAY_MS = 60_000L
private const val MAX_DOUBLINGS = 6
private const val STABLE_MS = 10_000L
private const val AWAITED_DELAY_MS = 2_000L
private const val AWAITED_OPEN_MS = 8_000L
private const val HEARTBEAT_MS = 10_000L
private const val PONG_MS = 5_000L
private const val MAX_SESSIONS = 16
private const val MAX_FRAME_CHARS = 64 * 1024
private const val SID_BYTES = 16
private const val PAIR = "p"

/**
 * The socket of the TV to the relay (spec 12 P2, P3, P5). It is open only while the app is in the
 * foreground, the session exists and the remote is on. Control calls run on [control], socket events
 * on the OkHttp reader; one lock guards all state. Nothing thrown here reaches the app, nothing is logged.
 */
class RemoteLink(
    private val store: RemoteStore,
    private val requests: RemoteRequests,
    private val tvName: String,
    private val sessionValid: () -> Boolean,
    private val connector: (Request, WebSocketListener) -> WebSocket,
    private val control: Executor,
    private val scheduler: RemoteScheduler,
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
    private val jitter: () -> Double = Math::random,
    private val baseUrl: String = "https://tushflix.noma4i.com",
) {

    private class Session(val sid: String) {
        var received = 0L
        var sent = 0L
        var phoneId: String? = null
    }

    private val lock = Any()
    private val pairKey = RemoteCrypto.bytes(RemoteCrypto.KEY_BYTES)
    private val mutableState = MutableStateFlow<RemoteState>(RemoteState.Off)
    val state: StateFlow<RemoteState> = mutableState.asStateFlow()
    // The stored value from the start: the rail item of Home must not show and then leave.
    private val mutableEnabled = MutableStateFlow(store.enabled)
    private val mutablePhones = MutableStateFlow(emptyList<RemotePhoneInfo>())

    /** The stored on/off switch and remembered phones in pairing order, for Settings. */
    val enabled: StateFlow<Boolean> = mutableEnabled.asStateFlow()
    val phones: StateFlow<List<RemotePhoneInfo>> = mutablePhones.asStateFlow()

    @Volatile
    private var foreground = false

    /** Events of a socket older than [generation] are ignored. */
    private var generation = 0
    private var socket: WebSocket? = null
    private var room: String = ""
    private var openedAt: Long? = null
    private var attempt = 0
    private var cancelRetry: (() -> Unit)? = null
    private var cancelHeartbeat: (() -> Unit)? = null
    private var cancelOpenLimit: (() -> Unit)? = null

    /** Somebody looks at the place of the code: retry fast. */
    private var awaited = false
    private var awaitingPong = false
    private var network: Any? = null
    private var requestJob = Job()
    private val sessions = HashMap<Int, Session>()

    fun setForeground(value: Boolean) {
        foreground = value
        refresh()
    }

    /**
     * [value] true: somebody waits for the code. A waiting pause ends now, each failure is retried
     * after a short fixed pause, and an attempt that does not open in time is dropped.
     */
    fun setAwaited(value: Boolean) = post {
        if (value == awaited) return@post
        awaited = value
        if (!value) {
            stopOpenLimit()
            return@post
        }
        cancelRetry?.invoke()
        cancelRetry = null
        attempt = 0
        if (socket != null && openedAt == null) limitOpen(generation)
        reconcile()
    }

    /**
     * [value] is the network that became available. An open socket has to prove itself at once;
     * without one the pause or the attempt on the old network ends and a new attempt starts.
     */
    fun networkChanged(value: Any) = post {
        if (value == network) return@post
        network = value
        if (openedAt != null) {
            ping(generation)
            return@post
        }
        cancelRetry?.invoke()
        cancelRetry = null
        attempt = 0
        abandon()
        reconcile()
    }

    /** Call after anything that can change the session. */
    fun refresh() = post { reconcile() }

    fun disable() = post {
        drop()
        store.disable()
        reconcile()
    }

    fun enable() = post {
        drop()
        store.enable()
        reconcile()
    }

    /** New room without phones; the remote stays on. */
    fun forgetPhones() = post {
        drop()
        store.reset()
        reconcile()
    }

    /** Forgets one phone: its open pages are told at once; room, socket and other phones stay. */
    fun forgetPhone(id: String) = post {
        store.removePhone(id)
        if (dropSessions(id)) publish() else publishPhones()
    }

    /** The open pages of the forgotten phone [id] are told so; true when there were any. */
    private fun dropSessions(id: String): Boolean {
        val gone = sessions.filterValues { it.phoneId == id }.keys.toList()
        gone.forEach { cid ->
            send(TvFrame(cid, e = "unknown"))
            sessions.remove(cid)
        }
        return gone.isNotEmpty()
    }

    private fun post(block: () -> Unit) {
        runCatching { control.execute { guarded(block) } }
    }

    private fun guarded(block: () -> Unit) {
        synchronized(lock) { runCatching(block) }
    }

    private fun reconcile() {
        mutableEnabled.value = store.enabled
        publishPhones()
        if (!foreground || !store.enabled || !sessionValid()) {
            drop()
            mutableState.value = RemoteState.Off
        } else if (socket == null && cancelRetry == null) {
            connect()
        }
    }

    private fun connect() {
        val current = ++generation
        mutableState.value = RemoteState.Connecting
        runCatching {
            val stored = store.room()
            room = stored.id
            val request = Request.Builder()
                .url("$baseUrl/api/ws/${stored.id}?r=tv&hb=${HEARTBEAT_MS / 1_000}")
                .header("Authorization", "Bearer ${stored.tvToken}")
                .build()
            socket = connector(request, listener(current))
            if (awaited) limitOpen(current)
        }.onFailure { retry() }
    }

    private fun limitOpen(current: Int) {
        cancelOpenLimit = scheduler.schedule(AWAITED_OPEN_MS) {
            guarded { if (current == generation && openedAt == null) lost() }
        }
    }

    private fun stopOpenLimit() {
        cancelOpenLimit?.invoke()
        cancelOpenLimit = null
    }

    private fun drop() {
        generation++
        cancelRetry?.invoke()
        cancelRetry = null
        attempt = 0
        val open = socket
        clearConnection()
        open?.close(1000, null)
    }

    private fun clearConnection() {
        socket = null
        openedAt = null
        stopOpenLimit()
        cancelHeartbeat?.invoke()
        cancelHeartbeat = null
        requestJob.cancel()
        requestJob = Job()
        sessions.clear()
        publishPhones()
    }

    /** The socket of the current generation is gone: connect again, after a pause unless [atOnce]. */
    private fun lost(atOnce: Boolean = false) {
        generation++
        if (openedAt?.let { clock() - it >= STABLE_MS } == true) attempt = 0
        abandon()
        mutableState.value = RemoteState.Connecting
        if (atOnce) reconcile() else retry()
    }

    private fun abandon() {
        val dead = socket
        clearConnection()
        dead?.cancel()
    }

    private fun growingDelay(): Long {
        val base = (MIN_DELAY_MS shl attempt.coerceAtMost(MAX_DOUBLINGS)).coerceAtMost(MAX_DELAY_MS)
        attempt++
        return (base * (0.8 + 0.4 * jitter())).toLong().coerceIn(MIN_DELAY_MS, MAX_DELAY_MS)
    }

    private fun retry() {
        val delay = if (awaited) AWAITED_DELAY_MS else growingDelay()
        cancelRetry = scheduler.schedule(delay) {
            guarded {
                cancelRetry = null
                reconcile()
            }
        }
    }

    private fun heartbeat(current: Int, delayMs: Long) {
        cancelHeartbeat = scheduler.schedule(delayMs) {
            guarded { if (current == generation) ping(current) }
        }
    }

    /** `ping` text each [HEARTBEAT_MS]; a socket without a `pong` within [PONG_MS] is dead. */
    private fun ping(current: Int) {
        cancelHeartbeat?.invoke()
        awaitingPong = true
        socket?.send(PING)
        cancelHeartbeat = scheduler.schedule(PONG_MS) {
            guarded {
                if (current != generation) return@guarded
                if (awaitingPong) lost(atOnce = true) else heartbeat(current, HEARTBEAT_MS - PONG_MS)
            }
        }
    }

    private fun listener(current: Int) = object : WebSocketListener() {
        private fun ifCurrent(block: () -> Unit) = guarded { if (current == generation) block() }

        override fun onOpen(webSocket: WebSocket, response: Response) = ifCurrent {
            openedAt = clock()
            stopOpenLimit()
            awaitingPong = false
            heartbeat(current, HEARTBEAT_MS)
            publish()
        }

        override fun onMessage(webSocket: WebSocket, text: String) = ifCurrent { receive(text) }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) = ifCurrent { lost() }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = ifCurrent { lost() }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = ifCurrent { lost() }
    }

    private fun publish() {
        mutableState.value = RemoteState.Ready(
            qrUrl = "$baseUrl/r/#$room.${RemoteCrypto.encode(pairKey)}",
            phones = sessions.values.count { it.phoneId != null },
        )
        publishPhones()
    }

    private fun publishPhones() {
        val connected = sessions.values.mapNotNullTo(HashSet()) { it.phoneId }
        mutablePhones.value = store.phones().map { RemotePhoneInfo(it.id, it.name, it.lastUsed, it.id in connected) }
    }

    private fun receive(text: String) {
        if (text == PONG) {
            awaitingPong = false
            return
        }
        if (text.length > MAX_FRAME_CHARS) return
        val frame = RemoteJson.decodeFromString(ServerFrame.serializer(), text)
        val cid = frame.c ?: return
        when (frame.e) {
            "open" -> {
                if (sessions.size >= MAX_SESSIONS && cid !in sessions) return
                val session = Session(RemoteCrypto.randomId(SID_BYTES))
                sessions[cid] = session
                send(TvFrame(cid, h = session.sid))
                publish()
            }
            "close" -> {
                sessions.remove(cid)
                publish()
            }
            null -> receiveBox(cid, frame.k ?: return, frame.b ?: return)
        }
    }

    private fun receiveBox(cid: Int, keyId: String, box: String) {
        val phone = if (keyId == PAIR) null else store.phones().firstOrNull { it.id == keyId }
        // A forgotten phone is told so even when its session is already dropped.
        if (keyId != PAIR && phone == null) {
            send(TvFrame(cid, e = "unknown"))
            return
        }
        val session = sessions[cid] ?: return
        val key = if (phone == null) pairKey else RemoteCrypto.decode(phone.key) ?: return
        val plain = RemoteCrypto.open(key, room, Direction.PHONE_TO_TV, box) ?: return
        val message = RemoteJson.decodeFromString(PhoneMessage.serializer(), plain)
        if (message.s != session.sid || message.n <= session.received) return
        session.received = message.n
        if (keyId == PAIR) {
            if (message.m == "pair" && session.phoneId == null) {
                val was = (message.was as? JsonPrimitive)?.takeIf { it.isString }?.content
                pair(cid, session, message.name.orEmpty(), was)
            }
            return
        }
        session.phoneId = keyId
        store.touch(keyId)
        publish()
        if (message.m != "pair") answer(cid, session, key, message)
    }

    /** [was] is the record this phone replaces; a value that is no stored id changes nothing. */
    private fun pair(cid: Int, session: Session, name: String, was: String?) {
        val phone = store.addPhone(name, replaces = was)
        if (was != null) dropSessions(was)
        session.phoneId = phone.id
        sendBox(cid, session, pairKey, "paired") {
            put("id", phone.id)
            put("key", phone.key)
            put("tv", tvName)
        }
        publish()
    }

    private fun answer(cid: Int, session: Session, key: ByteArray, message: PhoneMessage) {
        val current = generation
        scope.launch(requestJob) {
            val answer = requests.answer(message)
            guarded {
                if (current != generation || sessions[cid] !== session) return@guarded
                when (answer) {
                    is Answer.Ok -> sendBox(cid, session, key, "ok") {
                        message.r?.let { put("r", it) }
                        answer.data?.let { put("d", it) }
                    }
                    is Answer.Err -> sendBox(cid, session, key, "err") {
                        message.r?.let { put("r", it) }
                        put("code", answer.code)
                    }
                }
            }
        }
    }

    private fun sendBox(
        cid: Int,
        session: Session,
        key: ByteArray,
        type: String,
        body: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit,
    ) {
        val plain: JsonElement = buildJsonObject {
            put("s", session.sid)
            put("n", ++session.sent)
            put("m", type)
            body()
        }
        send(TvFrame(cid, b = RemoteCrypto.seal(key, room, Direction.TV_TO_PHONE, plain.toString())))
    }

    private fun send(frame: TvFrame) {
        socket?.send(RemoteJson.encodeToString(TvFrame.serializer(), frame))
    }
}
