package pub.tushflix.net

import okhttp3.Dns
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.UnknownHostException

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

    @Test
    fun primarySuccessSkipsFallback() {
        val primary = CountingDns { listOf(primaryAddress) }
        val fallback = CountingDns { listOf(fallbackAddress) }
        val result = FallbackDns(primary, fallback).lookup("example.com")
        assertEquals(listOf(primaryAddress), result)
        assertEquals(0, fallback.calls)
    }
}
