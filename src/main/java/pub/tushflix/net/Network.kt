package pub.tushflix.net

import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.dnsoverhttps.DnsOverHttps
import java.io.IOException
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/**
 * App-wide OkHttp client. Name lookups go to DNS over HTTPS of Google, then of Cloudflare,
 * then to the system resolver; the next one is asked on an error and on "no such name".
 */
object Network {

    private const val GOOGLE_DOH_URL = "https://dns.google/dns-query"
    private const val CLOUDFLARE_DOH_URL = "https://cloudflare-dns.com/dns-query"
    private const val BOOTSTRAP_TIMEOUT_SECONDS = 5L

    val client: OkHttpClient by lazy {
        val google = dohDns(GOOGLE_DOH_URL, ipv4(8, 8, 8, 8), ipv4(8, 8, 4, 4))
        val cloudflare = dohDns(CLOUDFLARE_DOH_URL, ipv4(1, 1, 1, 1), ipv4(1, 0, 0, 1))
        OkHttpClient.Builder()
            .dns(dnsChain(google, cloudflare, Dns.SYSTEM))
            .build()
    }

    internal fun dnsChain(google: Dns, cloudflare: Dns, system: Dns): Dns =
        FallbackDns(google, FallbackDns(cloudflare, system))

    private fun ipv4(a: Int, b: Int, c: Int, d: Int): InetAddress =
        InetAddress.getByAddress(byteArrayOf(a.toByte(), b.toByte(), c.toByte(), d.toByte()))

    private fun dohDns(url: String, vararg bootstrap: InetAddress): Dns {
        val bootstrapClient = OkHttpClient.Builder()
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
