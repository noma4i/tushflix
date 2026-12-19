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
 * App-wide OkHttp client. Name lookups go to DNS over HTTPS first;
 * a DoH failure falls back to the system resolver for that lookup.
 */
object Network {

    private const val DOH_URL = "https://dns.google/dns-query"
    private const val BOOTSTRAP_TIMEOUT_SECONDS = 5L

    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(FallbackDns(dohDns(), Dns.SYSTEM))
            .build()
    }

    private fun dohDns(): Dns {
        val bootstrapClient = OkHttpClient.Builder()
            .connectTimeout(BOOTSTRAP_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(BOOTSTRAP_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(BOOTSTRAP_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()
        return DnsOverHttps.Builder()
            .client(bootstrapClient)
            .url(DOH_URL.toHttpUrl())
            .bootstrapDnsHosts(
                InetAddress.getByAddress(byteArrayOf(8, 8, 8, 8)),
                InetAddress.getByAddress(byteArrayOf(8, 8, 4, 4)),
            )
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
