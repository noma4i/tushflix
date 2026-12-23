package pub.tushflix.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.InputStream
import java.util.Date
import java.util.GregorianCalendar

class OldAndroidTrustTest {

    private val files = listOf("isrg_root_x1", "isrg_root_x2").map { File("src/main/res/raw/$it.pem") }

    private fun roots(): List<InputStream> = files.map { it.inputStream() }

    @Test
    fun rootsAreSelfSignedIsrgAuthorities() {
        val certificates = roots().map(::readCertificate)
        val names = certificates.map { it.subjectX500Principal.name.substringAfter("CN=").substringBefore(",") }
        assertEquals(listOf("ISRG Root X1", "ISRG Root X2"), names)
        val end2030: Date = GregorianCalendar(2030, 11, 31).time
        for (certificate in certificates) {
            assertEquals(certificate.subjectX500Principal, certificate.issuerX500Principal)
            certificate.verify(certificate.publicKey)
            assertTrue(certificate.basicConstraints >= 0)
            assertTrue(certificate.notAfter.after(end2030))
        }
    }

    @Test
    fun rootsAreAddedBelowApi26() {
        for (sdk in listOf(23, 25)) {
            val trust = checkNotNull(oldAndroidTrust(sdk, ::roots))
            val accepted = trust.trustManager.acceptedIssuers.toList()
            assertTrue(accepted.containsAll(roots().map(::readCertificate)))
        }
    }

    @Test
    fun rootsAreNotAskedForFromApi26() {
        for (sdk in listOf(26, 31)) {
            assertNull(oldAndroidTrust(sdk) { error("asked at API $sdk") })
        }
    }
}
