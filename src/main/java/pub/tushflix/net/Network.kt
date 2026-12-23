package pub.tushflix.net

import android.content.Context
import android.os.Build
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.dnsoverhttps.DnsOverHttps
import pub.tushflix.R
import java.io.IOException
import java.net.InetAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.net.UnknownHostException
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

/**
 * App-wide OkHttp client. Name lookups go to DNS over HTTPS of Google, then of Cloudflare,
 * then to the system resolver; the next one is asked on an error and on "no such name".
 * Answers are kept for a while (spec M1.1g).
 */
object Network {

    private const val GOOGLE_DOH_URL = "https://dns.google/dns-query"
    private const val CLOUDFLARE_DOH_URL = "https://cloudflare-dns.com/dns-query"
    private const val BOOTSTRAP_TIMEOUT_SECONDS = 5L

    @Volatile
    private var appContext: Context? = null

    /** Call before the first use of [client]: up to API 25 it reads certificates from the resources. */
    fun init(context: Context) {
        appContext = context.applicationContext
    }

    /** Throws up to API 25 without [init]: a client without the added roots must not be built. */
    private val oldTrust by lazy {
        oldAndroidTrust(Build.VERSION.SDK_INT) {
            val resources = checkNotNull(appContext) { "Network.init was not called" }.resources
            listOf(R.raw.isrg_root_x1, R.raw.isrg_root_x2).map { resources.openRawResource(it) }
        }
    }

    private fun clientBuilder(): OkHttpClient.Builder {
        val builder = OkHttpClient.Builder()
        oldTrust?.let { builder.sslSocketFactory(it.sslSocketFactory(), it.trustManager) }
        return builder
    }

    val client: OkHttpClient by lazy {
        val google = dohDns(GOOGLE_DOH_URL, ipv4(8, 8, 8, 8), ipv4(8, 8, 4, 4))
        val cloudflare = dohDns(CLOUDFLARE_DOH_URL, ipv4(1, 1, 1, 1), ipv4(1, 0, 0, 1))
        clientBuilder()
            .dns(
                CachingDns(dnsChain(google, cloudflare, Dns.SYSTEM)) {
                    TimeUnit.NANOSECONDS.toMillis(System.nanoTime())
                },
            )
            .proxySelector(LoopbackDirectProxySelector)
            .build()
    }

    internal fun dnsChain(google: Dns, cloudflare: Dns, system: Dns): Dns =
        FallbackDns(google, FallbackDns(cloudflare, system))

    private fun ipv4(a: Int, b: Int, c: Int, d: Int): InetAddress =
        InetAddress.getByAddress(byteArrayOf(a.toByte(), b.toByte(), c.toByte(), d.toByte()))

    private fun dohDns(url: String, vararg bootstrap: InetAddress): Dns {
        val bootstrapClient = clientBuilder()
            .connectTimeout(BOOTSTRAP_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(BOOTSTRAP_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(BOOTSTRAP_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()
        return DnsOverHttps.Builder()
            .client(bootstrapClient)
            .url(url.toHttpUrl())
            .bootstrapDnsHosts(*bootstrap)
            .includeIPv6(false)
            .build()
    }
}

/**
 * The system proxy for every outside host, no proxy for this device itself (spec M1.1j).
 * The default selector is read at each call: the system replaces it when the network changes.
 */
internal object LoopbackDirectProxySelector : ProxySelector() {

    private val loopbackIpv4 = Regex("""127(\.\d{1,3}){3}""")

    override fun select(uri: URI): List<Proxy> {
        if (isLoopback(uri.host)) return listOf(Proxy.NO_PROXY)
        return getDefault()?.select(uri) ?: listOf(Proxy.NO_PROXY)
    }

    override fun connectFailed(uri: URI, address: SocketAddress, failure: IOException) {
        getDefault()?.connectFailed(uri, address, failure)
    }

    /** Decides by the text of the host only: no name lookup. */
    private fun isLoopback(host: String?): Boolean {
        val name = host?.removeSurrounding("[", "]") ?: return false
        return name == "::1" || name.equals("localhost", ignoreCase = true) || loopbackIpv4.matches(name)
    }
}

/** Tries [primary]; on UnknownHostException or IOException asks [fallback]. */
class FallbackDns(private val primary: Dns, private val fallback: Dns) : Dns {

    override fun lookup(hostname: String): List<InetAddress> =
        try {
            primary.lookup(hostname)
        } catch (_: UnknownHostException) {
            fallback.lookup(hostname)
        } catch (_: IOException) {
            fallback.lookup(hostname)
        }
}

private const val DNS_TTL_MS = 5 * 60_000L
private const val DNS_MAX_NAMES = 64

/**
 * Keeps an answer of [source] for 5 min per name, at most 64 names. A failure is not kept.
 * Callers that ask for a name while it is looked up wait for that one lookup.
 */
internal class CachingDns(private val source: Dns, private val nowMs: () -> Long) : Dns {

    private class Answer(val addresses: List<InetAddress>, val expiresAtMs: Long)

    private val answers = object : LinkedHashMap<String, Answer>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Answer>?) = size > DNS_MAX_NAMES
    }
    private val running = HashMap<String, FutureTask<List<InetAddress>>>()

    override fun lookup(hostname: String): List<InetAddress> {
        var own = false
        val task = synchronized(this) {
            answers[hostname]?.takeIf { nowMs() < it.expiresAtMs }?.let { return it.addresses }
            running[hostname] ?: FutureTask { source.lookup(hostname) }.also {
                running[hostname] = it
                own = true
            }
        }
        if (own) {
            task.run()
            synchronized(this) {
                running.remove(hostname)
                runCatching { task.get() }.onSuccess { answers[hostname] = Answer(it, nowMs() + DNS_TTL_MS) }
            }
        }
        return try {
            task.get()
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw UnknownHostException(hostname).initCause(e)
        }
    }
}
