package pub.tushflix.remote

import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class RemoteLinkTest {

    @Test
    fun `box equals the test vector of the spec`() {
        val key = ByteArray(16) { it.toByte() }
        val iv = ByteArray(12) { it.toByte() }
        val plain = """{"s":"x","n":1,"m":"pair"}"""
        val box = RemoteCrypto.seal(key, "AAECAwQFBgcICQoLDA0ODw", Direction.PHONE_TO_TV, plain, iv)

        assertEquals("AAECAwQFBgcICQoL6E7U7Fw5j3Zn8A-oDJJcKt4EIMQjjJSExFzS0eEmPYecBDCVKMFFUjH3", box)
        assertEquals(plain, RemoteCrypto.open(key, "AAECAwQFBgcICQoLDA0ODw", Direction.PHONE_TO_TV, box))
        assertNull(RemoteCrypto.open(key, "AAECAwQFBgcICQoLDA0ODw", Direction.TV_TO_PHONE, box))
    }

    @Test
    fun `wrong key, sid or old counter is dropped`() {
        val tv = Harness().start()
        val (id, key, sid) = tv.pair(1)
        val sent = tv.socket.sent.size

        tv.send(1, id, ByteArray(16), """{"s":"$sid","n":2,"m":"bookmarks"}""")
        tv.send(1, id, key, """{"s":"other","n":3,"m":"bookmarks"}""")
        tv.send(1, id, key, """{"s":"$sid","n":1,"m":"bookmarks"}""")
        assertEquals(sent, tv.socket.sent.size)

        tv.send(1, id, key, """{"s":"$sid","n":4,"m":"bookmarks","r":7}""")
        val answer = tv.answer(key)
        assertEquals("ok", answer["m"]!!.jsonPrimitive.content)
        assertEquals("7", answer["r"]!!.jsonPrimitive.content)
        assertEquals("2", answer["n"]!!.jsonPrimitive.content)
    }

    @Test
    fun `pairing stores the phone and the ninth pushes out the oldest`() {
        val tv = Harness().start()
        assertTrue(tv.ready.qrUrl.startsWith("https://tushflix.noma4i.com/r/#${tv.room}."))
        val first = tv.pair(1).first
        assertEquals(listOf(first), tv.store.phones().map { it.id })
        assertEquals(1, tv.ready.phones)
        tv.socket.receive("""{"e":"close","c":1}""")
        assertEquals(0, tv.ready.phones)

        val rest = (2..9).map { tv.pair(it).first }

        assertEquals(rest.toSet(), tv.store.phones().map { it.id }.toSet())
    }

    @Test
    fun `an unknown phone gets the unknown answer`() {
        val tv = Harness().start()
        tv.openPhone(2)

        tv.send(2, "nobody", ByteArray(16), "{}")

        assertEquals(TvFrame(2, e = "unknown"), tv.socket.frames().last())
        assertEquals(0, tv.ready.phones)
    }

    @Test
    fun `disable wipes and never reconnects, enable makes a new room`() {
        val tv = Harness().start()
        tv.pair(1)
        val room = tv.room

        tv.link.disable()
        tv.link.refresh()
        tv.link.setForeground(true)
        tv.scheduler.advance(3_600_000)

        assertTrue(tv.socket.closed)
        assertEquals(1, tv.sockets.size)
        assertEquals(RemoteState.Off, tv.link.state.value)
        assertEquals(setOf("enabled"), tv.storage.values.keys)

        tv.link.enable()
        assertEquals(2, tv.sockets.size)
        assertNotEquals(room, tv.room)
    }

    @Test
    fun `settings see the switch and the count of remembered phones`() {
        val tv = Harness().start()
        tv.pair(1)
        assertEquals(true to 1, tv.link.enabled.value to tv.link.phones.value.size)

        tv.link.forgetPhones()
        assertEquals(true to 0, tv.link.enabled.value to tv.link.phones.value.size)

        tv.link.disable()
        assertEquals(false to 0, tv.link.enabled.value to tv.link.phones.value.size)
    }

    @Test
    fun `removing 1 of 3 phones tells its pages and leaves the others`() {
        val tv = Harness().start()
        val (first, firstKey, firstSid) = tv.pair(1)
        val (second, secondKey, secondSid) = tv.pair(2)
        val (third, thirdKey, thirdSid) = tv.pair(3)
        val otherTab = tv.openPhone(4)
        tv.send(4, second, secondKey, """{"s":"$otherTab","n":1,"m":"bookmarks"}""")
        val room = tv.room
        val before = tv.socket.sent.size

        tv.link.forgetPhone(second)

        assertEquals(listOf(TvFrame(2, e = "unknown"), TvFrame(4, e = "unknown")), tv.socket.frames().drop(before))
        assertEquals(listOf(first, third), tv.link.phones.value.map { it.id })
        assertEquals(listOf(first, third), tv.store.phones().map { it.id })
        assertEquals(2, tv.ready.phones)
        assertEquals(room, tv.room)
        assertEquals(1, tv.sockets.size)
        assertFalse(tv.socket.closed)

        tv.send(2, second, secondKey, """{"s":"$secondSid","n":2,"m":"bookmarks"}""")
        assertEquals(TvFrame(2, e = "unknown"), tv.socket.frames().last())
        assertEquals(before + 3, tv.socket.sent.size)

        tv.send(1, first, firstKey, """{"s":"$firstSid","n":2,"m":"bookmarks","r":1}""")
        assertEquals("ok", tv.answer(firstKey)["m"]!!.jsonPrimitive.content)
        tv.send(3, third, thirdKey, """{"s":"$thirdSid","n":2,"m":"bookmarks","r":1}""")
        assertEquals("ok", tv.answer(thirdKey)["m"]!!.jsonPrimitive.content)
    }

    @Test
    fun `removing a phone that is not connected sends nothing`() {
        val tv = Harness().start()
        val gone = tv.pair(1).first
        val kept = tv.pair(2).first
        tv.socket.receive("""{"e":"close","c":1}""")
        val before = tv.socket.sent.size

        tv.link.forgetPhone(gone)

        assertEquals(before, tv.socket.sent.size)
        assertEquals(listOf(kept), tv.link.phones.value.map { it.id })
        assertEquals(1, tv.ready.phones)
    }

    /** Pairs on [cid] with the raw JSON [was]; returns the new id. */
    private fun Harness.pairAgain(cid: Int, was: String): String {
        val sid = openPhone(cid)
        send(cid, "p", pairKey, """{"s":"$sid","n":1,"m":"pair","name":"again","was":$was}""")
        return answer(pairKey)["id"]!!.jsonPrimitive.content
    }

    @Test
    fun `was replaces the record of that phone, tells its open page and keeps the others`() {
        val tv = Harness().start()
        val others = (1..7).map { tv.pair(it).first }
        val old = tv.pair(8).first
        tv.socket.sent.clear()

        val new = tv.pairAgain(9, "\"$old\"")

        assertEquals(others + new, tv.store.phones().map { it.id })
        assertTrue(TvFrame(8, e = "unknown") in tv.socket.frames())
        assertEquals(1, tv.socket.frames().count { it.e != null })
        assertEquals(others + new, tv.link.phones.value.filter { it.connected }.map { it.id })
    }

    @Test
    fun `an unknown or malformed was pairs and removes nothing`() {
        val tv = Harness().start()
        val first = tv.pair(1).first

        val added = listOf("\"nobody\"", "5", "null", "{\"id\":\"$first\"}").mapIndexed { index, was ->
            tv.pairAgain(2 + index, was)
        }

        assertEquals(listOf(first) + added, tv.store.phones().map { it.id })
        assertTrue(tv.socket.frames().none { it.e != null })
    }

    @Test
    fun `the list follows open, frame and close and never holds a key`() {
        val tv = Harness().start()
        val (id, key, _) = tv.pair(1)
        fun connected() = tv.link.phones.value.single().connected
        assertTrue(connected())
        tv.socket.receive("""{"e":"close","c":1}""")
        assertFalse(connected())

        val sid = tv.openPhone(2)
        assertFalse(connected())
        tv.send(2, id, key, """{"s":"$sid","n":1,"m":"bookmarks"}""")
        assertTrue(connected())
        assertEquals(tv.store.phones().single().lastUsed, tv.link.phones.value.single().lastUsed)
        assertFalse(tv.link.phones.value.toString().contains(tv.store.phones().single().key))

        tv.link.setForeground(false)
        assertFalse(connected())
    }

    @Test
    fun `a lost socket is opened again after a growing delay, never in the background`() {
        val tv = Harness().start()
        tv.socket.listener.onFailure(tv.socket, RuntimeException(), null)
        tv.scheduler.advance(999)
        assertEquals(1, tv.sockets.size)
        tv.scheduler.advance(1)
        assertEquals(2, tv.sockets.size)

        tv.socket.listener.onFailure(tv.socket, RuntimeException(), null)
        tv.scheduler.advance(1_999)
        assertEquals(2, tv.sockets.size)
        tv.scheduler.advance(1)
        assertEquals(3, tv.sockets.size)

        tv.link.setForeground(false)
        tv.scheduler.advance(3_600_000)
        assertTrue(tv.socket.closed)
        assertEquals(3, tv.sockets.size)
    }

    @Test
    fun `while the code is awaited the retry is fast and a stuck attempt is dropped`() {
        val tv = Harness()
        tv.link.setForeground(true)
        fun fail() = tv.socket.listener.onFailure(tv.socket, RuntimeException(), null)
        fun nextAfter(ms: Long) {
            val count = tv.sockets.size
            tv.scheduler.advance(ms - 1)
            assertEquals(count, tv.sockets.size)
            tv.scheduler.advance(1)
            assertEquals(count + 1, tv.sockets.size)
        }
        for (pause in listOf(1_000L, 2_000L, 4_000L, 8_000L, 16_000L)) {
            fail()
            nextAfter(pause)
        }

        fail()
        tv.link.setAwaited(true)
        assertEquals(7, tv.sockets.size)
        repeat(3) {
            fail()
            nextAfter(2_000)
        }

        tv.scheduler.advance(7_999)
        assertFalse(tv.socket.closed)
        tv.scheduler.advance(1)
        assertTrue(tv.socket.closed)
        nextAfter(2_000)

        tv.link.setAwaited(false)
        tv.scheduler.advance(8_000)
        assertFalse(tv.socket.closed)
        for (pause in listOf(1_000L, 2_000L, 4_000L)) {
            fail()
            nextAfter(pause)
        }
    }

    @Test
    fun `awaiting the code never opens a second socket`() {
        val connected = Harness().start()
        connected.link.setAwaited(true)
        connected.scheduler.advance(8_000)
        assertEquals(1, connected.sockets.size)
        assertFalse(connected.socket.closed)

        val connecting = Harness()
        connecting.link.setForeground(true)
        connecting.link.setAwaited(true)
        assertEquals(1, connecting.sockets.size)
        connecting.scheduler.advance(8_000)
        assertTrue(connecting.socket.closed)
        connecting.scheduler.advance(2_000)
        assertEquals(2, connecting.sockets.size)

        connecting.link.setForeground(false)
        connecting.scheduler.advance(60_000)
        assertEquals(2, connecting.sockets.size)
    }

    @Test
    fun `a ping each 10 s, without a pong in 5 s a new socket at once`() {
        val tv = Harness().start()
        fun pings() = tv.socket.sent.count { it == "ping" }
        tv.scheduler.advance(10_000)
        assertEquals(1, pings())
        tv.socket.receive("pong")
        tv.scheduler.advance(9_999)
        assertEquals(1, pings())
        tv.scheduler.advance(1)
        assertEquals(2, pings())

        tv.scheduler.advance(4_999)
        assertEquals(1, tv.sockets.size)
        tv.scheduler.advance(1)

        assertTrue(tv.sockets.first().closed)
        assertEquals(2, tv.sockets.size)
    }

    @Test
    fun `a new network pings an open socket at once, the same network does nothing`() {
        val tv = Harness().start()

        tv.link.networkChanged("wifi")
        tv.link.networkChanged("wifi")
        assertEquals(listOf("ping"), tv.socket.sent)
        tv.socket.receive("pong")
        tv.scheduler.advance(5_000)
        assertEquals(1, tv.sockets.size)

        tv.link.networkChanged("cable")
        tv.scheduler.advance(5_000)
        assertEquals(2, tv.sockets.size)
    }

    @Test
    fun `a new network ends the pause and the attempt on the old one`() {
        val tv = Harness()
        tv.link.setForeground(true)
        repeat(4) {
            tv.socket.listener.onFailure(tv.socket, RuntimeException(), null)
            tv.scheduler.advance(60_000)
        }
        tv.socket.listener.onFailure(tv.socket, RuntimeException(), null)

        tv.link.networkChanged("wifi")
        assertEquals(6, tv.sockets.size)

        tv.link.networkChanged("cable")
        assertTrue(tv.sockets[5].closed)
        assertEquals(7, tv.sockets.size)
        tv.link.networkChanged("cable")
        tv.scheduler.advance(60_000)
        assertEquals(7, tv.sockets.size)
    }

    @Test
    fun `a new network does nothing in the background or with the remote off`() {
        val background = Harness().start()
        background.link.setForeground(false)
        background.link.networkChanged("wifi")
        assertEquals(1, background.sockets.size)

        val off = Harness().start()
        off.link.disable()
        off.link.networkChanged("wifi")
        assertEquals(1, off.sockets.size)
        assertEquals(RemoteState.Off, off.link.state.value)
    }

    @Test
    fun `connects over a real socket with the token in the header`() {
        val received = LinkedBlockingQueue<String>()
        val server = MockWebServer()
        server.enqueue(
            MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    webSocket.send("""{"e":"open","c":5}""")
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    received.add(text)
                    webSocket.close(1000, null)
                }
            }),
        )
        server.start()
        val storage = MapStorage()
        val store = RemoteStore(storage)
        val client = OkHttpClient()
        val link = RemoteLink(
            store = store,
            requests = RemoteRequests(FakeData()),
            tvName = "TV",
            sessionValid = { true },
            connector = client::newWebSocket,
            control = { it.run() },
            scheduler = FakeScheduler(),
            scope = CoroutineScope(Dispatchers.Unconfined),
            baseUrl = server.url("/").toString().trimEnd('/'),
        )

        link.setForeground(true)
        val frame = received.poll(5, TimeUnit.SECONDS)!!
        val request = server.takeRequest()
        link.setForeground(false)
        server.shutdown()

        assertEquals(5, RemoteJson.decodeFromString(TvFrame.serializer(), frame).c)
        assertEquals("/api/ws/${store.room().id}?r=tv&hb=10", request.path)
        assertEquals("Bearer ${store.room().tvToken}", request.getHeader("Authorization"))
    }
}
