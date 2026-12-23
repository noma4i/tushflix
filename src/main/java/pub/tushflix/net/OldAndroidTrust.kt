package pub.tushflix.net

import android.os.Build
import okhttp3.tls.HandshakeCertificates
import java.io.InputStream
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

/**
 * Trust of a device up to API 25 (spec A2): the system roots plus the certificates of [roots].
 * Returns null from API 26 and does not ask for [roots] then: the system trust stays as it is.
 */
internal fun oldAndroidTrust(sdk: Int, roots: () -> List<InputStream>): HandshakeCertificates? {
    if (sdk >= Build.VERSION_CODES.O) return null
    val builder = HandshakeCertificates.Builder().addPlatformTrustedCertificates()
    roots().forEach { builder.addTrustedCertificate(readCertificate(it)) }
    return builder.build()
}

internal fun readCertificate(pem: InputStream): X509Certificate =
    pem.use { CertificateFactory.getInstance("X.509").generateCertificate(it) as X509Certificate }
