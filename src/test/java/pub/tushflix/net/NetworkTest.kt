package pub.tushflix.net

import okhttp3.Dns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class NetworkTest {

    private val primaryAddress = InetAddress.getByAddress(byteArrayOf(1, 1, 1, 1))
    private val fallbackAddress = InetAddress.getByAddress(byteArrayOf(2, 2, 2, 2))

    private class CountingDns(private val action: () -> List<InetAddress>) : Dns {
        var calls = 0
        override fun lookup(hostname: String): List<InetAddress> {
            calls++
            return action()
        }
    }

    @Test
    fun primaryFailureUsesFallback() {
        val failures = listOf<() -> List<InetAddress>>(
            { throw UnknownHostException("doh") },
            { throw IOException("timeout") },
        )
        for (failure in failures) {
            val primary = CountingDns(failure)
            val fallback = CountingDns { listOf(fallbackAddress) }
            val result = FallbackDns(primary, fallback).lookup("example.com")
            assertEquals(listOf(fallbackAddress), result)
            assertEquals(1, fallback.calls)
        }
    }

    @Test
    fun chainAsksCloudflareThenSystem() {
        val noSuchName = { CountingDns { throw UnknownHostException("no such name") } }
        val cloudflare = CountingDns { listOf(primaryAddress) }
        val system = CountingDns { listOf(fallbackAddress) }

        val second = Network.dnsChain(noSuchName(), cloudflare, system).lookup("example.com")
        assertEquals(listOf(primaryAddress), second)
        assertEquals(0, system.calls)

        val last = Network.dnsChain(noSuchName(), noSuchName(), system).lookup("example.com")
        assertEquals(listOf(fallbackAddress), last)
    }

    private var nowMs = 0L

    @Test
    fun answerIsKeptFor5Minutes() {
        val source = CountingDns { listOf(primaryAddress) }
        val dns = CachingDns(source) { nowMs }
        dns.lookup("example.com")
        nowMs = 299_999
        assertEquals(listOf(primaryAddress), dns.lookup("example.com"))
        assertEquals(1, source.calls)
        nowMs = 300_000
        dns.lookup("example.com")
        assertEquals(2, source.calls)
    }

    @Test
    fun failureIsNotKept() {
        var fail = true
        val source = CountingDns { if (fail) throw UnknownHostException("down") else listOf(primaryAddress) }
        val dns = CachingDns(source) { nowMs }
        assertThrows(UnknownHostException::class.java) { dns.lookup("example.com") }
        fail = false
        assertEquals(listOf(primaryAddress), dns.lookup("example.com"))
        assertEquals(2, source.calls)
    }

    @Test
    fun parallelLookupsOfOneNameShareOneRequest() {
        val entered = CountDownLatch(1)
        val answer = CountDownLatch(1)
        val source = CountingDns {
            entered.countDown()
            answer.await(5, TimeUnit.SECONDS)
            listOf(primaryAddress)
        }
        val dns = CachingDns(source) { nowMs }
        val results = ConcurrentLinkedQueue<List<InetAddress>>()
        val first = thread { results.add(dns.lookup("example.com")) }
        entered.await(5, TimeUnit.SECONDS)
        val second = thread { results.add(dns.lookup("example.com")) }
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        // The second caller parks on the running lookup.
        while (second.state != Thread.State.WAITING && second.isAlive && System.nanoTime() < deadline) Thread.yield()
        answer.countDown()
        first.join(5_000)
        second.join(5_000)
        assertEquals(listOf(listOf(primaryAddress), listOf(primaryAddress)), results.toList())
        assertEquals(1, source.calls)
    }

    @Test
    fun atMost64NamesAreKept() {
        val source = CountingDns { listOf(primaryAddress) }
        val dns = CachingDns(source) { nowMs }
        repeat(65) { dns.lookup("host$it") }
        dns.lookup("host64")
        assertEquals(65, source.calls)
        dns.lookup("host0")
        assertEquals(66, source.calls)
    }

    private class RecordingSelector(private val proxy: Proxy) : ProxySelector() {
        val asked = mutableListOf<String>()
        override fun select(uri: URI): List<Proxy> {
            asked.add(uri.host)
            return listOf(proxy)
        }

        override fun connectFailed(uri: URI, address: SocketAddress, failure: IOException) = Unit
    }

    @Test
    fun onlyOutsideHostsGoToTheSystemProxy() {
        fun httpProxy(port: Int) = Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved("proxy", port))
        val first = RecordingSelector(httpProxy(1))
        val replaced = RecordingSelector(httpProxy(2))
        val loopback = listOf("127.0.0.1", "127.1.2.3", "localhost", "[::1]")
        val outside = listOf("cdn-service.online", "128.0.0.1", "127.example.com")
        val systemDefault = ProxySelector.getDefault()
        try {
            for (system in listOf(first, replaced, null)) {
                ProxySelector.setDefault(system)
                for (host in loopback + outside) {
                    val expected = if (host in loopback || system == null) Proxy.NO_PROXY else system.select(URI("http://probe"))[0]
                    system?.asked?.clear()
                    val answer = LoopbackDirectProxySelector.select(URI("http://$host:8080/video.m3u8"))
                    assertEquals(host, listOf(expected), answer)
                    if (system != null) assertEquals(host, if (host in loopback) emptyList() else listOf(host), system.asked)
                }
            }
        } finally {
            ProxySelector.setDefault(systemDefault)
        }
    }

    @Test
    fun primarySuccessSkipsFallback() {
        val primary = CountingDns { listOf(primaryAddress) }
        val fallback = CountingDns { listOf(fallbackAddress) }
        val result = FallbackDns(primary, fallback).lookup("example.com")
        assertEquals(listOf(primaryAddress), result)
        assertEquals(0, fallback.calls)
    }
}
